package cz.upce.fei.nnptp.taskpulse.cli;

import cz.upce.fei.nnptp.taskpulse.domain.Task;
import cz.upce.fei.nnptp.taskpulse.domain.exception.ValidationException;
import cz.upce.fei.nnptp.taskpulse.domain.Priority;
import cz.upce.fei.nnptp.taskpulse.domain.TaskState;
import cz.upce.fei.nnptp.taskpulse.service.ProjectService;
import cz.upce.fei.nnptp.taskpulse.service.TaskService;
import cz.upce.fei.nnptp.taskpulse.storage.InMemoryProjectRepository;
import cz.upce.fei.nnptp.taskpulse.storage.InMemoryTaskRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

class ProjectCliHandlerTest {
    private ByteArrayOutputStream stdout;
    private ByteArrayOutputStream stderr;
    private ProjectService service;
    private TaskService taskService;
    private ProjectCliHandler handler;
    private InMemoryTaskRepository tasks;
    private final List<String> input = new ArrayList<>();
    private int inputIndex;

    @BeforeEach
    void setUp() {
        stdout = new ByteArrayOutputStream();
        stderr = new ByteArrayOutputStream();
        var projects = new InMemoryProjectRepository();
        tasks = new InMemoryTaskRepository();
        service = new ProjectService(projects, tasks);
        taskService = new TaskService(tasks, projects);
        input.clear();
        inputIndex = 0;
        handler = new ProjectCliHandler(service, taskService,
                () -> inputIndex < input.size() ? input.get(inputIndex++) : null,
                new PrintStream(stdout, true, StandardCharsets.UTF_8),
                new PrintStream(stderr, true, StandardCharsets.UTF_8));
    }

    @Test
    void emptyCommandAndMissingArgumentsPrintUsage() {
        handler.handle(List.of());
        handler.handle(List.of("add"));
        handler.handle(List.of("show"));
        handler.handle(List.of("edit", UUID.randomUUID().toString()));
        handler.handle(List.of("delete"));
        assertThat(stderr.toString(StandardCharsets.UTF_8))
                .contains("Usage: project <add|list|show|edit|delete>",
                        "Usage: project add", "Usage: project show",
                        "Usage: project edit", "Usage: project delete");
        assertThat(service.listProjects()).isEmpty();
    }

    @Test
    void emptyListPrintsHelpfulMessage() {
        handler.handle(List.of("list"));
        assertThat(stdout.toString(StandardCharsets.UTF_8)).contains("No projects found.");
    }

    @Test
    void addWithoutDescriptionThenShowDisplaysEmptyDescription() {
        handler.handle(List.of("ADD", "School"));
        var project = service.listProjects().get(0);
        assertThat(project.getDescription()).isEmpty();
        stdout.reset();
        handler.handle(List.of("show", project.getId().toString()));
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("ID:", project.getId().toString(), "Name:        School", "Description:");
        assertThat(stderr.toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    void showResolvesProjectBySixCharacterUuidPrefix() {
        var project = service.createProject("School", "");
        handler.handle(List.of("show", project.getId().toString().substring(0, 6)));
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains(project.getId().toString(), "Name:        School");
    }

    @Test
    void listIncludesDescriptionOnlyWhenPresent() {
        service.createProject("Alpha", "");
        service.createProject("Beta", "Coursework");
        handler.handle(List.of("list"));
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains(" | Alpha", " | Beta | Coursework")
                .doesNotContain(" | Alpha | ");
    }

    @Test
    void listWithSearchPrintsOnlyMatchingProjects() {
        service.createProject("Alpha", "");
        service.createProject("Beta", "Semester work");
        handler.handle(List.of("list", "--search", "SEMESTER"));
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains(" | Beta | Semester work")
                .doesNotContain("Alpha");
    }

    @Test
    void listWithSearchWithoutMatchPrintsHelpfulMessage() {
        service.createProject("Alpha", "");
        handler.handle(List.of("list", "--search", "missing"));
        assertThat(stdout.toString(StandardCharsets.UTF_8)).contains("No projects found.");
    }

    @Test
    void listRejectsInvalidArguments() {
        service.createProject("Alpha", "");
        handler.handle(List.of("list", "--search"));
        handler.handle(List.of("list", "--state", "TODO"));
        handler.handle(List.of("list", "--search", "two", "words"));
        assertThat(stderr.toString(StandardCharsets.UTF_8).lines())
                .hasSize(3)
                .containsOnly("Usage: project list [--search <text>]");
        assertThat(stdout.toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    void editCanReplaceNameAndKeepDescription() {
        var project = service.createProject("Old", "Old description");
        handler.handle(List.of("EDIT", project.getId().toString(), "New"));
        assertThat(service.getProject(project.getId()).getName()).isEqualTo("New");
        assertThat(service.getProject(project.getId()).getDescription()).isEqualTo("Old description");
        assertThat(stdout.toString(StandardCharsets.UTF_8)).contains("Project updated:");
    }

    @Test
    void addRejectsExtraArgumentsWithoutCreatingProject() {
        handler.handle(List.of("add", "My", "new", "project"));
        assertThat(service.listProjects()).isEmpty();
        assertThat(stderr.toString(StandardCharsets.UTF_8)).contains("Usage: project add <name> [description]");
        assertThat(stdout.toString(StandardCharsets.UTF_8)).doesNotContain("Project created:");
    }

    @Test
    void editRejectsExtraArgumentsWithoutChangingProject() {
        var project = service.createProject("Old", "Old description");
        handler.handle(List.of("edit", project.getId().toString(), "New", "name", "here"));
        assertThat(service.getProject(project.getId()).getName()).isEqualTo("Old");
        assertThat(service.getProject(project.getId()).getDescription()).isEqualTo("Old description");
        assertThat(stderr.toString(StandardCharsets.UTF_8)).contains("Usage: project edit <project-id> <name> [description]");
    }

    @Test
    void deleteRemovesExistingProject() {
        var project = service.createProject("Temporary", "");
        input.add("y");
        handler.handle(List.of("delete", project.getId().toString()));
        assertThat(service.listProjects()).isEmpty();
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("Delete project " + project.getId() + " - Temporary? [y/N]",
                        "Project deleted: " + project.getId());
    }

    @Test
    void deleteCanBeConfirmedWithoutPromptForNonInteractiveUse() {
        var project = service.createProject("Temporary", "");
        handler.handle(List.of("delete", project.getId().toString(), "--yes"));
        assertThat(service.listProjects()).isEmpty();
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("Project deleted: " + project.getId())
                .doesNotContain("[y/N]");
    }

    @Test
    void deleteIsCancelledWhenNotConfirmedOrInputIsUnavailable() {
        var project = service.createProject("Keep me", "");
        handler.handle(List.of("delete", project.getId().toString()));
        assertThat(service.listProjects()).containsExactly(project);
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("[y/N]", "Deletion cancelled.")
                .doesNotContain("Project deleted:");
    }

    @Test
    void deleteWithTasksWithoutForceFailsBeforeAskingForConfirmation() {
        var project = service.createProject("Has tasks", "");
        var task = tasks.save(new Task(project.getId(), "Keep task", ""));

        assertThatThrownBy(() -> handler.handle(List.of("delete", project.getId().toString())))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("because it contains 1 task(s)");

        assertThat(service.listProjects()).containsExactly(project);
        assertThat(tasks.existsById(task.getId())).isTrue();
        assertThat(inputIndex).isZero();
        assertThat(stdout.toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    void deleteRejectsUnsupportedOptionsWithoutDeletingProject() {
        var project = service.createProject("Keep me", "");
        handler.handle(List.of("delete", project.getId().toString(), "--unsupported"));
        assertThat(service.listProjects()).containsExactly(project);
        assertThat(stderr.toString(StandardCharsets.UTF_8))
                .contains("Usage: project delete <project-id> [--yes] [--force]");
    }

    @Test
    void deleteRejectsDuplicateOptionsWithoutDeletingProject() {
        var project = service.createProject("Keep me", "");
        handler.handle(List.of("delete", project.getId().toString(), "--yes", "--yes"));
        handler.handle(List.of("delete", project.getId().toString(), "--force", "--force"));

        assertThat(service.listProjects()).containsExactly(project);
        assertThat(stderr.toString(StandardCharsets.UTF_8).lines())
                .containsExactly("Usage: project delete <project-id> [--yes] [--force]",
                        "Usage: project delete <project-id> [--yes] [--force]");
        assertThat(stdout.toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    void forceDeleteWithYesSkipsTheOrdinaryPrompt() {
        var project = service.createProject("Has tasks", "");
        var firstTask = tasks.save(new Task(project.getId(), "First task", ""));
        var secondTask = tasks.save(new Task(project.getId(), "Second task", ""));

        handler.handle(List.of("delete", project.getId().toString(), "--yes", "--force"));

        assertThat(service.listProjects()).isEmpty();
        assertThat(tasks.existsById(firstTask.getId())).isFalse();
        assertThat(tasks.existsById(secondTask.getId())).isFalse();
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .containsSubsequence("Project deleted: " + project.getId(),
                        "Also deleted 2 task(s) that belonged to the project.")
                .doesNotContain("[y/N]", "Warning!");
    }

    @Test
    void forceDeleteWithTasksUsesTheOrdinaryConfirmation() {
        var project = service.createProject("Keep me", "");
        var task = tasks.save(new Task(project.getId(), "Keep task", ""));
        input.add("y");

        handler.handle(List.of("delete", project.getId().toString(), "--force"));

        assertThat(service.listProjects()).isEmpty();
        assertThat(tasks.existsById(task.getId())).isFalse();
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .containsSubsequence("Warning! This project contains 1 task(s).",
                        "Delete project " + project.getId() + " - Keep me? [y/N]: ",
                        "Project deleted: " + project.getId());
    }

    @Test
    void forceDeleteWithoutTasksDoesNotPrintTaskCascadeMessage() {
        var project = service.createProject("Empty project", "");

        handler.handle(List.of("delete", project.getId().toString(), "--yes", "--force"));

        assertThat(service.listProjects()).isEmpty();
        assertThat(stdout.toString(StandardCharsets.UTF_8))
                .contains("Project deleted: " + project.getId())
                .doesNotContain("Warning!", "belonging to the deleted project");
    }

    @Test
    void unknownActionDoesNotModifyProjects() {
        handler.handle(List.of("rename", "Some project"));
        assertThat(stderr.toString(StandardCharsets.UTF_8))
                .contains("Unknown project action: 'rename'");
        assertThat(service.listProjects()).isEmpty();
    }

    @Test
    void showDisplaysTaskSummary() {
        var project = service.createProject("School", "");
        var task = taskService.createTask(project.getId(), "Essay", "", Priority.HIGH, 60, null);
        taskService.createTask(project.getId(), "Slides", "", Priority.LOW, null, null);
        taskService.transitionTask(task.getId(), TaskState.IN_PROGRESS);
        taskService.logWork(task.getId(), 40, "Student", "");

        handler.handle(List.of("show", project.getId().toString()));

        assertThat(stdout.toString(StandardCharsets.UTF_8)).contains(
                "Tasks:       2 (TODO 1, IN_PROGRESS 1, BLOCKED 0, DONE 0)",
                "Overdue:     0",
                "Recorded:    40 min");
    }

    @Test
    void showOfProjectWithoutTasksDisplaysZeroSummary() {
        var project = service.createProject("Empty", "");

        handler.handle(List.of("show", project.getId().toString()));

        assertThat(stdout.toString(StandardCharsets.UTF_8)).contains(
                "Tasks:       0 (TODO 0, IN_PROGRESS 0, BLOCKED 0, DONE 0)",
                "Overdue:     0",
                "Recorded:    0 min");
    }
}
