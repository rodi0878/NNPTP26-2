package cz.upce.fei.nnptp.taskpulse.report;

import cz.upce.fei.nnptp.taskpulse.domain.Priority;
import cz.upce.fei.nnptp.taskpulse.domain.Project;
import cz.upce.fei.nnptp.taskpulse.domain.Task;
import cz.upce.fei.nnptp.taskpulse.domain.TaskBuilder;
import cz.upce.fei.nnptp.taskpulse.domain.TaskState;
import cz.upce.fei.nnptp.taskpulse.domain.Worklog;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CsvReportExporterTest {

    private static final LocalDate AS_OF_DATE = LocalDate.of(2026, 11, 4);
    private static final String HEADER =
            "id,title,state,priority,dueDate,estimatedMinutes,recordedMinutes,varianceMinutes\n";

    private final ReportExporter exporter = new CsvReportExporter();

    @Test
    void emptyProjectProducesHeaderOnly() {
        Project project = new Project("Empty");

        String report = exporter.export(project, List.of(), AS_OF_DATE);

        assertThat(report).isEqualTo(HEADER);
    }

    @Test
    void exportsOneRowPerTaskWithValuesInHeaderOrder() {
        Project project = new Project("Coursework");
        Task bare = new TaskBuilder(project.getId(), "Bare task").build();
        Task tracked = new TaskBuilder(project.getId(), "Tracked task")
                .state(TaskState.IN_PROGRESS).priority(Priority.CRITICAL)
                .dueDate(LocalDate.of(2026, 11, 3)).estimatedMinutes(120)
                .worklogs(List.of(new Worklog(LocalDate.of(2026, 11, 3).atTime(9, 0), 30, "dev")))
                .build();

        String report = exporter.export(project, List.of(bare, tracked), AS_OF_DATE);

        assertThat(report).isEqualTo(HEADER
                + bare.getId() + ",Bare task,TODO,MEDIUM,,,0,\n"
                + tracked.getId() + ",Tracked task,IN_PROGRESS,CRITICAL,2026-11-03,120,30,-90\n");
    }

    @Test
    void escapesFieldsContainingCommasQuotesAndNewlinesWithoutChangingTheDomainObjects() {
        String original = "Fix \"Save, as\" dialog\nurgent";
        String escaped = "\"Fix \"\"Save, as\"\" dialog\nurgent\"";
        Project project = new Project("Escaping");
        Task task = new Task(project.getId(), original);

        String report = exporter.export(project, List.of(task), AS_OF_DATE);

        assertThat(report).isEqualTo(HEADER + task.getId() + "," + escaped + ",TODO,MEDIUM,,,0,\n");
        assertThat(task.getTitle()).isEqualTo(original);
    }

    @Test
    void rejectsNullArguments() {
        Project project = new Project("Nulls");

        assertThatThrownBy(() -> exporter.export(null, List.of(), AS_OF_DATE))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> exporter.export(project, null, AS_OF_DATE))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> exporter.export(project, List.of(), null))
                .isInstanceOf(NullPointerException.class);
    }
}
