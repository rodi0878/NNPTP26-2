package cz.upce.fei.nnptp.taskpulse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StartupOptionsTest {

    private final Path defaultDirectory = Path.of(".taskpulse");

    @Test
    void noArgumentsSelectDefaultDirectoryAndInteractiveMode() {
        StartupOptions options = StartupOptions.parse(new String[]{}, defaultDirectory);

        assertThat(options.dataDirectory()).isEqualTo(defaultDirectory);
        assertThat(options.commandArguments()).isEmpty();
    }

    @Test
    void commandWithoutStartupOptionIsPreserved() {
        StartupOptions options = StartupOptions.parse(
                new String[]{"project", "add", "Course with spaces", "--data-dir=literal description"},
                defaultDirectory);

        assertThat(options.dataDirectory()).isEqualTo(defaultDirectory);
        assertThat(options.commandArguments())
                .containsExactly("project", "add", "Course with spaces", "--data-dir=literal description");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void directoryOptionPreservesCommandAndItsValues(boolean equalsSyntax) {
        String path = "school workspace=2026";
        String[] args = equalsSyntax
                ? new String[]{"--data-dir=" + path, "task", "list", "--search=--overdue"}
                : new String[]{"--data-dir", path, "task", "list", "--search=--overdue"};

        StartupOptions options = StartupOptions.parse(args, defaultDirectory);

        assertThat(options.dataDirectory()).isEqualTo(Path.of(path));
        assertThat(options.commandArguments()).containsExactly("task", "list", "--search=--overdue");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void directoryOptionWithoutCommandSelectsInteractiveMode(boolean equalsSyntax) {
        String[] args = equalsSyntax
                ? new String[]{"--data-dir=school"}
                : new String[]{"--data-dir", "school"};

        StartupOptions options = StartupOptions.parse(args, defaultDirectory);

        assertThat(options.dataDirectory()).isEqualTo(Path.of("school"));
        assertThat(options.commandArguments()).isEmpty();
    }

    @Test
    void absolutePathIsPreserved() {
        Path absolute = Path.of("school workspace").toAbsolutePath();

        StartupOptions options = StartupOptions.parse(
                new String[]{"--data-dir", absolute.toString(), "project", "list"}, defaultDirectory);

        assertThat(options.dataDirectory()).isEqualTo(absolute);
    }

    @Test
    void equalsSyntaxAllowsPathBeginningWithDashes() {
        StartupOptions options = StartupOptions.parse(
                new String[]{"--data-dir=--school", "project", "list"}, defaultDirectory);

        assertThat(options.dataDirectory()).isEqualTo(Path.of("--school"));
        assertThat(options.commandArguments()).containsExactly("project", "list");
    }

    @Test
    void missingDirectoryValueIsRejected() {
        assertThatThrownBy(() -> StartupOptions.parse(new String[]{"--data-dir"}, defaultDirectory))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Missing value for --data-dir");
    }

    @ParameterizedTest
    @ValueSource(strings = {"--demo", "--data-dir=school"})
    void anotherSwitchIsNotUsedAsDirectory(String nextArgument) {
        assertThatThrownBy(() -> StartupOptions.parse(
                new String[]{"--data-dir", nextArgument}, defaultDirectory))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Missing value for --data-dir");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t"})
    void blankSpaceSeparatedDirectoryIsRejected(String value) {
        assertThatThrownBy(() -> StartupOptions.parse(new String[]{"--data-dir", value}, defaultDirectory))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("--data-dir must not be blank");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t"})
    void blankEqualsSeparatedDirectoryIsRejected(String value) {
        assertThatThrownBy(() -> StartupOptions.parse(new String[]{"--data-dir=" + value}, defaultDirectory))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("--data-dir must not be blank");
    }

    @Test
    void invalidPathNamesOptionInError() {
        assertThatThrownBy(() -> StartupOptions.parse(new String[]{"--data-dir=bad\u0000path"}, defaultDirectory))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid path for --data-dir");
    }

    @Test
    void demoArgumentIsPreservedWithSelectedDirectory() {
        StartupOptions options = StartupOptions.parse(
                new String[]{"--data-dir", "school", "--demo"}, defaultDirectory);

        assertThat(options.dataDirectory()).isEqualTo(Path.of("school"));
        assertThat(options.commandArguments()).containsExactly("--demo");
    }
}
