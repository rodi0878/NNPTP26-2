package cz.upce.fei.nnptp.taskpulse;

import cz.upce.fei.nnptp.taskpulse.domain.Project;
import cz.upce.fei.nnptp.taskpulse.storage.IWorkspaceUnitOfWork;
import cz.upce.fei.nnptp.taskpulse.storage.csv.CsvStorageManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DataDirectoryAppTest {

    @TempDir
    Path tempDir;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void customDirectoryIsUsedForSavingAndLoading(boolean equalsSyntax) {
        Path selected = tempDir.resolve("school workspace");
        String[] create = equalsSyntax
                ? new String[]{"--data-dir=" + selected, "project", "add", "Course with spaces"}
                : new String[]{"--data-dir", selected.toString(), "project", "add", "Course with spaces"};

        Session created = run("", create);
        Session listed = run("", "--data-dir", selected.toString(), "project", "list");

        assertThat(created.err()).isEmpty();
        assertThat(listed.err()).isEmpty();
        assertThat(listed.out()).contains("Course with spaces");
        assertThat(projectNames(selected)).containsExactly("Course with spaces");
        assertThat(fallbackDirectory()).doesNotExist();
    }

    @Test
    void selectingOnlyDirectoryStartsInteractiveSession() {
        Path selected = tempDir.resolve("interactive");

        Session session = run("project add Interactive\nexit\n", "--data-dir", selected.toString());

        assertThat(session.out()).startsWith("TaskPulse CLI");
        assertThat(session.err()).isEmpty();
        assertThat(projectNames(selected)).containsExactly("Interactive");
        assertThat(fallbackDirectory()).doesNotExist();
    }

    @Test
    void separateDirectoriesKeepIndependentWorkspaces() {
        Path school = tempDir.resolve("school");
        Path personal = tempDir.resolve("personal");

        run("", "--data-dir", school.toString(), "project", "add", "School");
        run("", "--data-dir=" + personal, "project", "add", "Personal");

        assertThat(projectNames(school)).containsExactly("School");
        assertThat(projectNames(personal)).containsExactly("Personal");
        assertThat(fallbackDirectory()).doesNotExist();
    }

    @Test
    void commandWithoutDirectoryOptionStillUsesDefaultDirectory() {
        Session session = run("", "project", "add", "Default");

        assertThat(session.err()).isEmpty();
        assertThat(projectNames(fallbackDirectory())).containsExactly("Default");
    }

    @Test
    void helpExplainsHowToSelectDirectory() {
        Session session = run("", "help");

        assertThat(session.out()).contains("Startup:", "--data-dir <path>", "--data-dir=<path>", "default: .taskpulse");
        assertThat(session.err()).isEmpty();
    }

    @Test
    void demoStillRunsWithSelectedDirectory() {
        Path selected = tempDir.resolve("demo");

        Session session = run("", "--data-dir", selected.toString(), "--demo");

        assertThat(session.out()).contains("=== Demo Finished Successfully ===");
        assertThat(session.err()).isEmpty();
        assertThat(fallbackDirectory()).doesNotExist();
    }

    @ParameterizedTest
    @ValueSource(strings = {"--data-dir", "--data-dir=", "--data-dir=   ", "--data-dir=bad\u0000path"})
    void invalidDirectoryOptionReportsErrorBeforeOpeningWorkspace(String argument) {
        Session session = run("", argument);

        assertThat(session.err()).startsWith("Invalid argument:");
        assertThat(session.err()).doesNotContain("\tat ");
        assertThat(session.out()).isEmpty();
        assertThat(fallbackDirectory()).doesNotExist();
    }

    @Test
    void anotherSwitchCannotBeConsumedAsDirectory() {
        Session session = run("", "--data-dir", "--demo");

        assertThat(session.err()).contains("Missing value for --data-dir");
        assertThat(session.out()).isEmpty();
        assertThat(fallbackDirectory()).doesNotExist();
    }

    private List<String> projectNames(Path directory) {
        try (IWorkspaceUnitOfWork workspace = new CsvStorageManager(directory).openUnitOfWork()) {
            return workspace.projects().findAll().stream().map(Project::getName).toList();
        }
    }

    private Path fallbackDirectory() {
        return tempDir.resolve("default");
    }

    private Session run(String input, String... args) {
        InputStream originalIn = System.in;
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(output, true, StandardCharsets.UTF_8);
             PrintStream err = new PrintStream(errors, true, StandardCharsets.UTF_8)) {
            System.setIn(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)));
            System.setOut(out);
            System.setErr(err);
            TaskPulseApp.run(args, fallbackDirectory());
        } finally {
            System.setIn(originalIn);
            System.setOut(originalOut);
            System.setErr(originalErr);
        }
        return new Session(output.toString(StandardCharsets.UTF_8), errors.toString(StandardCharsets.UTF_8));
    }

    private record Session(String out, String err) {}
}
