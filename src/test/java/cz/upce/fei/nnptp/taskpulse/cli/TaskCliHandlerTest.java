package cz.upce.fei.nnptp.taskpulse.cli;

import cz.upce.fei.nnptp.taskpulse.domain.Priority;
import cz.upce.fei.nnptp.taskpulse.domain.TaskState;
import cz.upce.fei.nnptp.taskpulse.domain.exception.ResourceNotFoundException;
import cz.upce.fei.nnptp.taskpulse.domain.exception.ValidationException;
import cz.upce.fei.nnptp.taskpulse.service.ProjectService;
import cz.upce.fei.nnptp.taskpulse.service.TaskService;
import cz.upce.fei.nnptp.taskpulse.storage.InMemoryProjectRepository;
import cz.upce.fei.nnptp.taskpulse.storage.InMemoryTaskRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

class TaskCliHandlerTest {
    private ByteArrayOutputStream stdout;
    private ByteArrayOutputStream stderr;
    private ProjectService projects;
    private TaskService tasks;
    private TaskCliHandler handler;
    private UUID projectId;

    @BeforeEach
    void setUp() {
        stdout = new ByteArrayOutputStream();
        stderr = new ByteArrayOutputStream();
        var projectRepo = new InMemoryProjectRepository();
        var taskRepo = new InMemoryTaskRepository();
        projects = new ProjectService(projectRepo, taskRepo);
        tasks = new TaskService(taskRepo, projectRepo);
        projectId = projects.createProject("Course", "").getId();
        handler = new TaskCliHandler(projects, tasks, () -> "n",
                new PrintStream(stdout, true, StandardCharsets.UTF_8),
                new PrintStream(stderr, true, StandardCharsets.UTF_8));
    }

    @Test
    void emptyAndIncompleteCommandsPrintUsage() {
        handler.handle(List.of());
        handler.handle(List.of("add", projectId.toString()));
        handler.handle(List.of("show"));
        handler.handle(List.of("transition", UUID.randomUUID().toString()));
        handler.handle(List.of("label", "add"));
        handler.handle(List.of("delete"));
        assertThat(stderr.toString(StandardCharsets.UTF_8))
                .contains("Usage: task <add|update|list|show|transition|label|move|delete>",
                        "Usage: task add", "Usage: task show", "Usage: task transition",
                        "Usage: task label", "Usage: task delete");
    }

    @Test
    void showRejectsExtraArguments() {
        var task = tasks.createTask(projectId, "Review", "", Priority.MEDIUM, null, null);

        handler.handle(List.of("show", task.getId().toString(), "extra"));

        assertThat(stderr.toString(StandardCharsets.UTF_8))
                .contains("Usage: task show <task-id>");
        assertThat(stdout.toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    void updateRejectsDuplicateOptionsWithoutChangingTask() {
        var task = tasks.createTask(projectId, "Original", "", Priority.MEDIUM, null, null);

        assertThatThrownBy(() -> handler.handle(List.of("update", task.getId().toString(),
                "--title", "First", "--TITLE", "Second")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Duplicate option: --title");

        assertThat(tasks.getTask(task.getId()).getTitle()).isEqualTo("Original");
    }

    @Test
    void addDefaultsToMediumPriorityAndEmptyDescription() {
        handler.handle(List.of("ADD", projectId.toString(), "Implement"));
        var task = tasks.listTasks().get(0);
        assertThat(task.getTitle()).isEqualTo("Implement");
        assertThat(task.getDescription()).isEmpty();
        assertThat(task.getPriority()).isEqualTo(Priority.MEDIUM);
        assertThat(stdout.toString(StandardCharsets.UTF_8)).contains("Task created:");
    }

    @Test
    void projectAndTaskArgumentsAcceptSixCharacterUuidPrefixes() {
        handler.handle(List.of("add", projectId.toString().substring(0, 6), "Implement"));
        var task = tasks.listTasks().get(0);
        assertThat(task.getProjectId()).isEqualTo(projectId);

        stdout.reset();
        handler.handle(List.of("show", task.getId().toString().substring(0, 6)));
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains(task.getId().toString(), "Title:       Implement");
    }

    @Test
    void listAcceptsProjectPrefixWithLabelFilter() {
        var task = tasks.createTask(projectId, "Selected", "", Priority.MEDIUM, null, null);
        tasks.addLabel(task.getId(), "backend");

        handler.handle(List.of("list", "--project", projectId.toString().substring(0, 6),
                "--label", "backend"));

        assertThat(stdout.toString(StandardCharsets.UTF_8)).contains("Selected");
    }

    @ParameterizedTest
    @CsvSource(value = {"2026-02-03, 2026-02-03", "none, -"}, nullValues = "none")
    void listDisplaysDueDateOrDash(String dueDateText, String expectedDate) {
        LocalDate dueDate = dueDateText == null ? null : LocalDate.parse(dueDateText);
        var task = tasks.createTask(projectId, "Scheduled task", "", Priority.HIGH, null, dueDate);

        handler.handle(List.of("list"));

        assertThat(stdout.toString(StandardCharsets.UTF_8).lines()).containsExactly(
                task.getId() + " | TODO | HIGH | " + expectedDate + " | Scheduled task");
        assertThat(stderr.toString(StandardCharsets.UTF_8)).isEmpty();
        assertThat(tasks.getTask(task.getId()).getDueDate()).isEqualTo(dueDate);
    }

    @Test
    void listShowsDatesInDueDateSortOrderWithUndatedTasksLast() {
        var later = tasks.createTask(projectId, "Alpha", "", Priority.MEDIUM, null,
                LocalDate.of(2026, 12, 20));
        var undated = tasks.createTask(projectId, "Beta", "", Priority.MEDIUM, null, null);
        var earlier = tasks.createTask(projectId, "Gamma", "", Priority.MEDIUM, null,
                LocalDate.of(2026, 12, 10));

        handler.handle(List.of("list", "--sort", "duedate"));

        assertThat(stdout.toString(StandardCharsets.UTF_8).lines()).containsExactly(
                earlier.getId() + " | TODO | MEDIUM | 2026-12-10 | Gamma",
                later.getId() + " | TODO | MEDIUM | 2026-12-20 | Alpha",
                undated.getId() + " | TODO | MEDIUM | - | Beta");
        assertThat(stderr.toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    void listShowsDueDateForTasksMatchingDateRange() {
        var selected = tasks.createTask(projectId, "Selected", "", Priority.LOW, null,
                LocalDate.of(2026, 12, 15));
        tasks.createTask(projectId, "Outside range", "", Priority.LOW, null,
                LocalDate.of(2026, 12, 20));
        tasks.createTask(projectId, "Undated", "", Priority.LOW, null, null);

        handler.handle(List.of("list", "--from", "2026-12-14", "--to", "2026-12-16"));

        assertThat(stdout.toString(StandardCharsets.UTF_8).lines()).containsExactly(
                selected.getId() + " | TODO | LOW | 2026-12-15 | Selected");
        assertThat(stderr.toString(StandardCharsets.UTF_8)).isEmpty();
        assertThat(tasks.listTasks()).hasSize(3);
    }

    @Test
    void listShowsDueDateTogetherWithEstimateOverrun() {
        var task = tasks.createTask(projectId, "Review", "", Priority.HIGH, 30,
                LocalDate.of(2026, 12, 10));
        tasks.transitionTask(task.getId(), TaskState.IN_PROGRESS);
        tasks.logWork(task.getId(), 45, "Dev", "Review");

        handler.handle(List.of("list", "--exceeded", "10"));

        assertThat(stdout.toString(StandardCharsets.UTF_8).lines()).containsExactly(
                task.getId() + " | IN_PROGRESS | HIGH | 2026-12-10 | Review | 15 min over estimate");
        assertThat(stderr.toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    void addAcceptsDescriptionPriorityEstimateAndDueDate() {
        handler.handle(List.of("add", projectId.toString(), "Implement", "CSV escaping",
                "--priority", "high", "--estimate", "90", "--due", "2026-12-01"));
        var task = tasks.listTasks().get(0);
        assertThat(task.getDescription()).isEqualTo("CSV escaping");
        assertThat(task.getPriority()).isEqualTo(Priority.HIGH);
        assertThat(task.getEstimatedMinutes()).isEqualTo(90);
        assertThat(task.getDueDate()).isEqualTo(LocalDate.of(2026, 12, 1));
    }

    @Test
    void addAcceptsOptionsWithoutDescription() {
        handler.handle(List.of("add", projectId.toString(), "Implement", "--ESTIMATE", "0"));
        var task = tasks.listTasks().get(0);
        assertThat(task.getDescription()).isEmpty();
        assertThat(task.getPriority()).isEqualTo(Priority.MEDIUM);
        assertThat(task.getEstimatedMinutes()).isZero();
        assertThat(task.getDueDate()).isNull();
    }

    @Test
    void addAcceptsSwitchLikeDescriptionWithEqualsSyntax() {
        handler.handle(List.of("add", projectId.toString(), "Implement", "--desc=--verbose details"));

        assertThat(tasks.listTasks()).hasSize(1);
        assertThat(tasks.listTasks().get(0).getDescription()).isEqualTo("--verbose details");
    }

    @Test
    void addAcceptsDescriptionWithSpaceSyntax() {
        handler.handle(List.of("add", projectId.toString(), "Implement", "--desc", "plain description"));

        assertThat(tasks.listTasks()).hasSize(1);
        assertThat(tasks.listTasks().get(0).getDescription()).isEqualTo("plain description");
    }

    @Test
    void addRejectsSwitchLikeDescriptionWithSpaceSyntax() {
        assertThatThrownBy(() -> handler.handle(
                List.of("add", projectId.toString(), "Implement", "--desc", "--verbose details")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Missing value for --desc");
        assertThat(tasks.listTasks()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void addUsesLastDescriptionWhenSpecifiedTwice(boolean equalsSyntax) {
        List<String> args = new ArrayList<>(List.of("add", projectId.toString(), "Implement", "positional"));
        if (equalsSyntax) {
            args.add("--desc=option");
        } else {
            args.add("--desc");
            args.add("option");
        }

        handler.handle(args);

        assertThat(tasks.listTasks()).hasSize(1);
        assertThat(tasks.listTasks().get(0).getDescription()).isEqualTo("option");
    }

    @Test
    void addUsesLastDescOptionValue() {
        handler.handle(List.of("add", projectId.toString(), "Implement", "--desc=first", "--desc=second"));

        assertThat(tasks.listTasks()).hasSize(1);
        assertThat(tasks.listTasks().get(0).getDescription()).isEqualTo("second");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "--priority|URGENT|Invalid priority",
            "--estimate|soon|Invalid estimate",
            "--due|2026-02-30|Invalid date",
            "--deadline|2026-12-01|Unknown task add option: '--deadline'",
            "Description|extra|Unknown task add option: 'Description'"
    })
    void addRejectsInvalidOptionsWithoutCreatingTask(String option, String value, String message) {
        assertThatThrownBy(() -> handler.handle(List.of("add", projectId.toString(), "Implement", "", option, value)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(message);
        assertThat(tasks.listTasks()).isEmpty();
    }

    @Test
    void addRejectsOptionWithoutValue() {
        assertThatThrownBy(() -> handler.handle(List.of("add", projectId.toString(), "Implement", "--priority")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Missing value for --priority");
        assertThatThrownBy(() -> handler.handle(List.of("add", projectId.toString(), "Implement", "--due", "--priority", "LOW")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Missing value for --due");
        assertThat(tasks.listTasks()).isEmpty();
    }

    @Test
    void addRejectsNegativeEstimateWithoutCreatingTask() {
        assertThatThrownBy(() -> handler.handle(List.of("add", projectId.toString(), "Implement", "--estimate", "-5")))
                .isInstanceOf(ValidationException.class).hasMessageContaining("cannot be negative");
        assertThat(tasks.listTasks()).isEmpty();
    }


    @Test
    void searchAcceptsLiteralStartingWithDoubleDash() {
        tasks.createTask(projectId, "Fix --overdue flag", "", Priority.HIGH, null, null);
        tasks.createTask(projectId, "Unrelated", "", Priority.MEDIUM, null, null);
        handler.handle(List.of("list", "--search=--overdue"));
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("Fix --overdue flag")
                .doesNotContain("Unrelated");
    }

    @Test
    void invalidFilterValuesDescribeTheError() {
        assertThatThrownBy(() -> handler.handle(List.of("list", "--state", "INVALID")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Invalid task state");
        assertThatThrownBy(() -> handler.handle(List.of("list", "--priority", "INVALID")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Invalid priority");
        assertThatThrownBy(() -> handler.handle(List.of("list", "--sort", "INVALID")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Invalid sort order");
        assertThatThrownBy(() -> handler.handle(List.of("list", "--from", "tomorrow")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Invalid date");
        assertThatThrownBy(() -> handler.handle(List.of("list", "--exceeded", "several")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("--exceeded expects");
    }


    @Test
    void combinedProjectStateAndPriorityFiltersMatchOneTask() {
        var first = tasks.createTask(projectId, "Selected", "", Priority.HIGH, null, null);
        tasks.transitionTask(first.getId(), TaskState.IN_PROGRESS);
        tasks.createTask(projectId, "Other priority", "", Priority.LOW, null, null);
        handler.handle(List.of("list", "--project", projectId.toString(),
                "--state", "IN_PROGRESS", "--priority", "HIGH"));
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("Selected").doesNotContain("Other priority");
    }

    @Test
    void listFindsAllTasksWithTheExactLabel() {
        var database = tasks.createTask(projectId, "Database change", "", Priority.MEDIUM, null, null);
        tasks.addLabel(database.getId(), "backend");
        var endpoint = tasks.createTask(projectId, "API endpoint", "", Priority.MEDIUM, null, null);
        tasks.addLabel(endpoint.getId(), "api");
        tasks.addLabel(endpoint.getId(), "backend");
        var docs = tasks.createTask(projectId, "Backend documentation", "", Priority.MEDIUM, null, null);
        tasks.addLabel(docs.getId(), "backend-docs");

        handler.handle(List.of("list", "--label", " BACKEND "));

        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains(database.getTitle(), endpoint.getTitle()).doesNotContain(docs.getTitle());
    }

    @Test
    void listReportsNoTasksWhenTheLabelDoesNotMatch() {
        var task = tasks.createTask(projectId, "Documentation", "", Priority.MEDIUM, null, null);
        tasks.addLabel(task.getId(), "docs");

        handler.handle(List.of("list", "--label", "backend"));

        assertThat(stdout.toString(StandardCharsets.UTF_8).strip()).isEqualTo("No tasks found.");
        assertThat(stderr.toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    void labelsCanBeAddedAndRemoved() {
        var task = tasks.createTask(projectId, "Review", "", Priority.MEDIUM, null, null);
        handler.handle(List.of("label", "ADD", task.getId().toString(), "backend"));
        assertThat(tasks.getTask(task.getId()).getLabels()).contains("backend");
        handler.handle(List.of("label", "remove", task.getId().toString(), "backend"));
        assertThat(tasks.getTask(task.getId()).getLabels()).doesNotContain("backend");
        assertThat(stdout.toString(StandardCharsets.UTF_8)).contains("Label 'backend' added", "Label 'backend' removed");
    }

    @Test
    void unknownLabelAndTaskActionsPrintErrors() {
        var task = tasks.createTask(projectId, "Review", "", Priority.MEDIUM, null, null);
        handler.handle(List.of("label", "rename", task.getId().toString(), "backend"));
        handler.handle(List.of("unknown"));
        assertThat(stderr.toString(StandardCharsets.UTF_8))
                .contains("Unknown label action: rename", "Unknown task action: 'unknown'");
        assertThat(tasks.getTask(task.getId()).getLabels()).isEmpty();
    }

    @Test
    void showWithoutEstimateAndLabelsDisplaysFallbacks() {
        var task = tasks.createTask(projectId, "Review", "", Priority.MEDIUM, null, null);
        handler.handle(List.of("show", task.getId().toString()));
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("Estimate:    not estimated", "Due date:    none",
                        "Labels:      none", "Variance:    unavailable");
    }

    @Test
    void deletionRemovesTask() {
        var task = tasks.createTask(projectId, "Temporary", "", Priority.MEDIUM, null, null);
        handler.handle(List.of("delete", task.getId().toString(), "--yes"));
        assertThat(tasks.listTasks()).isEmpty();
        assertThat(stdout.toString(StandardCharsets.UTF_8)).contains("Task deleted: " + task.getId());
    }

    @Test
    void moveTransfersTaskToAnotherProjectUsingUuidPrefixes() {
        var targetProjectId = projects.createProject("Target", "").getId();
        var task = tasks.createTask(projectId, "Move me", "", Priority.MEDIUM, null, null);

        handler.handle(List.of("MOVE", task.getId().toString().substring(0, 6),
                targetProjectId.toString().substring(0, 6)));

        assertThat(tasks.getTask(task.getId()).getProjectId()).isEqualTo(targetProjectId);
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("Task " + task.getId() + " moved to project " + targetProjectId);
    }

    @Test
    void moveWithWrongArgumentCountPrintsUsageAndChangesNothing() {
        var task = tasks.createTask(projectId, "Stay", "", Priority.MEDIUM, null, null);

        handler.handle(List.of("move", task.getId().toString()));
        handler.handle(List.of("move", task.getId().toString(), projectId.toString(), "extra"));

        assertThat(stderr.toString(StandardCharsets.UTF_8)).contains("Usage: task move <task-id> <project-id>");
        assertThat(tasks.getTask(task.getId()).getProjectId()).isEqualTo(projectId);
    }

    @Test
    void moveToUnknownProjectIsRejectedWithoutChangingTask() {
        var task = tasks.createTask(projectId, "Stay", "", Priority.MEDIUM, null, null);
        var unknownProjectId = UUID.randomUUID();

        assertThatThrownBy(() -> handler.handle(List.of("move", task.getId().toString(), unknownProjectId.toString())))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Project not found with id: " + unknownProjectId);
        assertThat(tasks.getTask(task.getId()).getProjectId()).isEqualTo(projectId);
        assertThat(stdout.toString(StandardCharsets.UTF_8)).doesNotContain("moved to project");
    }
}
