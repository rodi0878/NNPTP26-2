package cz.upce.fei.nnptp.taskpulse.storage.csv;

import cz.upce.fei.nnptp.taskpulse.domain.Project;
import cz.upce.fei.nnptp.taskpulse.domain.Task;
import cz.upce.fei.nnptp.taskpulse.storage.IWorkspaceUnitOfWork;
import cz.upce.fei.nnptp.taskpulse.storage.ProjectRepository;
import cz.upce.fei.nnptp.taskpulse.storage.StorageException;
import cz.upce.fei.nnptp.taskpulse.storage.TaskRepository;
import cz.upce.fei.nnptp.taskpulse.storage.WorkspaceChangeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceUnitOfWorkTest {

    @TempDir
    Path workspace;

    @Test
    void tracksCreatedModifiedAndDeletedEntities() {
        CsvStorageManager storage = new CsvStorageManager(workspace);
        Project project;
        Task task;

        try (IWorkspaceUnitOfWork unitOfWork = storage.openUnitOfWork()) {
            project = unitOfWork.projects().save(new Project("Original"));
            task = unitOfWork.tasks().save(new Task(project.getId(), "Task"));

            WorkspaceChangeSet changes = unitOfWork.changes();
            assertThat(changes.createdProjectIds()).containsExactly(project.getId());
            assertThat(changes.createdTaskIds()).containsExactly(task.getId());

            unitOfWork.commit();
        }

        try (IWorkspaceUnitOfWork unitOfWork = storage.openUnitOfWork()) {
            Project loadedProject = unitOfWork.projects().findById(project.getId()).orElseThrow();
            Task loadedTask = unitOfWork.tasks().findById(task.getId()).orElseThrow();
            loadedProject.setName("Changed");
            loadedTask.addLabel("changed");

            WorkspaceChangeSet changes = unitOfWork.changes();
            assertThat(changes.modifiedProjectIds()).containsExactly(project.getId());
            assertThat(changes.modifiedTaskIds()).containsExactly(task.getId());
        }

        try (IWorkspaceUnitOfWork unitOfWork = storage.openUnitOfWork()) {
            unitOfWork.tasks().deleteById(task.getId());
            unitOfWork.projects().deleteById(project.getId());

            WorkspaceChangeSet changes = unitOfWork.changes();
            assertThat(changes.deletedProjectIds()).containsExactly(project.getId());
            assertThat(changes.deletedTaskIds()).containsExactly(task.getId());
        }
    }

    @Test
    void rollbackRestoresOriginalInMemoryState() {
        CsvStorageManager storage = new CsvStorageManager(workspace);
        Project project;

        try (IWorkspaceUnitOfWork unitOfWork = storage.openUnitOfWork()) {
            project = unitOfWork.projects().save(new Project("Original"));
            unitOfWork.commit();
        }

        try (IWorkspaceUnitOfWork unitOfWork = storage.openUnitOfWork()) {
            ProjectRepository projects = unitOfWork.projects();
            TaskRepository tasks = unitOfWork.tasks();
            projects.findById(project.getId()).orElseThrow().setName("Changed");
            tasks.save(new Task(project.getId(), "Temporary"));

            unitOfWork.rollback();

            assertThat(projects.findById(project.getId()).orElseThrow().getName()).isEqualTo("Original");
            assertThat(tasks.findAll()).isEmpty();
        }
    }

    @Test
    void failedAtomicReplacementKeepsOriginalWorkspace() {
        CsvStorageManager storage = new CsvStorageManager(workspace);
        Project project;

        try (IWorkspaceUnitOfWork unitOfWork = storage.openUnitOfWork()) {
            project = unitOfWork.projects().save(new Project("Original"));
            unitOfWork.commit();
        }

        CsvStorageManager failingStorage = new CsvStorageManager(
                workspace,
                new FailSecondMoveFileOperations()
        );

        try (IWorkspaceUnitOfWork unitOfWork = failingStorage.openUnitOfWork()) {
            unitOfWork.projects().findById(project.getId()).orElseThrow().setName("Changed");
            assertThatThrownBy(unitOfWork::commit).isInstanceOf(StorageException.class);
        }

        try (IWorkspaceUnitOfWork unitOfWork = storage.openUnitOfWork()) {
            Project reloaded = unitOfWork.projects().findById(project.getId()).orElseThrow();
            assertThat(reloaded.getName()).isEqualTo("Original");
        }
    }

    @Test
    void unchangedWorkspaceCommitDoesNotReplaceStorage() {
        CsvStorageManager storage = new CsvStorageManager(workspace);

        try (IWorkspaceUnitOfWork unitOfWork = storage.openUnitOfWork()) {
            unitOfWork.projects().save(new Project("Original"));
            unitOfWork.commit();
        }

        CountingFileOperations operations = new CountingFileOperations();
        CsvStorageManager trackedStorage = new CsvStorageManager(workspace, operations);

        try (IWorkspaceUnitOfWork unitOfWork = trackedStorage.openUnitOfWork()) {
            unitOfWork.projects().findAll();

            assertThat(unitOfWork.hasChanges()).isFalse();

            unitOfWork.commit();
        }

        assertThat(operations.moveCount).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = { "tasks.csv", "worklogs.csv" })
    void unchangedCommitRecreatesMissingWorkspaceFile(String fileName) throws IOException {

        CsvStorageManager storage = new CsvStorageManager(workspace);

        try (IWorkspaceUnitOfWork unitOfWork = storage.openUnitOfWork()) {
            unitOfWork.commit();
        }

        Path missingFile = workspace.resolve(fileName);
        Files.delete(missingFile);

        try (IWorkspaceUnitOfWork unitOfWork = storage.openUnitOfWork()) {
            unitOfWork.commit();
        }

        assertThat(Files.isRegularFile(missingFile)).isTrue();
    }

    @Test
    void saveChangesPersistsAndKeepsUnitOfWorkActive() {
        CsvStorageManager storage = new CsvStorageManager(workspace);

        try (IWorkspaceUnitOfWork unitOfWork = storage.openUnitOfWork()) {
            unitOfWork.projects().save(new Project("First"));
            unitOfWork.saveChanges();

            assertThat(loadProjectNames(storage)).containsExactly("First");
            assertThat(unitOfWork.hasChanges()).isFalse();

            unitOfWork.projects().save(new Project("Second"));
            unitOfWork.saveChanges();
        }

        assertThat(loadProjectNames(storage)).containsExactlyInAnyOrder("First", "Second");
    }

    @Test
    void saveChangesWithoutChangesDoesNotReplaceStorage() {
        CsvStorageManager storage = new CsvStorageManager(workspace);
        try (IWorkspaceUnitOfWork unitOfWork = storage.openUnitOfWork()) {
            unitOfWork.projects().save(new Project("Original"));
            unitOfWork.commit();
        }

        CountingFileOperations operations = new CountingFileOperations();
        try (IWorkspaceUnitOfWork unitOfWork = new CsvStorageManager(workspace, operations).openUnitOfWork()) {
            unitOfWork.projects().findAll();
            unitOfWork.saveChanges();
        }

        assertThat(operations.moveCount).isZero();
    }

    @Test
    void failedSaveRevertsToLastSavePointAndStaysActive() {
        CsvStorageManager storage = new CsvStorageManager(workspace);
        try (IWorkspaceUnitOfWork unitOfWork = storage.openUnitOfWork()) {
            unitOfWork.projects().save(new Project("Original"));
            unitOfWork.commit();
        }

        CsvStorageManager failingStorage = new CsvStorageManager(workspace, new FailSecondMoveFileOperations());
        try (IWorkspaceUnitOfWork unitOfWork = failingStorage.openUnitOfWork()) {
            Project project = unitOfWork.projects().findAll().get(0);
            project.setName("Changed");
            unitOfWork.tasks().save(new Task(project.getId(), "Unsaved"));

            assertThatThrownBy(unitOfWork::saveChanges)
                    .isInstanceOf(StorageException.class)
                    .hasMessageStartingWith("Changes could not be saved and were reverted");

            assertThat(unitOfWork.projects().findAll()).extracting(Project::getName).containsExactly("Original");
            assertThat(unitOfWork.tasks().findAll()).isEmpty();
            assertThat(unitOfWork.hasChanges()).isFalse();

            unitOfWork.projects().save(new Project("Added later"));
            unitOfWork.saveChanges();
        }

        assertThat(loadProjectNames(storage)).containsExactlyInAnyOrder("Original", "Added later");
    }

    private static List<String> loadProjectNames(CsvStorageManager storage) {
        try (IWorkspaceUnitOfWork unitOfWork = storage.openUnitOfWork()) {
            return unitOfWork.projects().findAll().stream().map(Project::getName).toList();
        }
    }

    private static class CountingFileOperations extends WorkspaceFileOperations {
        private int moveCount;

        @Override
        void moveAtomically(Path source, Path target) throws IOException {
            moveCount++;
            super.moveAtomically(source, target);
        }
    }

    private static class FailSecondMoveFileOperations extends WorkspaceFileOperations {
        private int moveCount;

        @Override
        void moveAtomically(Path source, Path target) throws IOException {
            moveCount++;
            if (moveCount == 2) {
                throw new IOException("Simulated activation failure");
            }
            super.moveAtomically(source, target);
        }
    }
}
