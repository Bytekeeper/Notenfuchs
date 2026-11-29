package de.notenfuchs.e2e;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Mouse;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.BoundingBox;
import com.microsoft.playwright.options.LoadState;
import io.quarkiverse.playwright.InjectPlaywright;
import io.quarkiverse.playwright.WithPlaywright;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URL;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

/** Reordering students on the class page by dragging the handle and with the arrow keys. Server rules: {@code StudentOrderIT}. */
@QuarkusTest
@WithPlaywright
class StudentOrderE2EIT {

    @TestHTTPResource("/")
    URL rootUrl;

    @InjectPlaywright
    BrowserContext context;

    private Page page;

    @BeforeEach
    void openPage() {
        page = context.newPage();
    }

    @Test
    void dragAndArrowKeysMoveAStudentAndTheOrderIsSaved() {
        String unique = Long.toString(System.nanoTime());
        String className = "E2E-Order-" + unique;
        String first = "E2E-Erst-" + unique;
        String second = "E2E-Zweit-" + unique;
        String third = "E2E-Dritt-" + unique;

        page.navigate("http://host.testcontainers.internal:" + rootUrl.getPort() + "/");
        AddPanels.open(page, "+ Klasse anlegen");
        page.locator("#name").fill(className);
        page.locator("#schoolYear").fill("2025/26");
        page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Anlegen").setExact(true)).click();
        page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName(className)).click();
        Locator studentList = page.locator("#student-list-fragment");
        for (String student : new String[] {first, second, third}) {
            page.locator("#studentName").fill(student);
            page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Hinzufügen")).click();
            assertThat(studentList).containsText(student);
        }
        Locator names = studentList.locator("tr[data-student-id] .rename-display");
        assertThat(names).hasText(new String[] {first, second, third});

        // Drag the third student above the first, in small steps like a real hand.
        BoundingBox handle = handleOf(third).boundingBox();
        BoundingBox target = studentList.locator("tr[data-student-id]").first().boundingBox();
        page.mouse().move(handle.x + handle.width / 2, handle.y + handle.height / 2);
        page.mouse().down();
        page.mouse().move(handle.x + handle.width / 2, target.y + 2, new Mouse.MoveOptions().setSteps(10));
        page.mouse().up();
        page.waitForLoadState(LoadState.NETWORKIDLE);
        assertThat(names).hasText(new String[] {third, first, second});

        // The keyboard way: the first student's handle, one row down.
        handleOf(first).press("ArrowDown");
        page.waitForLoadState(LoadState.NETWORKIDLE);
        assertThat(names).hasText(new String[] {third, second, first});
        assertThat(handleOf(first)).isFocused();

        page.reload();
        assertThat(names).hasText(new String[] {third, second, first});
    }

    private Locator handleOf(String student) {
        return page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName(student + " verschieben"));
    }
}
