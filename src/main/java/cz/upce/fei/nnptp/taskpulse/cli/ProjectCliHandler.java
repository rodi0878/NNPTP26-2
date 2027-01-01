package cz.upce.fei.nnptp.taskpulse.cli;

import cz.upce.fei.nnptp.taskpulse.domain.Project;
import cz.upce.fei.nnptp.taskpulse.domain.TaskState;
import cz.upce.fei.nnptp.taskpulse.domain.exception.ValidationException;
import cz.upce.fei.nnptp.taskpulse.service.ProjectService;
import cz.upce.fei.nnptp.taskpulse.service.ProjectSummary;
import cz.upce.fei.nnptp.taskpulse.service.TaskService;
import java.io.PrintStream;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;

final class ProjectCliHandler implements CliCommandHandler {
    private final ProjectService projectService;
    private final TaskService taskService;
    private final Supplier<String> input;
    private final PrintStream out;
    private final PrintStream err;

    ProjectCliHandler(ProjectService projectService, TaskService taskService, Supplier<String> input,
                      PrintStream out, PrintStream err) {
        this.projectService = projectService;
        this.taskService = taskService;
        this.input = input;
        this.out = out;
        this.err = err;
    }

    @Override
    public void handle(List<String> args) {
        if (args.isEmpty()) {
            err.println("Usage: project <add|list|show|edit|delete> [arguments]");
            return;
        }

        String action = args.get(0).toLowerCase(Locale.ROOT);
        switch (action) {
            case "add" -> {
                if (args.size() < 2 || args.size() > 3) {
                    err.println("Usage: project add <name> [description]");
                    return;
                }
                String name = args.get(1);
                String desc = args.size() > 2 ? args.get(2) : "";
                Project project = projectService.createProject(name, desc);
                out.println("Project created: " + project.getId() + " - " + project.getName());
            }
            case "list" -> {
                boolean search = args.size() == 3 && "--search".equalsIgnoreCase(args.get(1));
                if (args.size() > 1 && !search) {
                    err.println("Usage: project list [--search <text>]");
                    return;
                }
                List<Project> projects = search
                        ? projectService.searchProjects(args.get(2))
                        : projectService.listProjects();
                if (projects.isEmpty()) {
                    out.println("No projects found.");
                } else {
                    for (Project p : projects) {
                        out.println(p.getId() + " | " + p.getName() + (p.getDescription().isEmpty() ? "" : " | " + p.getDescription()));
                    }
                }
            }
            case "show" -> {
                if (args.size() < 2) {
                    err.println("Usage: project show <project-id>");
                    return;
                }
                UUID id = CliUuidResolver.resolveProjectId(args.get(1), projectService);
                Project p = projectService.getProject(id);
                out.println("ID:          " + p.getId());
                out.println("Name:        " + p.getName());
                out.println("Description: " + p.getDescription());
                printSummary(taskService.summarizeProject(id));
            }
            case "edit" -> {
                if (args.size() < 3 || args.size() > 4) {
                    err.println("Usage: project edit <project-id> <name> [description]");
                    return;
                }
                UUID id = CliUuidResolver.resolveProjectId(args.get(1), projectService);
                String name = args.get(2);
                String desc = args.size() > 3 ? args.get(3) : projectService.getProject(id).getDescription();
                Project p = projectService.updateProject(id, name, desc);
                out.println("Project updated: " + p.getId() + " - " + p.getName());
            }
            case "delete" -> {
                if (args.size() < 2) {
                    printDeleteUsage();
                    return;
                }
                UUID id = CliUuidResolver.resolveProjectId(args.get(1), projectService);
                boolean skipPrompt = false;
                boolean force = false;
                for (String option : args.subList(2, args.size())) {
                    if ("--yes".equalsIgnoreCase(option) && !skipPrompt) {
                        skipPrompt = true;
                    } else if ("--force".equalsIgnoreCase(option) && !force) {
                        force = true;
                    } else {
                        printDeleteUsage();
                        return;
                    }
                }

                Project project = projectService.getProject(id);
                long taskCount = projectService.countTasksForProject(id);
                if (!force && taskCount > 0) {
                    throw new ValidationException("Cannot delete project with id " + id
                            + " because it contains " + taskCount + " task(s)");
                }
                if (force && taskCount > 0 && !skipPrompt) {
                    out.println("Warning! This project contains " + taskCount + " task(s).");
                }
                if (!skipPrompt && !confirmDeletion(project)) {
                    out.println("Deletion cancelled.");
                    return;
                }
                projectService.deleteProject(id, force);
                out.println("Project deleted: " + id);
                if (force && taskCount > 0) {
                    out.println("Also deleted " + taskCount + " task(s) that belonged to the project.");
                }
            }
            
            default -> err.println("Unknown project action: '" + action + "'");
        }
    }

    private void printSummary(ProjectSummary summary) {
        StringBuilder states = new StringBuilder();
        for (TaskState state : TaskState.values()) {
            if (!states.isEmpty()) {
                states.append(", ");
            }
            states.append(state).append(' ').append(summary.taskCountByState().get(state));
        }
        out.println("Tasks:       " + summary.totalTaskCount() + " (" + states + ")");
        out.println("Overdue:     " + summary.overdueTaskCount());
        out.println("Recorded:    " + summary.totalRecordedMinutes() + " min");
    }

    private boolean confirmDeletion(Project project) {
        out.print("Delete project " + project.getId() + " - " + project.getName() + "? [y/N]: ");
        out.flush();
        String answer = input.get();
        return answer != null && answer.strip().equalsIgnoreCase("y");
    }

    private void printDeleteUsage() {
        err.println("Usage: project delete <project-id> [--yes] [--force]");
    }
}
