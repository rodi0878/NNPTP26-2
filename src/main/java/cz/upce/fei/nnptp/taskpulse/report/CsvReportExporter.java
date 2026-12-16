package cz.upce.fei.nnptp.taskpulse.report;

import cz.upce.fei.nnptp.taskpulse.domain.Project;
import cz.upce.fei.nnptp.taskpulse.domain.Task;
import cz.upce.fei.nnptp.taskpulse.storage.csv.CsvUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

public final class CsvReportExporter implements ReportExporter {

    private static final String HEADER =
            "id,title,state,priority,dueDate,estimatedMinutes,recordedMinutes,varianceMinutes";

    @Override
    public String export(Project project, List<Task> tasks, LocalDate asOfDate) {
        Objects.requireNonNull(project, "Project must not be null");
        Objects.requireNonNull(tasks, "Tasks must not be null");
        Objects.requireNonNull(asOfDate, "asOfDate must not be null");

        StringBuilder report = new StringBuilder(HEADER).append('\n');
        for (Task task : tasks) {
            Objects.requireNonNull(task, "Task must not be null");
            report.append(renderTask(task)).append('\n');
        }
        return report.toString();
    }

    private static String renderTask(Task task) {
        return CsvUtils.formatRow(List.of(
                task.getId().toString(),
                task.getTitle(),
                task.getState().name(),
                task.getPriority().name(),
                emptyIfNull(task.getDueDate()),
                emptyIfNull(task.getEstimatedMinutes()),
                Long.toString(task.getTotalRecordedMinutes()),
                emptyIfNull(task.getVarianceMinutes())));
    }

    private static String emptyIfNull(Object value) {
        return value == null ? "" : value.toString();
    }
}
