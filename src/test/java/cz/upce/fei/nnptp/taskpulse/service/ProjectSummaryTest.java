package cz.upce.fei.nnptp.taskpulse.service;

import cz.upce.fei.nnptp.taskpulse.domain.Priority;
import cz.upce.fei.nnptp.taskpulse.domain.Task;
import cz.upce.fei.nnptp.taskpulse.domain.TaskState;
import cz.upce.fei.nnptp.taskpulse.domain.Worklog;
import cz.upce.fei.nnptp.taskpulse.domain.exception.ValidationException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

class ProjectSummaryTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 10);
    private static final UUID PROJECT_ID = UUID.randomUUID();

    @Test
    void emptyProjectHasZeroCountsForEveryState() {
        ProjectSummary summary = ProjectSummary.of(List.of(), TODAY);

        assertThat(summary.totalTaskCount()).isZero();
        assertThat(summary.taskCountByState()).containsOnlyKeys(TaskState.values());
        assertThat(summary.taskCountByState().values()).containsOnly(0L);
        assertThat(summary.overdueTaskCount()).isZero();
        assertThat(summary.totalRecordedMinutes()).isZero();
    }

    @Test
    void countsTasksByStateOverdueTasksAndRecordedMinutes() {
        LocalDate yesterday = TODAY.minusDays(1);
        List<Task> tasks = List.of(
                task(TaskState.TODO, yesterday),
                task(TaskState.TODO, TODAY),
                task(TaskState.IN_PROGRESS, null, 30),
                task(TaskState.BLOCKED, yesterday, 15),
                task(TaskState.DONE, yesterday, 45));

        ProjectSummary summary = ProjectSummary.of(tasks, TODAY);

        assertThat(summary.totalTaskCount()).isEqualTo(5);
        assertThat(summary.taskCountByState()).containsExactly(
                entry(TaskState.TODO, 2L),
                entry(TaskState.IN_PROGRESS, 1L),
                entry(TaskState.BLOCKED, 1L),
                entry(TaskState.DONE, 1L));
        assertThat(summary.overdueTaskCount()).isEqualTo(2);
        assertThat(summary.totalRecordedMinutes()).isEqualTo(90);
    }

    @Test
    void taskCountsCannotBeModified() {
        ProjectSummary summary = ProjectSummary.of(List.of(task(TaskState.TODO, null)), TODAY);

        assertThatThrownBy(() -> summary.taskCountByState().put(TaskState.DONE, 1L))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsMissingArguments() {
        assertThatThrownBy(() -> ProjectSummary.of(null, TODAY)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ProjectSummary.of(List.of(), null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ProjectSummary(null, 0, 0)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void rejectsRecordedMinutesOverflowAcrossTasks() {
        List<Task> tasks = List.of(
                task(TaskState.IN_PROGRESS, null, Long.MAX_VALUE),
                task(TaskState.IN_PROGRESS, null, 1)
        );

        assertThatThrownBy(() -> ProjectSummary.of(tasks, TODAY))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("total recorded minutes");
    }

    @Test
    void acceptsMaximumRecordedMinutesAcrossTasks() {
        List<Task> tasks = List.of(
                task(TaskState.IN_PROGRESS, null, Long.MAX_VALUE - 1),
                task(TaskState.IN_PROGRESS, null, 1)
        );

        ProjectSummary summary = ProjectSummary.of(tasks, TODAY);

        assertThat(summary.totalRecordedMinutes())
                .isEqualTo(Long.MAX_VALUE);
    }

    private static Task task(TaskState state, LocalDate dueDate, long... worklogMinutes) {
        List<Worklog> worklogs = Arrays.stream(worklogMinutes)
                .mapToObj(minutes -> new Worklog(LocalDateTime.of(2026, 11, 1, 9, 0), minutes, "Dev"))
                .toList();
        return new Task(UUID.randomUUID(), PROJECT_ID, "Task", "", Priority.MEDIUM, state, null, dueDate,
                null, worklogs);
    }
}
