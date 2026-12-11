package cz.upce.fei.nnptp.taskpulse.service;

import cz.upce.fei.nnptp.taskpulse.domain.Task;
import cz.upce.fei.nnptp.taskpulse.domain.TaskState;
import cz.upce.fei.nnptp.taskpulse.domain.exception.ValidationException;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

public record ProjectSummary(Map<TaskState, Long> taskCountByState, long overdueTaskCount,
                             long totalRecordedMinutes) {

    public ProjectSummary {
        Objects.requireNonNull(taskCountByState, "Task counts must not be null");
        taskCountByState = Collections.unmodifiableMap(new EnumMap<>(taskCountByState));
    }

    public static ProjectSummary of(Collection<Task> tasks, LocalDate today) {
        Objects.requireNonNull(tasks, "Tasks must not be null");
        Objects.requireNonNull(today, "Date must not be null");
        Map<TaskState, Long> counts = new EnumMap<>(TaskState.class);
        for (TaskState state : TaskState.values()) {
            counts.put(state, 0L);
        }
        long overdue = 0;
        long recordedMinutes = 0;
        for (Task task : tasks) {
            counts.merge(task.getState(), 1L, Long::sum);
            if (task.isOverdue(today)) {
                overdue++;
            }
            try {
                recordedMinutes = Math.addExact(
                        recordedMinutes, task.getTotalRecordedMinutes());
            } catch (ArithmeticException e) {
                throw new ValidationException(
                        "Project total recorded minutes exceed the supported maximum of "
                                + Long.MAX_VALUE + " minutes");
            }
        }
        return new ProjectSummary(counts, overdue, recordedMinutes);
    }

    public long totalTaskCount() {
        return taskCountByState.values().stream().mapToLong(Long::longValue).sum();
    }
}
