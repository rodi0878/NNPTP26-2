package cz.upce.fei.nnptp.taskpulse.report;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import cz.upce.fei.nnptp.taskpulse.domain.Priority;
import cz.upce.fei.nnptp.taskpulse.domain.Project;
import cz.upce.fei.nnptp.taskpulse.domain.Task;
import cz.upce.fei.nnptp.taskpulse.domain.TaskBuilder;
import cz.upce.fei.nnptp.taskpulse.domain.TaskState;
import cz.upce.fei.nnptp.taskpulse.domain.Worklog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class JsonReportParsingTest {

    private static final LocalDate AS_OF_DATE = LocalDate.of(2026, 11, 4);
    private static final ObjectMapper STRICT_PARSER = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private final ReportExporter exporter = new JsonReportExporter();

    @Test
    void emptyProjectParsesWithZeroMetricsAndNoTasks() throws Exception {
        Project project = new Project("Empty", "");

        JsonNode report = parse(project, List.of());

        assertThat(text(report.path("project"), "id")).isEqualTo(project.getId().toString());
        JsonNode metrics = report.path("metrics");
        for (TaskState state : TaskState.values()) {
            assertThat(number(metrics.path("taskCountsByState"), state.name())).isZero();
        }
        assertThat(number(metrics, "overdueCount")).isZero();
        assertThat(number(metrics, "totalRecordedMinutes")).isZero();
        assertThat(number(metrics, "totalEstimatedMinutes")).isZero();
        assertThat(number(metrics, "totalVarianceMinutes")).isZero();
        assertThat(report.path("tasks").isArray()).isTrue();
        assertThat(report.path("tasks")).isEmpty();
    }

    @Test
    void parsedTaskDetailsMatchTheExportedTasks() throws Exception {
        Project project = new Project("Coursework", "Report");
        List<Task> tasks = sampleTasks(project);

        JsonNode parsedTasks = parse(project, tasks).path("tasks");

        assertThat(parsedTasks).hasSameSizeAs(tasks);
        for (int index = 0; index < tasks.size(); index++) {
            Task task = tasks.get(index);
            JsonNode parsed = parsedTasks.get(index);
            assertThat(text(parsed, "id")).isEqualTo(task.getId().toString());
            assertThat(text(parsed, "title")).isEqualTo(task.getTitle());
            assertThat(text(parsed, "state")).isEqualTo(task.getState().name());
            assertThat(text(parsed, "priority")).isEqualTo(task.getPriority().name());
            assertThat(number(parsed, "recordedMinutes")).isEqualTo(task.getTotalRecordedMinutes());
            if (task.getDueDate() == null) {
                assertThat(parsed.path("dueDate").isNull()).isTrue();
            } else {
                assertThat(LocalDate.parse(text(parsed, "dueDate"))).isEqualTo(task.getDueDate());
            }
            if (task.getEstimatedMinutes() == null) {
                assertThat(parsed.path("estimatedMinutes").isNull()).isTrue();
                assertThat(parsed.path("varianceMinutes").isNull()).isTrue();
            } else {
                assertThat(number(parsed, "estimatedMinutes")).isEqualTo(task.getEstimatedMinutes().longValue());
                assertThat(number(parsed, "varianceMinutes")).isEqualTo(task.getVarianceMinutes());
            }
        }
    }

    @Test
    void unestimatedTaskIsDistinguishableFromZeroEstimate() throws Exception {
        Project project = new Project("Estimates", "");
        Task unestimated = new TaskBuilder(project.getId(), "Unestimated").build();
        Task zeroEstimate = new TaskBuilder(project.getId(), "Zero").estimatedMinutes(0).build();

        JsonNode parsedTasks = parse(project, List.of(unestimated, zeroEstimate)).path("tasks");

        assertThat(parsedTasks.get(0).path("estimatedMinutes").isNull()).isTrue();
        assertThat(number(parsedTasks.get(1), "estimatedMinutes")).isZero();
    }

    @Test
    void parsedMetricsMatchTheExportedTasks() throws Exception {
        Project project = new Project("Coursework", "Report");

        JsonNode metrics = parse(project, sampleTasks(project)).path("metrics");

        JsonNode counts = metrics.path("taskCountsByState");
        assertThat(number(counts, "TODO")).isEqualTo(2);
        assertThat(number(counts, "IN_PROGRESS")).isEqualTo(2);
        assertThat(number(counts, "BLOCKED")).isEqualTo(1);
        assertThat(number(counts, "DONE")).isEqualTo(1);
        assertThat(number(metrics, "overdueCount")).isEqualTo(1);
        assertThat(number(metrics, "totalRecordedMinutes")).isEqualTo(90 + 30 + 20 + 40);
        assertThat(number(metrics, "totalEstimatedMinutes")).isEqualTo(60 + 120);
        assertThat(number(metrics, "totalVarianceMinutes")).isEqualTo(30 - 90 + 20);
    }

    @ParameterizedTest
    @MethodSource("userTexts")
    void userTextSurvivesParsingUnchanged(String text) throws Exception {
        Project project = new Project(text, text);
        Task task = new Task(project.getId(), text);

        JsonNode report = parse(project, List.of(task));

        assertThat(text(report.path("project"), "name")).isEqualTo(project.getName());
        assertThat(text(report.path("project"), "description")).isEqualTo(project.getDescription());
        assertThat(text(report.path("tasks").get(0), "title")).isEqualTo(task.getTitle());
    }

    @Test
    void largeMinuteValuesAreParsedExactly() throws Exception {
        Project project = new Project("Large", "");
        Task task = new TaskBuilder(project.getId(), "Huge")
                .state(TaskState.IN_PROGRESS).estimatedMinutes(Integer.MAX_VALUE)
                .worklogs(List.of(worklog(Long.MAX_VALUE)))
                .build();

        JsonNode report = parse(project, List.of(task));

        JsonNode parsedTask = report.path("tasks").get(0);
        assertThat(number(parsedTask, "recordedMinutes")).isEqualTo(Long.MAX_VALUE);
        assertThat(number(parsedTask, "varianceMinutes")).isEqualTo(Long.MAX_VALUE - Integer.MAX_VALUE);
        assertThat(number(report.path("metrics"), "totalRecordedMinutes")).isEqualTo(Long.MAX_VALUE);
    }

    private JsonNode parse(Project project, List<Task> tasks) throws Exception {
        return STRICT_PARSER.readTree(exporter.export(project, tasks, AS_OF_DATE));
    }

    private static List<Task> sampleTasks(Project project) {
        return List.of(
                new TaskBuilder(project.getId(), "Plain").build(),
                new TaskBuilder(project.getId(), "Due today").priority(Priority.LOW).dueDate(AS_OF_DATE).build(),
                new TaskBuilder(project.getId(), "Overdue").state(TaskState.IN_PROGRESS)
                        .priority(Priority.CRITICAL).dueDate(AS_OF_DATE.minusDays(1)).estimatedMinutes(60)
                        .worklogs(List.of(worklog(90))).build(),
                new TaskBuilder(project.getId(), "Under estimate").state(TaskState.BLOCKED)
                        .priority(Priority.HIGH).estimatedMinutes(120).worklogs(List.of(worklog(30))).build(),
                new TaskBuilder(project.getId(), "Done late").state(TaskState.DONE)
                        .dueDate(AS_OF_DATE.minusDays(10)).estimatedMinutes(0)
                        .worklogs(List.of(worklog(15), worklog(5))).build(),
                new TaskBuilder(project.getId(), "Not estimated").state(TaskState.IN_PROGRESS)
                        .dueDate(AS_OF_DATE.plusDays(3)).worklogs(List.of(worklog(40))).build());
    }

    static Stream<String> userTexts() {
        String allControlCharacters = IntStream.range(0, 0x20)
                .mapToObj(code -> String.valueOf((char) code))
                .collect(Collectors.joining());
        return Stream.of(
                "Quote \" and 'apostrophe'",
                "Back\\slash and C:\\Program Files\\new",
                "Line\nbreak, CR\r\nLF and\ttab",
                "Controls " + allControlCharacters + " end",
                "Delete \u007f character",
                "Příliš žluťoučký kůň úpěl ďábelské ódy",
                "Emoji 🐎 and CJK 漢字",
                "Line separator \u2028 and paragraph separator \u2029",
                "</script><b>HTML</b> & entities &amp;",
                "{\"looks\": [\"like\", \"json\"]}, null, true",
                "Unpaired surrogate \ud800 inside");
    }

    private static long number(JsonNode parent, String field) {
        JsonNode value = parent.path(field);
        assertThat(value.canConvertToExactIntegral()).as("%s is an integer number: %s", field, value).isTrue();
        assertThat(value.canConvertToLong()).as("%s fits into long: %s", field, value).isTrue();
        return value.longValue();
    }

    private static String text(JsonNode parent, String field) {
        JsonNode value = parent.path(field);
        assertThat(value.isTextual()).as("%s is a string: %s", field, value).isTrue();
        return value.textValue();
    }

    private static Worklog worklog(long minutes) {
        return new Worklog(LocalDateTime.of(2026, 11, 3, 9, 0), minutes, "dev");
    }
}
