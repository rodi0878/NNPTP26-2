package cz.upce.fei.nnptp.taskpulse.cli;

import cz.upce.fei.nnptp.taskpulse.domain.Priority;
import cz.upce.fei.nnptp.taskpulse.domain.TaskState;
import cz.upce.fei.nnptp.taskpulse.domain.exception.ValidationException;
import cz.upce.fei.nnptp.taskpulse.service.ProjectService;
import cz.upce.fei.nnptp.taskpulse.service.TaskService;
import cz.upce.fei.nnptp.taskpulse.storage.InMemoryProjectRepository;
import cz.upce.fei.nnptp.taskpulse.storage.InMemoryTaskRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

class WorklogCliHandlerTest {
    private ByteArrayOutputStream stdout;
    private ByteArrayOutputStream stderr;
    private TaskService tasks;
    private WorklogCliHandler handler;
    private UUID taskId;

    @BeforeEach
    void setUp() {
        stdout = new ByteArrayOutputStream();
        stderr = new ByteArrayOutputStream();
        var projectRepo = new InMemoryProjectRepository();
        var taskRepo = new InMemoryTaskRepository();
        var projects = new ProjectService(projectRepo, taskRepo);
        tasks = new TaskService(taskRepo, projectRepo);
        taskId = tasks.createTask(projects.createProject("Course", "").getId(),
                "Implementation", "", Priority.MEDIUM, null, null).getId();
        tasks.transitionTask(taskId, TaskState.IN_PROGRESS);
        handler = new WorklogCliHandler(tasks,
                new PrintStream(stdout, true, StandardCharsets.UTF_8),
                new PrintStream(stderr, true, StandardCharsets.UTF_8));
    }

    @Test
    void missingArgumentsAndUnknownActionShowErrors() {
        handler.handle(List.of());
        handler.handle(List.of("log", taskId.toString()));
        handler.handle(List.of("list"));
        handler.handle(List.of("invalid"));
        assertThat(stderr.toString(StandardCharsets.UTF_8))
                .contains("Usage: worklog <log|list>", "Usage: worklog log",
                        "Usage: worklog list", "Unknown worklog action: 'invalid'");
    }

    @Test
    void listWithoutWorklogsPrintsMessage() {
        handler.handle(List.of("list", taskId.toString()));
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("No worklogs for task " + taskId);
    }

    @Test
    void missingAuthorDoesNotCreateWorklog() {
        handler.handle(List.of("log", taskId.toString(), "30"));
        assertThat(stderr.toString(StandardCharsets.UTF_8))
                .contains("Missing required --author argument");
        assertThat(tasks.getTask(taskId).getWorklogs()).isEmpty();
    }


    @Test
    void logWithoutDescriptionStoresEmptyDescription() {
        handler.handle(List.of("LOG", taskId.toString(), "25", "--author", "Dev"));
        var worklogs = tasks.getTask(taskId).getWorklogs();
        assertThat(worklogs).hasSize(1);
        assertThat(worklogs.get(0).durationMinutes()).isEqualTo(25);
        assertThat(worklogs.get(0).description()).isEmpty();
        stdout.reset();
        handler.handle(List.of("list", taskId.toString()));
        assertThat(stdout.toString(StandardCharsets.UTF_8)).contains("25 min | Dev");
    }

    @Test
    void logRejectsDurationThatWouldOverflowTotal() {
        handler.handle(List.of("log", taskId.toString(), String.valueOf(Long.MAX_VALUE), "--author", "Alice"));

        assertThatThrownBy(() -> handler.handle(List.of("log", taskId.toString(), "1", "--author", "Bob")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("would exceed the maximum total recorded time");
        assertThat(tasks.getTask(taskId).getWorklogs()).hasSize(1);
        assertThat(tasks.getTask(taskId).getTotalRecordedMinutes()).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    void logAndListAcceptSixCharacterTaskUuidPrefix() {
        String prefix = taskId.toString().substring(0, 6);
        handler.handle(List.of("log", prefix, "15", "--author", "Dev"));
        assertThat(tasks.getTask(taskId).getWorklogs()).hasSize(1);

        stdout.reset();
        handler.handle(List.of("list", prefix));
        assertThat(stdout.toString(StandardCharsets.UTF_8)).contains("15 min | Dev");
    }

    @Test
    void descriptionStartingWithDoubleDashIsStoredAndListed() {
        handler.handle(List.of("log", taskId.toString(), "40", "--author", "Dev",
                "--desc=--verbose"));
        assertThat(tasks.getTask(taskId).getWorklogs().get(0).description()).isEqualTo("--verbose");
        stdout.reset();
        handler.handle(List.of("list", taskId.toString()));
        assertThat(stdout.toString(StandardCharsets.UTF_8)).contains("40 min | Dev | --verbose");
    }

    @Test
    void listDisplaysSeveralRecords() {
        tasks.logWork(taskId, 10, "Alice", "Review");
        tasks.logWork(taskId, 20, "Bob", "");
        handler.handle(List.of("list", taskId.toString()));
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("10 min | Alice | Review", "20 min | Bob")
                .doesNotContain("20 min | Bob | ");
    }

    @Test
    void listPrintsTotalRecordedTimeAfterRecords() {
        tasks.logWork(taskId, 10, "Alice", "Review");
        tasks.logWork(taskId, 20, "Bob", "");
        tasks.logWork(taskId, 45, "Alice", "Fix");
        handler.handle(List.of("list", taskId.toString()));
        String[] lines = stdout.toString(StandardCharsets.UTF_8).strip().split("\\R");
        assertThat(lines).hasSize(4);
        assertThat(lines[3]).isEqualTo("Total: 75 min");
    }

    @Test
    void listPrintsTotalForSingleRecord() {
        tasks.logWork(taskId, 30, "Alice", "");
        handler.handle(List.of("list", taskId.toString()));
        assertThat(stdout.toString(StandardCharsets.UTF_8)).contains("Total: 30 min");
    }

    @Test
    void listWithoutWorklogsDoesNotPrintTotal() {
        handler.handle(List.of("list", taskId.toString()));
        assertThat(stdout.toString(StandardCharsets.UTF_8)).doesNotContain("Total:");
    }

    @Test
    void logWithAtOptionStoresProvidedTimestamp() {
        handler.handle(List.of("log", taskId.toString(), "30", "--author", "Dev",
                "--at", "2026-01-05T10:30"));
        var worklogs = tasks.getTask(taskId).getWorklogs();
        assertThat(worklogs).hasSize(1);
        assertThat(worklogs.get(0).timestamp()).isEqualTo(LocalDateTime.of(2026, 1, 5, 10, 30));
    }

    @Test
    void logWithDateOnlyAtOptionStoresStartOfDay() {
        handler.handle(List.of("log", taskId.toString(), "15", "--author", "Dev",
                "--at=2026-01-05"));
        var worklogs = tasks.getTask(taskId).getWorklogs();
        assertThat(worklogs).hasSize(1);
        assertThat(worklogs.get(0).timestamp()).isEqualTo(LocalDateTime.of(2026, 1, 5, 0, 0));
    }

    @Test
    void logWithInvalidAtValueDoesNotCreateWorklog() {
        assertThatThrownBy(() -> handler.handle(List.of("log", taskId.toString(), "30",
                "--author", "Dev", "--at", "05.01.2026")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid timestamp");
        assertThat(tasks.getTask(taskId).getWorklogs()).isEmpty();
    }

    @Test
    void logWithFutureAtValueDoesNotCreateWorklog() {
        assertThatThrownBy(() -> handler.handle(List.of("log", taskId.toString(), "30",
                "--author", "Dev", "--at", "2999-01-01T00:00")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("future");
        assertThat(tasks.getTask(taskId).getWorklogs()).isEmpty();
    }

    @Test
    void listFiltersByAuthorAndTotalsOnlyMatchingRecords() {
        tasks.logWork(taskId, 10, "Alice", "Review");
        tasks.logWork(taskId, 20, "Bob", "");
        tasks.logWork(taskId, 45, "Alice", "Fix");
        handler.handle(List.of("list", taskId.toString(), "--author", "Alice"));
        String[] lines = stdout.toString(StandardCharsets.UTF_8).strip().split("\\R");
        assertThat(lines).hasSize(3);
        assertThat(lines[0]).contains("10 min | Alice | Review");
        assertThat(lines[1]).contains("45 min | Alice | Fix");
        assertThat(lines[2]).isEqualTo("Total: 55 min");
    }

    @Test
    void listAuthorFilterIgnoresCaseAndSurroundingSpaces() {
        tasks.logWork(taskId, 10, "Alice", "");
        tasks.logWork(taskId, 20, "Bob", "");
        handler.handle(List.of("list", taskId.toString(), "--author=  aLiCe "));
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("10 min | Alice", "Total: 10 min")
                .doesNotContain("Bob");
    }

    @Test
    void listAuthorFilterWithoutMatchesPrintsMessage() {
        tasks.logWork(taskId, 10, "Alice", "");
        handler.handle(List.of("list", taskId.toString(), "--author", "Carol"));
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("No worklogs by Carol for task " + taskId)
                .doesNotContain("Total:");
    }

    @Test
    void listRejectsUnsupportedOptionsAndMissingAuthorValue() {
        tasks.logWork(taskId, 10, "Alice", "");
        assertThatThrownBy(() -> handler.handle(List.of("list", taskId.toString(), "--desc", "x")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown option for worklog list: --desc");
        assertThatThrownBy(() -> handler.handle(List.of("list", taskId.toString(), "--author")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Missing value for option --author");
        assertThatThrownBy(() -> handler.handle(List.of("list", taskId.toString(), "Alice")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unexpected argument: Alice");
        assertThatThrownBy(() -> handler.handle(List.of("list", taskId.toString(), "--author=")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Author for --author must not be blank");
        assertThatThrownBy(() -> handler.handle(List.of("list", taskId.toString(), "--author", "  ")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Author for --author must not be blank");
        assertThat(stdout.toString(StandardCharsets.UTF_8)).isEmpty();
    }
}
