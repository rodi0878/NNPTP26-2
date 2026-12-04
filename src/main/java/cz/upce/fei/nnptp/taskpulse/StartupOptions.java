package cz.upce.fei.nnptp.taskpulse;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;

record StartupOptions(Path dataDirectory, List<String> commandArguments) {

    static StartupOptions parse(String[] args, Path defaultDirectory) {
        List<String> arguments = List.of(args);
        if (arguments.isEmpty()) {
            return new StartupOptions(defaultDirectory, arguments);
        }

        String first = arguments.getFirst();
        String directory;
        int commandStart;
        if (first.equals("--data-dir")) {
            if (arguments.size() < 2 || arguments.get(1).startsWith("--")) {
                throw new IllegalArgumentException("Missing value for --data-dir. Use --data-dir <path>.");
            }
            directory = arguments.get(1);
            commandStart = 2;
        } else if (first.startsWith("--data-dir=")) {
            directory = first.substring("--data-dir=".length());
            commandStart = 1;
        } else {
            return new StartupOptions(defaultDirectory, arguments);
        }

        if (directory.isBlank()) {
            throw new IllegalArgumentException("The value of --data-dir must not be blank.");
        }

        Path dataDirectory;
        try {
            dataDirectory = Path.of(directory);
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("Invalid path for --data-dir: " + e.getReason(), e);
        }
        return new StartupOptions(dataDirectory, arguments.subList(commandStart, arguments.size()));
    }
}
