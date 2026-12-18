package cz.upce.fei.nnptp.taskpulse.cli;

import cz.upce.fei.nnptp.taskpulse.domain.Priority;
import cz.upce.fei.nnptp.taskpulse.domain.Task;
import cz.upce.fei.nnptp.taskpulse.domain.TaskState;
import cz.upce.fei.nnptp.taskpulse.service.ProjectService;
import cz.upce.fei.nnptp.taskpulse.service.TaskQuery;
import cz.upce.fei.nnptp.taskpulse.service.TaskService;
import cz.upce.fei.nnptp.taskpulse.service.TaskSortOrder;
import java.io.PrintStream;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;

final class TaskCliHandler implements CliCommandHandler {
    private final ProjectService projectService;
    private final TaskService taskService;
    private final Supplier<String> input;
    private final PrintStream out;
    private final PrintStream err;

    TaskCliHandler(ProjectService projectService, TaskService taskService, Supplier<String> input,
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
            err.println("Usage: task <add|update|list|show|transition|label|move|delete> [arguments]");
            return;
        }

        String action = args.get(0).toLowerCase(Locale.ROOT);
        switch (action) {
            case "add" -> {
                if (args.size() < 3) {
                    err.println("Usage: task add <project-id> <title> [description] [--priority <priority>] [--estimate <minutes>] [--due <YYYY-MM-DD>]");
                    return;
                }
                UUID projectId = CliUuidResolver.resolveProjectId(args.get(1), projectService);
                String title = args.get(2);
                int i = 3;
                String desc = "";
                if (i < args.size() && !args.get(i).startsWith("--")) {
                    desc = args.get(i++);
                }
                Priority priority = Priority.MEDIUM;
                Integer estimate = null;
                LocalDate dueDate = null;
                for (; i < args.size(); ) {
                    String token = args.get(i);
                    String option = token.toLowerCase(Locale.ROOT);
                    if (option.startsWith("--desc=")) {
                        desc = token.substring("--desc=".length());
                        i++;
                    } else if (option.equals("--desc")) {
                        desc = optionValue(args, i, option);
                        i += 2;
                    } else {
                        switch (option) {
                            case "--priority" -> priority = parsePriority(optionValue(args, i, option));
                            case "--estimate" -> estimate = parseEstimate(optionValue(args, i, option));
                            case "--due" -> dueDate = parseDate(optionValue(args, i, option));
                            default -> throw new IllegalArgumentException("Unknown task add option: '" + token + "'");
                        }
                        i += 2;
                    }
                }
                Task task = taskService.createTask(projectId, title, desc, priority, estimate, dueDate);
                out.println("Task created: " + task.getId() + " - " + task.getTitle());
            }
            case "update" -> {
                if (args.size() < 4) {
                    err.println("Usage: task update <task-id> <--title|--description|--priority|--estimate|--due> <value> [...]");
                    return;
                }
                UUID id = CliUuidResolver.resolveTaskId(args.get(1), taskService);
                Task existing = taskService.getTask(id);
                String title = existing.getTitle();
                String description = existing.getDescription();
                Priority priority = existing.getPriority();
                Integer estimate = existing.getEstimatedMinutes();
                LocalDate dueDate = existing.getDueDate();
                var seenOptions = new HashSet<String>();
                for (int i = 2; i < args.size(); i += 2) {
                    String option = args.get(i).toLowerCase(Locale.ROOT);
                    if (!List.of("--title", "--description", "--priority", "--estimate", "--due").contains(option)) {
                        throw new IllegalArgumentException("Unknown task update option: '" + args.get(i) + "'");
                    }
                    if (i + 1 >= args.size() || args.get(i + 1).startsWith("--")) {
                        throw new IllegalArgumentException("Missing value for " + option);
                    }
                    if (!seenOptions.add(option)) {
                        throw new IllegalArgumentException("Duplicate option: " + option);
                    }
                    String value = args.get(i + 1);
                    switch (option) {
                        case "--title" -> title = value;
                        case "--description" -> description = value;
                        case "--priority" -> priority = parsePriority(value);
                        case "--estimate" -> estimate = parseEstimate(value);
                        case "--due" -> dueDate = value.equalsIgnoreCase("none") ? null : parseDate(value);
                        default -> throw new IllegalStateException("Unexpected option: " + option);
                    }
                }
                Task updated = taskService.updateTask(id, title, description, priority, estimate, dueDate);
                out.println("Task updated: " + updated.getId() + " - " + updated.getTitle());
            }
            case "list" -> {
                CliOptions options = CliOptions.parse(args, 1);
                TaskQuery.Builder qb = TaskQuery.builder();
                LocalDate fromDate = null;
                LocalDate toDate = null;
                if (options.has("--project")) {
                    qb.projectId(CliUuidResolver.resolveProjectId(options.get("--project"), projectService));
                }
                if (options.has("--state")) {
                    qb.state(parseState(options.get("--state")));
                }
                if (options.has("--priority")) {
                    qb.priority(parsePriority(options.get("--priority")));
                }
                if (options.has("--label")) {
                    qb.label(options.get("--label"));
                }
                if (options.has("--search")) {
                    qb.textSearch(options.get("--search"));
                }
                if (options.has("--overdue")) {
                    qb.overdue(true);
                }
                if (options.has("--exceeded")) {
                    String threshold = options.get("--exceeded");
                    qb.varianceThresholdMinutes(threshold.isEmpty() ? 0 : parseVarianceThreshold(threshold));
                }
                if (options.has("--sort")) {
                    qb.sortOrder(parseSortOrder(options.get("--sort")));
                }
                if (options.has("--from")) {
                    fromDate = parseDate(options.get("--from"));
                }
                if (options.has("--to")) {
                    toDate = parseDate(options.get("--to"));
                }
                qb.dueDateRange(fromDate, toDate);
                TaskQuery query = qb.build();
                List<Task> tasks = taskService.findTasks(query);
                if (tasks.isEmpty()) {
                    out.println("No tasks found.");
                } else {
                    for (Task t : tasks) {
                        String dueDate = t.getDueDate() == null ? "-" : t.getDueDate().toString();
                        String alert = query.varianceThresholdMinutes() == null ? ""
                                : " | " + t.getVarianceMinutes() + " min over estimate";
                        out.println(t.getId() + " | " + t.getState() + " | " + t.getPriority()
                                + " | " + dueDate + " | " + t.getTitle() + alert);
                    }
                }
            }
            case "show" -> {
                if (args.size() != 2) {
                    err.println("Usage: task show <task-id>");
                    return;
                }
                UUID id = CliUuidResolver.resolveTaskId(args.get(1), taskService);
                Task t = taskService.getTask(id);
                out.println("ID:          " + t.getId());
                out.println("Project:     " + t.getProjectId());
                out.println("Title:       " + t.getTitle());
                out.println("Description: " + t.getDescription());
                out.println("State:       " + t.getState());
                out.println("Priority:    " + t.getPriority());
                out.println("Estimate:    " + (t.getEstimatedMinutes() == null ? "not estimated" : t.getEstimatedMinutes() + " min"));
                out.println("Due date:    " + (t.getDueDate() == null ? "none" : t.getDueDate()));
                out.println("Labels:      " + (t.getLabels().isEmpty() ? "none" : String.join(", ", t.getLabels())));
                out.println("Worklogs:    " + t.getWorklogs().size() + " (" + t.getTotalRecordedMinutes() + " min recorded)");
                Long variance = t.getVarianceMinutes();
                out.println("Variance:    " + (variance == null ? "unavailable" : variance + " min"));
            }
            case "transition" -> {
                if (args.size() < 3) {
                    err.println("Usage: task transition <task-id> <state>");
                    return;
                }
                UUID id = CliUuidResolver.resolveTaskId(args.get(1), taskService);
                TaskState nextState = parseState(args.get(2));
                Task t = taskService.transitionTask(id, nextState);
                out.println("Task " + t.getId() + " transitioned to " + t.getState());
            }
            case "label" -> {
                if (args.size() < 4) {
                    err.println("Usage: task label <add|remove> <task-id> <label>");
                    return;
                }
                String sub = args.get(1).toLowerCase(Locale.ROOT);
                UUID id = CliUuidResolver.resolveTaskId(args.get(2), taskService);
                String label = args.get(3);
                if ("add".equals(sub)) {
                    taskService.addLabel(id, label);
                    out.println("Label '" + label + "' added to task " + id);
                } else if ("remove".equals(sub)) {
                    taskService.removeLabel(id, label);
                    out.println("Label '" + label + "' removed from task " + id);
                } else {
                    err.println("Unknown label action: " + sub);
                }
            }
            case "move" -> handleMove(args);
            case "delete" -> {
                if (args.size() < 2) {
                    err.println("Usage: task delete <task-id> [--yes]");
                    return;
                }
                UUID id = CliUuidResolver.resolveTaskId(args.get(1), taskService);
                Task task = taskService.getTask(id);
                CliOptions options = CliOptions.parse(args, 2);
                if (!options.has("--yes") && !confirmDeletion(task)) {
                    out.println("Deletion cancelled.");
                    return;
                }
                taskService.deleteTask(id);
                out.println("Task deleted: " + id);
            }
            default -> err.println("Unknown task action: '" + action + "'");
        }
    }

    private void handleMove(List<String> args) {
        if (args.size() != 3) {
            err.println("Usage: task move <task-id> <project-id>");
            return;
        }
        UUID taskId = CliUuidResolver.resolveTaskId(args.get(1), taskService);
        UUID targetProjectId = CliUuidResolver.resolveProjectId(args.get(2), projectService);
        Task task = taskService.moveTask(taskId, targetProjectId);
        out.println("Task " + task.getId() + " moved to project " + task.getProjectId());
    }

    private boolean confirmDeletion(Task task) {
        out.print("Delete task " + task.getId() + " - " + task.getTitle() + "? [y/N]: ");
        out.flush();
        String answer = input.get();
        return answer != null && answer.strip().equalsIgnoreCase("y");
    }

    private long parseVarianceThreshold(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("--exceeded expects a whole number of minutes, got '" + value + "'");
        }
    }
    private static String optionValue(List<String> args, int optionIndex, String option) {
        if (optionIndex + 1 >= args.size() || args.get(optionIndex + 1).startsWith("--")) {
            throw new IllegalArgumentException("Missing value for " + option);
        }
        return args.get(optionIndex + 1);
    }

    private Integer parseEstimate(String value) {
        if (value.equalsIgnoreCase("none")) {
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid estimate: '" + value + "'. Expected whole minutes or none");
        }
    }

    private LocalDate parseDate(String val) {
        try {
            return LocalDate.parse(val.strip());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Invalid date: '" + val + "'. Expected format: YYYY-MM-DD");
        }
    }

    private TaskState parseState(String val) {
        try {
            return TaskState.valueOf(val.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid task state: '" + val + "'. Allowed: " + Arrays.toString(TaskState.values()));
        }
    }

    private Priority parsePriority(String val) {
        try {
            return Priority.valueOf(val.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid priority: '" + val + "'. Allowed: " + Arrays.toString(Priority.values()));
        }
    }

    private TaskSortOrder parseSortOrder(String val) {
        return switch (val.strip().toLowerCase(Locale.ROOT)) {
            case "title" -> TaskSortOrder.TITLE_ASC;
            case "priority" -> TaskSortOrder.PRIORITY_DESC;
            case "duedate" -> TaskSortOrder.DUE_DATE_ASC;
            case "priority-duedate" -> TaskSortOrder.PRIORITY_DESC_THEN_DUE_DATE_ASC;
            default -> throw new IllegalArgumentException("Invalid sort order: '" + val + "'. Allowed: [title, priority, duedate, priority-duedate]");
        };
    }
}
