# Notenfuchs

Self-hosted grade-management tool for German teachers (Klassen, Fächer, Noten). The focus is grade entry and grade calculation done well.

Language: teacher-facing docs (README and similar) in **German**; everything developer-facing (this file, code, comments, commits) in **English**.

## Stack & commands

Quarkus 3.40 · Java 17+ · Hibernate ORM Panache · quarkus-rest + Qute + htmx · PostgreSQL + Flyway · quarkus-oidc / elytron properties-file auth · Apache POI (xlsx) · FastCSV · quarkus-playwright. Maven Wrapper is committed.

```bash
./mvnw test                      # unit tests, no DB
./mvnw verify                    # + HTTP-level and Playwright ITs (needs Docker)
./mvnw verify -Dit.test=X -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false   # one IT class
./mvnw verify -Dit.test=WalkthroughIT -Dscreenshots=true   # regenerate guide + README images
./mvnw quarkus:dev               # needs `docker compose up -d postgres` first
uvx --from mkdocs-material==9.8.2 mkdocs serve   # preview the website (docs/ → GitHub Pages)
```

## Commits

Conventional Commits (`feat(grid): …`, `fix(csv): …`), body 2–3 sentences on the why.

## Finishing a feature or change

Before calling it done, do both checks and report the result:
1. **Best practices** against the rules below and `docs/ui-concept.md`: access via `OwnershipGuard`, Flyway migration for schema changes, scale-agnostic grade logic that reuses `GradeService`, no controls rendered that the viewer can't use, comments say why, no dead code or debug output, no class growing into a grab bag (split by page or concern).
2. **Coverage**: each new or changed behavior has a test where it can break: pure calculation → unit test, endpoint rules and access → HTTP-level IT, htmx/`notenfuchs.js` flows → Playwright IT. Real bugs get a regression test that fails without the fix. Never aim for 100 %; skip simple wiring, prefer a few telling samples.

Then run `./mvnw verify`, regenerate screenshots if the UI changed (commit only real diffs), and update this file, the README and the user guide (`docs/anleitung/`).

## Code map (`src/main/java/de/notenfuchs/`)

- `domain/` Panache entities. `service/` pure, DB-free logic: `GradeService`, `PointsConversionService`, `HalfYearAssessmentPartitioner`, `HalfYearGradeDisplayService`, `BehaviorGradeService`, `RequiredGradeService`, `CsvRosterService`. `rest/` plain CRUD API per entity + `ClassAveragesResource`. `security/` `CurrentUser`, `OwnershipGuard`, auth setup, `TeacherDirectoryRecorder`, dev-only helpers.
- `web/` server-rendered pages:
  - `ClassUiResource`: home page ("Meine Fächer" + "Meine Klassen"), class tabs, roster CSV, students (incl. "ausgetreten"), subjects, class teachers, school-year duplicate.
  - `SubjectUiResource`: "Leistungen & Gewichtung" tab (categories; Leistungen open the grid's Leistung dialog) and Fach teachers; owns the create/update rules for a Leistung (`createAssessment`/`updateAssessment`).
  - `GradeGridResource`: grade grid (classic and half-year view), cell save, xlsx export, the Leistung dialog endpoints (add/edit/delete, Notenschlüssel, `band-preview`), starter categories.
  - `StudentPageResource`: one student in one Fach, incl. "Was braucht …" and setting the Zeugnisnoten.
  - `GradeDistributionResource`: "Notenspiegel" tab, counts per whole grade per Leistung and for the Zeugnisnoten (reuses the grid's half split and averages), plus the share of at-risk grades as a column on the `atRiskFrom` boundary.
  - `SubjectPointsKeyResource`: the Fach's Notenschlüssel in percent on "Leistungen & Gewichtung"; `keyOf`/`withKey` feed the Leistung dialog on every page that includes it.
  - `BadRequestMessage` (a refused request's sentence as the 400 body) and `GermanNumbers` (decimal comma on pages) and `AssetVersion` (cache-busting `?v=` on CSS/JS links): shared by all pages.
  - `BehaviorGridResource`: Verhaltensnoten grid. `ClassOverviewResource`: admin-only Notenübersicht. `OpenGrades`: the "offen" rule and counts.
  - `ClassExportResource`: class-wide xlsx. Admins get a "Notenübersicht" sheet (final grades of every Fach); everyone gets a full sheet per Fach they teach, written by `GradeGridResource#addSubjectSheet` (the same code as the Fach export). It never widens access.
- Templates in `src/main/resources/templates/`; tab headers `ClassPage/classHeader.html` and `SubjectPage/subjectHeader.html` (every tab page passes `activeTab`; class pages also `isClassAdmin`, Fach pages `switchSubjects`). Grid JS: `static/js/notenfuchs.js`.

## Data model

```
SchoolClass → Student (name free text, displayName = optional Kürzel, leftOn = date left or null)
SchoolClass → Subject (GradeScale, roundingMode) → GradeCategory (weightPercent) → Assessment (= Leistung: factor, date, pointsBased + maxPoints, pointsSliding)
Assessment  → Grade (per student: value OR points OR neither, plus optional absence EXCUSED/UNEXCUSED)
Assessment  → PointsGradeBand (points + gradeValue: the Notenschlüssel's rows)
Subject     → SubjectPointsKey (gradeValue + minPercent: the Fach's key, a template for new points Leistungen); Subject: pointsKeySliding, tendencySigns
Student + Subject → BehaviorGrade (one Verhaltensnote per student per Fach)
Student + Subject → ReportGrade (Zeugnisnote set by hand, per period FIRST_HALF | YEAR)
SchoolClass → ClassTeacher (ADMIN | FACHLEHRER) ; Subject → SubjectTeacher ; Teacher = directory (subject + name) of everyone who logged in
SchoolClass: halfYearCutoff, halfYearGradeDisplay WHOLE/HALF + tendency threshold, predecessorClass (informational)
GradeScale (min, max, lowerIsBetter, atRiskFrom, tendencyStep) — shared reference data, seeded "DE 1-6"
```

## Rules that must hold

- **Scale-agnostic.** Grades are `BigDecimal` (`NUMERIC`), never a 1–6 enum. Read `lowerIsBetter` (and `atRiskFrom`) from the scale; never assume 1–6. No `double`.
- **One calculation.** `GradeService` (pure POJO) does all averaging: category average weighted by factor; subject average by `weightPercent`, normalized over categories that have grades; raw average + final grade per `COMMERCIAL` (half up) or `IN_FAVOR_OF_STUDENT` (half toward the better grade). Other features feed it filtered data instead of copying the math (half-year averages, `RequiredGradeService` tries candidate grades through it, the Notenspiegel preview).
- **Points are never converted and stored.** A points-based grade is derived live by `PointsConversionService` from the Leistung's rows (`PointsGradeBand`: points + grade), read as steps (the best row reached wins, below all the worst grade) or, with `pointsSliding`, sliding (linear between rows, extended beyond, clamped at the scale, one decimal in the student's favor). A points Leistung needs `maxPoints`; without typed rows it gets the Fach's percent key (`SubjectPointsKey` + `Subject#pointsKeySliding`, else `defaultKey`, sliding: best grade at 100 %, the scale's middle at 50 %) as half points, rounded down. A better grade must need more points. The Fach key is a template only: changing it never touches existing Leistungen. Switching points mode clears grades but keeps absence marks.
- **No freezing.** No locks, archives or snapshots. Half-year cutoff and half-grade display only change how the same data is shown. "Jahr" is always a whole grade. Verhaltensnoten have no H1/H2. "Ins neue Schuljahr übernehmen" copies Fächer, categories and active students, never Leistungen or grades; the source class stays editable.
- **Typed grades** go through `GradeScale#parseGrade` and back out through `Subject#formatGrade`: "2-"/"2+" is the whole grade ∓ `tendencyStep` ("+" is always the better side), and a stored 2.3 shows as "2,3", or as "2-" once the Fach turned `tendencySigns` on (display only, off for new Fächer). Points are plain numbers.
- **Zeugnisnote** (`ReportGrade`) replaces the computed final grade for display, at-risk and export, but never feeds `GradeService`; the computed grade stays visible, struck through. "Jahr" must be a whole grade; "1. Halbjahr" only exists with a cutoff. The class export's Fach sheets end with "Zeugnisnote" columns (set or computed). It is set on the student page; the grid's ✎ links there with `?zeugnisnote=year|firstHalf` to open the panel with that field focused (no `#anchor` on that link: browsers skip `autofocus` when the URL has one).
- **Absence mark** (`e`/`u` typed in a cell, alone or next to the grade) never changes a grade and never derives one. A marked cell is not "offen". xlsx keeps grades numeric and writes a mark without grade as its letter.
- **"Offen"** = empty cell of a Leistung whose date has come (`OpenGrades#isDue`; undated never). Highlighted in the grid; counted on the home page and in the Notenübersicht. No per-column count in the grid footer.
- **Student order** is per class and the same in every list and export: `Student.ROSTER_ORDER` (`rosterPosition`, null = not yet placed, then by id = entry order). Never sort students by name. Class admins drag rows on the class page (`ClassUiResource#reorderStudents`, which needs every active student once); new and imported students join the end; the school-year copy keeps the order.
- **Students who left** (`leftOn`): grades kept, shown read-only below the active rows (grids, overview, class page list), excluded from column averages, "offen" counts, at-risk summary, roster export and the school-year copy; cell saves refuse them (400). xlsx lists them last, marked "(ausgetreten)".

## Access model

- **Authentication:** exactly one of local password (`NOTENFUCHS_PASSWORD`, fixed user `lehrer`, FORM auth) or OIDC (`OIDC_ISSUER_URL`). `LocalAuthConfigSource` decides, and pins the auth mechanism to `form` or `code` (not `oidc`); without the pin both mechanisms race and login breaks. Prod refuses to start with neither (`AuthConfigurationCheck`). `%dev`/`%test` permit everything and act as `dev-user`.
- **Every path is authenticated** by the global policy in `application.properties`; don't add `@PermitAll`.
- **Tiers:** `ClassTeacher` ADMIN (roster, settings, teachers, delete any Fach, Notenübersicht) or FACHLEHRER (add Fächer, delete own). `SubjectTeacher` gates everything inside a Fach (categories, Leistungen, grades), with **no admin override**, and is self-service: any current teacher of the Fach can add/remove colleagues. Plain class access (roster read, Verhaltensnoten view) is derived: any ClassTeacher row or teaching one Fach of the class.
- **`OwnershipGuard` is the only gate.** Resolve every entity by id through its `require*` methods (never raw `findById`), list via its scoped queries (never `listAll()`), pass `CurrentUser.effectiveSubject()`. Foreign and unknown ids both 404. New class/subject-scoped entities get a new `require*` method. Endpoints that take two ids (e.g. Fach + Leistung) also check they belong together.
- **Don't render dead controls.** Templates hide what the viewer can't do (`isClassAdmin`, `isClassTeacher`, `taughtSubjectIds`), and every htmx fragment response must pass the same flags again (templates aren't type-checked, so nothing forces it).
- **No email addresses.** OIDC requests only `profile`; teachers are shown by name (`name`, then `preferred_username`, then the subject). Don't add the `email` scope or store addresses; the Pocket ID overlay sets `REQUIRE_USER_EMAIL=false`.
- **Feedback** ("Fehler melden" in `base.html`, `FeedbackResource`, table `feedback`) stores only the page type (`FeedbackResource#pageType` replaces ids server-side), the message and the time; never who sent it or anything shown on the page. Instance admins read it at `/admin/feedback` (`AdminFeedbackResource`, 404 for everyone else).
- **Instance admin** (`CurrentUser#isInstanceAdmin`, separate from the per-class ADMIN role): the local `lehrer` user, or with OIDC a member of `notenfuchs.admin-group` (`NOTENFUCHS_ADMIN_GROUP`, default `notenfuchs-admins`; the `groups` claim of the ID token becomes the roles, scope `groups` via `OIDC_SCOPES`). Without a login (%dev/%test) `notenfuchs.dev-instance-admin` decides; `AdminFeedbackNonAdminIT` turns it off.
- Dev only: `DevTeacherSeeder` adds `dev-user` and a colleague; `/dev/identity` switches identity via a cookie that `CurrentUser` honors only in `%dev`.

## UI

`docs/ui-concept.md` decides how pages look and behave; read it before changing a page. What a template must do that the concept doesn't show:

- Numbers: Qute prints every `BigDecimal` with a decimal comma (`GermanNumbers`). `<input type="number">` and data attributes need `{value.plain}`; Java strings use `GermanNumbers.display`.
- Every grade-derived value carries `.private`, or "Noten verbergen" won't cover it.
- A refused request answers 400 with one German sentence (`BadRequestMessage`); `notenfuchs.js` shows it below the form.
- CSS and JS links carry `?v={assetVersion}` (`AssetVersion`); browsers keep static files for 24 hours.

## Gotchas

- **Flyway owns the schema** (`schema-management=validate`); every change is a new `V*__*.sql`.
- **Lazy associations in Qute:** a template rendered from an `@Transactional` endpoint runs after the session closed; `Hibernate.initialize(...)` what it reads (see `SubjectUiResource#categoryFragment`).
- **JAX-RS paths:** two resources may share a prefix (`/subjects/{id}/grid` vs `/subjects/{id}/grid/students`); the longer literal path wins. `@FormParam` for an optional id must be a `String`: an empty select value doesn't convert to `Long`.
- **`TeacherDirectoryRecorder`** observes `AuthenticationSuccessEvent` on the event loop: read identity from the event itself and write via `ManagedExecutor` + `QuarkusTransaction.requiringNew()` (no `@Transactional`/`@Blocking` there). It never fires under `%test`'s permit-all; tests seed `Teacher` rows directly.
- **HTTP-level ITs** use `web/TestHttp` (`private final TestHttp http = new TestHttp(() -> rootUrl);`, then `http.get/post/patch/delete/getBytes`); don't copy request helpers into test classes.
- **ITs reuse one Hibernate session per test method:** an entity loaded earlier in the test stays cached after an HTTP request changed it. Re-read inside `QuarkusTransaction.requiringNew()`.
- **Playwright:** each test creates uniquely named data (no DB reset), so a closed add panel may start open or closed: call `AddPanels.open(page, "+ …")` before filling its form. Create a Leistung on "Leistungen & Gewichtung" with `Leistungen.add` (the dialog reloads the page). After an htmx submit, wait for its result (e.g. the new row) before the next fill and especially before leaving the page; navigating away cancels the save. Wait for `NETWORKIDLE` before a reload that must see saved cells. `getByRole` names match substrings; use `setExact(true)` or a scoped locator (e.g. `.tabs`) when labels overlap ("Anlegen", "Noten…").
- **`WalkthroughIT` is the user guide's test.** One ordered test per journey, one German page per journey in `docs/anleitung/` (same order). Each journey checks its page both ways: every **„label“** quoted there must appear on a page it visited, and the page must reference exactly the images it takes. With `-Dscreenshots=true` (run the class alone) it writes `docs/anleitung/bilder/` and the README's `screenshots/`: fixed names and dates, CSS transitions off, the admin-only "Rückmeldungen" link hidden (the guide shows a teacher's view, but the local test user is always an instance admin), a wait for the save flash, PNGs re-encoded so an unchanged UI gives byte-identical files. Keep values that change daily (e.g. "ausgetreten seit") out of images. When a UI change breaks it, update the guide text too.
- **Roster CSV** must handle German Excel: `;` delimiter, Windows-1252 fallback; export is UTF-8 with BOM. Import is preview → confirm, stateless.
- **versions-maven-plugin:** `processDependencyManagement=false` and the enforcer's Maven 3.9.0 floor keep its reports readable; `showVersionless=false` crashes the plugin, don't add it.

## Test map

| Area | Tests |
|---|---|
| Averages, rounding | `GradeServiceTest` |
| Grid undo (Ctrl+Z) | `GradeGridE2EIT` |
| Points / Notenschlüssel, Fach key | `PointsConversionServiceTest`, `GridAssessmentIT`, `NotenschluesselMigrationIT`, `GradeGridE2EIT`, `GradeGridAssessmentE2EIT` |
| Half-year view and display | `HalfYearAssessmentPartitionerTest`, `HalfYearGradeDisplayServiceTest`, `GradeGridHalfYearIT`, `GradeGridHalfYearE2EIT` |
| Leistung dialog, "offen" highlight | `GridAssessmentIT`, `GradeGridAssessmentE2EIT` |
| Absence mark | `GradeAbsenceIT` |
| Students who left | `StudentLeftIT`, `StudentLeftE2EIT` |
| Student order | `StudentOrderIT`, `StudentOrderE2EIT` |
| Student page, "Was braucht …" | `RequiredGradeServiceTest`, `StudentPageIT` |
| Notenspiegel tab | `GradeDistributionIT`, `WalkthroughIT` |
| Refused-request message, busy buttons | `RequestFeedbackE2EIT`, `ClassTeacherIT` |
| "Noten verbergen" | `PrivacyModeE2EIT`, `WalkthroughIT` (Alltag) |
| Tendency entry ("2-"), Zeugnisnote | `GradeScaleTest`, `ReportGradeIT`, `GradeGridE2EIT`, `WalkthroughIT` |
| Home page, Fach switcher | `MySubjectsIT`, `SubjectSwitcherE2EIT` |
| New Fach setup (copy, starter) | `SubjectSetupIT` |
| Notenübersicht, at-risk | `ClassOverviewIT`, `GradeScaleTest` |
| Verhaltensnoten | `BehaviorGradeServiceTest`, `BehaviorGridIT`, `BehaviorGridE2EIT` |
| Access rules | `OwnershipGuardIT`, `SubjectStructuralAccessIT`, `CurrentUserTest` |
| Class / Fach teachers | `ClassTeacherIT`, `ClassTeacherE2EIT`, `SubjectTeacherIT`, `SubjectTeacherE2EIT`, `SubjectTeacherDisplayIT`, `TransitiveTeacherIT`, `TeacherDirectoryRecorderIT` |
| Class export | `ClassExportIT` |
| School-year copy | `ClassDuplicationIT`, `ClassDuplicationE2EIT` |
| Roster CSV | `CsvRosterServiceTest`, `RosterImportExportE2EIT` |
| User guide flows | `WalkthroughIT` |
| Feedback, instance admin | `FeedbackPageTypeTest`, `FeedbackIT`, `AdminFeedbackIT`, `AdminFeedbackNonAdminIT`, `CurrentUserTest`, `WalkthroughIT` (Alltag) |
| Login | `LocalAuthConfigSourceTest`, `AuthConfigurationCheckTest`, `LoginIT`, `LoginE2EIT` |

## Website

`mkdocs.yml` builds a GitHub Pages site from `docs/`: `docs/index.md` (landing page), the Anleitung and `docs/datenschutz.md`; developer notes in `docs/` are excluded there. `.github/workflows/pages.yml` publishes it on push to `master`. GoatCounter (self-hosted at stats.bytekeeper.org, cookieless) is added by `overrides/main.html` only when `extra.goatcounter_endpoint` is set; `docs/js/count.js` is a copy of `gc.zgo.at/count.js`, so visitors never load anything from a third party. Never add tracking to the app itself; it runs on schools' servers. Change the Datenschutz page when the tracking changes.

## Deployment

Self-hosted on a VPS; student names and grades live in Postgres. Recommend a LUKS-encrypted DB volume and pseudonyms via `displayName`. Backups: `scripts/backup.sh` (nightly `pg_dump`, plus Pocket ID data, optional `age` encryption), README "Datensicherung"; keep it working when compose service names change. The Pocket ID overlay (`docker-compose.oidc.yml`) runs with `UI_CONFIG_DISABLED=true`, so Pocket ID settings (e.g. `HOME_PAGE_URL` from `NOTENFUCHS_APP_URL`) come from the compose file, not its admin UI.
