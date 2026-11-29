package de.notenfuchs.web;

import de.notenfuchs.domain.ClassTeacher;
import de.notenfuchs.domain.ClassTeacherRole;
import de.notenfuchs.domain.SchoolClass;
import de.notenfuchs.domain.Student;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import java.net.URL;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Students are listed in the order entered until a class admin drags them into another one. */
@QuarkusTest
class StudentOrderIT {

    @TestHTTPResource("/")
    URL rootUrl;

    private final TestHttp http = new TestHttp(() -> rootUrl);

    @Test
    void students_keepEntryOrder_untilReordered_andNewOnesJoinTheEnd() throws Exception {
        Fixture f = fixture();
        assertOrder(classPageOf(f), f.zoe(), f.anna(), f.mia());

        HttpResponse<String> reorder = reorder(f.classId(), f.miaId(), f.zoeId(), f.annaId());
        assertEquals(200, reorder.statusCode(), reorder.body());
        assertOrder(reorder.body(), f.mia(), f.zoe(), f.anna());
        assertOrder(classPageOf(f), f.mia(), f.zoe(), f.anna());
        String roster = new String(http.getBytes("/classes/" + f.classId() + "/roster/export").body(), StandardCharsets.UTF_8);
        assertOrder(roster, f.mia(), f.zoe(), f.anna());

        String ben = "Ben-" + f.unique();
        http.post("/classes/" + f.classId() + "/students", Map.of("name", ben));
        assertOrder(classPageOf(f), f.mia(), f.zoe(), f.anna(), ben);
    }

    @Test
    void newSchoolYear_keepsTheOrder() throws Exception {
        Fixture f = fixture();
        reorder(f.classId(), f.annaId(), f.miaId(), f.zoeId());
        String copyName = "Order-Kopie-" + f.unique();

        http.post("/classes/" + f.classId() + "/duplicate", Map.of("name", copyName, "schoolYear", "2026/27"));

        Long copyId = SchoolClass.find("name", copyName).<SchoolClass>firstResult().id;
        assertOrder(http.get("/classes/" + copyId).body(), f.anna(), f.mia(), f.zoe());
    }

    @Test
    void reorder_isRefusedWhenTheListIsIncomplete() throws Exception {
        Fixture f = fixture();

        HttpResponse<String> response = reorder(f.classId(), f.miaId(), f.zoeId());

        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("Bitte laden Sie die Seite neu"), response.body());
        assertOrder(classPageOf(f), f.zoe(), f.anna(), f.mia());
    }

    @Test
    void reorder_isOnlyForTheClassAdmin() throws Exception {
        String unique = Long.toString(System.nanoTime());
        Long[] ids = QuarkusTransaction.requiringNew().call(() -> {
            SchoolClass foreign = new SchoolClass();
            foreign.name = "Order-Fachlehrer-Klasse-" + unique;
            foreign.schoolYear = "2025/26";
            foreign.persist();
            ClassTeacher devUserAsFachlehrer = new ClassTeacher();
            devUserAsFachlehrer.schoolClass = foreign;
            devUserAsFachlehrer.teacherSubject = "dev-user";
            devUserAsFachlehrer.role = ClassTeacherRole.FACHLEHRER;
            devUserAsFachlehrer.persist();
            Student student = new Student();
            student.schoolClass = foreign;
            student.name = "Nur-" + unique;
            student.persist();
            return new Long[] {foreign.id, student.id};
        });

        assertEquals(404, reorder(ids[0], ids[1]).statusCode());
        assertFalse(http.get("/classes/" + ids[0]).body().contains("drag-handle"));
    }

    private HttpResponse<String> reorder(Long classId, Long... studentIds) throws Exception {
        String body = List.of(studentIds).stream().map(id -> "studentIds=" + id).collect(Collectors.joining("&"));
        return http.post("/classes/" + classId + "/students/order", body);
    }

    private String classPageOf(Fixture f) throws Exception {
        return http.get("/classes/" + f.classId()).body();
    }

    private static void assertOrder(String page, String... names) {
        int last = -1;
        for (String name : names) {
            int at = page.indexOf(name);
            assertTrue(at > last, name + " is not after the previous name in: " + page);
            last = at;
        }
    }

    private record Fixture(String unique, Long classId, Long zoeId, Long annaId, Long miaId) {
        String zoe() { return "Zoe-" + unique; }
        String anna() { return "Anna-" + unique; }
        String mia() { return "Mia-" + unique; }
    }

    /** Entered as Zoe, Anna, Mia: neither alphabetical nor reversed. */
    private Fixture fixture() throws Exception {
        String unique = Long.toString(System.nanoTime());
        String className = "Order-Klasse-" + unique;
        http.post("/classes", Map.of("name", className, "schoolYear", "2025/26"));
        Long classId = SchoolClass.find("name", className).<SchoolClass>firstResult().id;
        for (String first : List.of("Zoe", "Anna", "Mia")) {
            http.post("/classes/" + classId + "/students", Map.of("name", first + "-" + unique));
        }
        return new Fixture(unique, classId, idOf("Zoe-" + unique), idOf("Anna-" + unique), idOf("Mia-" + unique));
    }

    private static Long idOf(String name) {
        return Student.find("name", name).<Student>firstResult().id;
    }
}
