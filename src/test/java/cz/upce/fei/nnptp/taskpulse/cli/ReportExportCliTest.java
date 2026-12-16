package cz.upce.fei.nnptp.taskpulse.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import cz.upce.fei.nnptp.taskpulse.domain.Priority;
import cz.upce.fei.nnptp.taskpulse.domain.Project;
import cz.upce.fei.nnptp.taskpulse.domain.Task;
import cz.upce.fei.nnptp.taskpulse.domain.TaskState;
import cz.upce.fei.nnptp.taskpulse.service.ProjectService;
import cz.upce.fei.nnptp.taskpulse.service.TaskService;
import cz.upce.fei.nnptp.taskpulse.storage.InMemoryProjectRepository;
import cz.upce.fei.nnptp.taskpulse.storage.InMemoryTaskRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReportExportCliTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 4);

    private final ByteArrayOutputStream output = new ByteArrayOutputStream();
    private final ByteArrayOutputStream errors = new ByteArrayOutputStream();

    @TempDir
    Path directory;

    private ProjectService projects;
    private TaskService tasks;
    private Project project;
    private TaskPulseCli cli;

    @BeforeEach
    void setUp() {
        var projectRepository = new InMemoryProjectRepository();
        var taskRepository = new InMemoryTaskRepository();
        projects = new ProjectService(projectRepository, taskRepository);
        Clock clock = Clock.fixed(Instant.parse("2026-11-03T23:30:00Z"), ZoneId.of("Europe/Prague"));
        tasks = new TaskService(taskRepository, projectRepository, clock);
        project = projects.createProject("Cesky projekt", "Prehled prace");
        cli = new TaskPulseCli(projects, tasks,
                new PrintStream(output, true, StandardCharsets.UTF_8),
                new PrintStream(errors, true, StandardCharsets.UTF_8),
                clock);
    }

    @Test
    void printsOnlySelectedProjectWithMetricsAndDoesNotMutateTasks() {
        Task late = tasks.createTask(project.getId(), "Late", "", Priority.HIGH, 30, TODAY.minusDays(1));
        tasks.transitionTask(late.getId(), TaskState.IN_PROGRESS);
        tasks.logWork(late.getId(), 15, "Developer", "Work");
        Task today = tasks.createTask(project.getId(), "Today", "", Priority.LOW, null, TODAY);
        Task done = tasks.createTask(project.getId(), "Done", "", Priority.MEDIUM, 0, TODAY.minusDays(2));
        tasks.transitionTask(done.getId(), TaskState.IN_PROGRESS);
        tasks.logWork(done.getId(), 5, "Developer", "Done");
        tasks.transitionTask(done.getId(), TaskState.DONE);
        Project other = projects.createProject("Other", "");
        Task excluded = tasks.createTask(other.getId(), "Excluded", "", Priority.HIGH, null, TODAY.minusDays(1));

        assertThat(cli.executeLine(commandMarkdown())).isTrue();

        assertThat(stdout()).contains(
                        "# Project Summary: Cesky projekt",
                        "| Overdue | 1 |",
                        "| Total recorded minutes | 20 |",
                        "| TODO | 1 |",
                        "| IN_PROGRESS | 1 |",
                        "| DONE | 1 |")
                .contains(late.getId().toString(), today.getId().toString(), done.getId().toString())
                .doesNotContain(excluded.getId().toString())
                .containsSubsequence("| Done |", "| Late |", "| Today |");
        assertThat(stderr()).isEmpty();
        assertThat(tasks.listTasks()).hasSize(4);
        assertThat(late.getState()).isEqualTo(TaskState.IN_PROGRESS);
        assertThat(late.getTotalRecordedMinutes()).isEqualTo(15);
        assertThat(today.getEstimatedMinutes()).isNull();
        assertThat(project.getName()).isEqualTo("Cesky projekt");
    }

    @Test
    void exportsEmptyProjectAsMarkdown() {
        cli.executeLine(commandMarkdown());
        assertThat(stdout()).contains("| TODO | 0 |", "| DONE | 0 |", "| Overdue | 0 |",
                "| Total recorded minutes | 0 |");
        assertThat(stderr()).isEmpty();
    }

    @Test
    void exportsJsonToConsoleUsingMergedJsonExporter() {
        Task task = tasks.createTask(project.getId(), "Json task", "", Priority.LOW, null, TODAY);

        cli.executeLine(commandJson());

        assertThat(stdout()).contains(
                "\"name\": \"Cesky projekt\"",
                "\"description\": \"Prehled prace\"",
                "\"overdueCount\": 0",
                "\"totalRecordedMinutes\": 0",
                "\"title\": \"Json task\"",
                "\"estimatedMinutes\": null",
                task.getId().toString());
        assertThat(stderr()).isEmpty();
    }

    @Test
    void exportsCsvToConsole() {
        Task task = tasks.createTask(project.getId(), "Csv, task", "", Priority.LOW, 60, TODAY);
        tasks.transitionTask(task.getId(), TaskState.IN_PROGRESS);
        tasks.logWork(task.getId(), 15, "Developer", "");

        cli.executeLine("report export " + project.getId() + " --format csv");

        assertThat(stdout())
                .startsWith("id,title,state,priority,dueDate,estimatedMinutes,recordedMinutes,varianceMinutes\n")
                .contains(task.getId() + ",\"Csv, task\",IN_PROGRESS,LOW,2026-11-04,60,15,-45\n");
        assertThat(stderr()).isEmpty();
    }

    @Test
    void writesUtf8MarkdownToQuotedPathAndAcceptsOptionsInEitherOrder() throws Exception {
        Path file = directory.resolve("prehled-projektu.md");
        cli.executeLine(commandMarkdown());
        String expected = stdout();
        output.reset();

        cli.executeLine("report EXPORT " + project.getId() + " --OUTPUT \"" + file + "\" --FORMAT MARKDOWN");

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(expected);
        assertThat(stdout()).contains("Report exported to: " + file).doesNotContain("# Project Summary");
        assertThat(stderr()).isEmpty();
    }

    @Test
    void writesJsonReportToFile() throws Exception {
        Path file = directory.resolve("report.json");
        cli.executeLine(commandJson() + " --output \"" + file + "\"");

        String content = Files.readString(file, StandardCharsets.UTF_8);
        assertThat(content).contains("\"name\": \"Cesky projekt\"", "\"tasks\": []");
        assertThat(stdout()).contains("Report exported to: " + file);
        assertThat(stderr()).isEmpty();
    }

    @Test
    void exportedJsonFileCanBeParsedAsUtf8Json() throws Exception {
        Project czech = projects.createProject("Český \"projekt\"", "Řádek 1\nŘádek 2");
        Task task = tasks.createTask(czech.getId(), "Úkol 🐎", "", Priority.HIGH, 30, TODAY.minusDays(1));
        tasks.transitionTask(task.getId(), TaskState.IN_PROGRESS);
        tasks.logWork(task.getId(), 45, "Developer", "");
        Path file = directory.resolve("zpráva.json");

        cli.executeLine("report export " + czech.getId() + " --format json --output \"" + file + "\"");

        JsonNode report = new ObjectMapper().readTree(file.toFile());
        assertThat(report.path("project").path("name").textValue()).isEqualTo("Český \"projekt\"");
        assertThat(report.path("project").path("description").textValue()).isEqualTo("Řádek 1\nŘádek 2");
        assertThat(report.path("metrics").path("overdueCount").longValue()).isEqualTo(1);
        assertThat(report.path("metrics").path("totalVarianceMinutes").longValue()).isEqualTo(15);
        JsonNode parsedTask = report.path("tasks").get(0);
        assertThat(parsedTask.path("id").textValue()).isEqualTo(task.getId().toString());
        assertThat(parsedTask.path("title").textValue()).isEqualTo("Úkol 🐎");
        assertThat(parsedTask.path("recordedMinutes").longValue()).isEqualTo(45);
        assertThat(stderr()).isEmpty();
    }

    @Test
    void neverOverwritesExistingFile() throws Exception {
        Path file = directory.resolve("existing.md");
        Files.writeString(file, "Keep this content");

        cli.executeLine(commandMarkdown() + " --output \"" + file + "\"");

        assertThat(Files.readString(file)).isEqualTo("Keep this content");
        assertThat(stdout()).isEmpty();
        assertThat(stderr()).contains("Output already exists", "Choose a new file path", "--overwrite");
    }

    @Test
    void overwritesExistingFileWhenOverwriteIsGiven() throws Exception {
        Path file = directory.resolve("existing.md");
        Files.writeString(file, "Old content ".repeat(1_000));
        cli.executeLine(commandMarkdown());
        String expected = stdout();
        output.reset();

        cli.executeLine(commandMarkdown() + " --output \"" + file + "\" --overwrite");

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(expected);
        assertThat(stdout()).contains("Report exported to: " + file);
        assertThat(stderr()).isEmpty();
    }

    @Test
    void overwriteCreatesMissingFileAndAcceptsAnyOptionOrder() throws Exception {
        Path file = directory.resolve("created-report.json");

        cli.executeLine("report export " + project.getId() + " --OVERWRITE --output \"" + file + "\" --format json");

        assertThat(stderr()).isEmpty();
        assertThat(stdout()).contains("Report exported to: " + file);
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).contains("\"name\": \"Cesky projekt\"");
    }

    @Test
    void rejectsOverwriteWithoutOutput() {
        cli.executeLine(commandMarkdown() + " --overwrite");

        assertThat(stdout()).isEmpty();
        assertThat(stderr()).contains("Invalid argument:", "--overwrite requires --output");
    }

    @Test
    void reportsMissingOutputDirectoryWithoutSuccessMessage() {
        Path file = directory.resolve("missing/report.md");
        cli.executeLine(commandMarkdown() + " --output \"" + file + "\"");
        assertThat(file).doesNotExist();
        assertThat(stdout()).isEmpty();
        assertThat(stderr()).contains("Cannot write report").doesNotContain("Unexpected error");
    }

    @Test
    void rejectsDirectoryAsOutput() {
        cli.executeLine(commandMarkdown() + " --output \"" + directory + "\"");
        assertThat(directory).isDirectory();
        assertThat(stdout()).isEmpty();
        assertThat(stderr()).contains("Error:");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "--format",
            "--format --output report.md",
            "--format yaml",
            "--format markdown --output",
            "--format markdown --unknown value",
            "--format markdown --format markdown",
            "--format markdown extra",
            "--format markdown --output first.md --output second.md",
            "--format --overwrite",
            "--format markdown --overwrite --overwrite"
    })
    void rejectsInvalidOptionsBeforeWritingAnything(String options) throws Exception {
        Path file = directory.resolve("must-not-exist.md");
        cli.executeLine("report export " + project.getId() + " --output \"" + file + "\" " + options);
        assertThat(stdout()).isEmpty();
        assertThat(stderr()).contains("Invalid argument:");
        assertThat(file).doesNotExist();
        try (var files = Files.list(directory)) {
            assertThat(files).isEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"report", "report export", "report unknown", "report unknown ignored"})
    void explainsCommandUsage(String command) {
        cli.executeLine(command);
        assertThat(stdout()).isEmpty();
        assertThat(stderr()).contains("Usage: report export <project-id> --format <markdown|json|csv>");
    }

    @Test
    void rejectsInvalidProjectId() {
        cli.executeLine("report export not-a-uuid --format markdown");
        assertThat(stdout()).isEmpty();
        assertThat(stderr()).contains("Invalid argument:").doesNotContain("Unexpected error");
    }

    @Test
    void unknownProjectDoesNotCreateOutputFile() {
        Path file = directory.resolve("unknown.md");
        cli.executeLine("report export " + UUID.randomUUID() + " --format markdown --output \"" + file + "\"");
        assertThat(file).doesNotExist();
        assertThat(stdout()).isEmpty();
        assertThat(stderr()).contains("Project not found");
    }

    @ParameterizedTest
    @ValueSource(strings = {"markdown", "json"})
    void overflowingProjectTotalIsReportedWithoutCreatingOutputFile(String format) {
        for (long minutes : new long[] {Long.MAX_VALUE, 1}) {
            Task task = tasks.createTask(project.getId(), "Task " + minutes, "", Priority.MEDIUM, null, null);
            tasks.transitionTask(task.getId(), TaskState.IN_PROGRESS);
            tasks.logWork(task.getId(), minutes, "Developer", "");
        }
        Path file = directory.resolve("overflow." + format);

        cli.executeLine("report export " + project.getId() + " --format " + format + " --output \"" + file + "\"");

        assertThat(file).doesNotExist();
        assertThat(stdout()).isEmpty();
        assertThat(stderr()).contains("Error: Project total recorded minutes exceed the supported maximum");
    }

    @Test
    void helpDocumentsFormatOutputAndOverwriteBehavior() {
        cli.executeLine("help");
        assertThat(stdout()).contains(
                "report export <project-id> --format <markdown|json|csv> [--output <file-path> [--overwrite]]",
                "Existing files are replaced only with --overwrite");
    }

    private String commandMarkdown() {
        return "report export " + project.getId() + " --format markdown";
    }

    private String commandJson() {
        return "report export " + project.getId() + " --format json";
    }

    private String stdout() {
        return output.toString(StandardCharsets.UTF_8);
    }

    private String stderr() {
        return errors.toString(StandardCharsets.UTF_8);
    }
}
