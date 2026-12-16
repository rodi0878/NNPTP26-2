package cz.upce.fei.nnptp.taskpulse.cli;

import cz.upce.fei.nnptp.taskpulse.service.ProjectService;
import cz.upce.fei.nnptp.taskpulse.service.TaskService;
import cz.upce.fei.nnptp.taskpulse.storage.csv.WorkspaceBackup;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Scanner;
import java.util.UUID;

public class TaskPulseCli {
    private final Map<String, CliCommandHandler> handlers = new LinkedHashMap<>();
    private final PrintStream out;
    private final PrintStream err;
    private final CliErrorHandler errorHandler;
    private final ByteArrayOutputStream pendingOutput = new ByteArrayOutputStream();
    private final PrintStream commandOut = new PrintStream(pendingOutput, true, StandardCharsets.UTF_8);
    private final Runnable persistChanges;
    private Scanner input;

    public TaskPulseCli(ProjectService projectService, TaskService taskService, PrintStream out, PrintStream err) {
        this(projectService, taskService, out, err, Clock.systemDefaultZone());
    }

    public TaskPulseCli(ProjectService projectService, TaskService taskService, PrintStream out, PrintStream err,
                        Clock clock) {
        this(projectService, taskService, out, err, clock, () -> { });
    }

    private TaskPulseCli(ProjectService projectService, TaskService taskService, PrintStream out, PrintStream err,
                         Clock clock, Runnable persistChanges) {
        Objects.requireNonNull(projectService, "ProjectService must not be null");
        Objects.requireNonNull(taskService, "TaskService must not be null");
        Objects.requireNonNull(clock, "Clock must not be null");
        this.out = Objects.requireNonNull(out, "out must not be null");
        this.err = Objects.requireNonNull(err, "err must not be null");
        this.persistChanges = Objects.requireNonNull(persistChanges, "persistChanges must not be null");
        this.errorHandler = new CliErrorHandler(this.err);
        handlers.put("project", new ProjectCliHandler(projectService, taskService, this::readLine, commandOut, err));
        handlers.put("task", new TaskCliHandler(projectService, taskService, this::readLine, commandOut, err));
        handlers.put("worklog", new WorklogCliHandler(taskService, commandOut, err));
        handlers.put("report", new ReportCliHandler(projectService, taskService, commandOut, err, clock));
    }

    public TaskPulseCli(ProjectService projectService, TaskService taskService) {
        this(projectService, taskService, System.out, System.err);
        this.input = new Scanner(System.in);
    }

    public TaskPulseCli(ProjectService projectService, TaskService taskService,
                        WorkspaceBackup backup, PrintStream out, PrintStream err) {
        this(projectService, taskService, backup, () -> { }, out, err);
    }

    public TaskPulseCli(ProjectService projectService, TaskService taskService, WorkspaceBackup backup,
                        Runnable persistChanges, PrintStream out, PrintStream err) {
        this(projectService, taskService, out, err, Clock.systemDefaultZone(), persistChanges);
        this.input = new Scanner(System.in);
        handlers.put("workspace", new WorkspaceCliHandler(backup, commandOut));
    }

    public void runInteractive(Scanner scanner) {
        this.input = scanner;
        out.println("TaskPulse CLI — type 'help' for commands, 'exit' to quit.");
        while (scanner.hasNextLine()) {
            String line = scanner.nextLine();
            boolean keepRunning = executeLine(line);
            if (!keepRunning) {
                break;
            }
        }
    }

    public boolean executeLine(String line) {
        if (line == null) {
            return false;
        }
        line = line.strip();
        if (line.isEmpty()) {
            return true;
        }

        List<String> tokens;
        try {
            tokens = CommandTokenizer.tokenize(line);
        } catch (IllegalArgumentException e) {
            errorHandler.handle(e);
            return true;
        }
        return executeTokens(tokens);
    }

    public boolean executeTokens(List<String> tokens) {
        if (tokens.isEmpty()) {
            return true;
        }

        String command = tokens.get(0).toLowerCase(Locale.ROOT);
        if (command.equals("exit") || command.equals("quit")) {
            return false;
        }

        if (command.equals("help")) {
            printHelp();
            return true;
        }
        CliCommandHandler handler = handlers.get(command);
        if (handler == null) {
            err.println("Unknown command: '" + command + "'. Type 'help' for available commands.");
            return true;
        }

        try {
            handler.handle(tokens.subList(1, tokens.size()));
        } catch (Exception e) {
            flushPendingOutput();
            errorHandler.handle(e);
            return true;
        }

        try {
            persistChanges.run();
            flushPendingOutput();
        } catch (Exception e) {
            pendingOutput.reset();
            errorHandler.handle(e);
        }
        return true;
    }

    private void flushPendingOutput() {
        out.print(pendingOutput.toString(StandardCharsets.UTF_8));
        out.flush();
        pendingOutput.reset();
    }

    private String readLine() {
        flushPendingOutput();
        return input != null && input.hasNextLine() ? input.nextLine() : null;
    }

    private void printHelp() {
        out.println("Available commands:");
        out.println("  project add <name> [description]");
        out.println("  project list");
        out.println("  project show <project-id>");
        out.println("  project edit <project-id> <name> [description]");
        out.println("  project delete <project-id> [--yes] [--force]");
        out.println("  task add <project-id> <title> [description] [--priority <priority>] [--estimate <minutes>] [--due <YYYY-MM-DD>]");
        out.println("  task list [--project <id>] [--state <state>] [--priority <priority>] [--label <label>]"
                + " [--search <text>] [--overdue] [--exceeded [<minutes>]] [--sort <title|priority|duedate|priority-duedate>]"
                + " [--from <YYYY-MM-DD>] [--to <YYYY-MM-DD>]");
        out.println("    Columns: ID | State | Priority | Due date | Title (dates: YYYY-MM-DD, no due date: -).");
        out.println("  task update <task-id> [--title <title>] [--description <text>] [--priority <priority>] [--estimate <minutes|none>] [--due <YYYY-MM-DD|none>]");
        out.println("  task show <task-id>");
        out.println("  task transition <task-id> <state>");
        out.println("  task label add <task-id> <label>");
        out.println("  task label remove <task-id> <label>");
        out.println("  task move <task-id> <project-id>");
        out.println("  task delete <task-id> [--yes]");
        out.println("  worklog log <task-id> <durationMinutes> --author <author> [--desc <description>] [--at <YYYY-MM-DD[THH:MM]>]");
        out.println("  worklog list <task-id> [--author <author>]");
        out.println("  " + ReportCliHandler.USAGE);
        out.println("    Without --output, prints to the console. Existing files are replaced only with --overwrite.");
        out.println("  workspace export <archive.zip>");
        out.println("  workspace import <archive.zip|csv-directory> (replaces current workspace)");
        out.println("  exit / quit");
    }

    static UUID parseUuid(String val) {
        try {
            return UUID.fromString(val.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid UUID format: '" + val + "'");
        }
    }
}
