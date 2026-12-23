package net.flectone.pulse.module.command.flectonepulse.editor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.file.FilePathProvider;
import net.flectone.pulse.logging.FLogger;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class EditorBackupCreator {

    private final FileFacade fileFacade;
    private final FilePathProvider filePathProvider;
    private final EditorMediaProcessor mediaProcessor;
    private final @Named("projectPath") Path projectPath;
    private final @Named("backupPath") Path backupPath;
    private final DateTimeFormatter dateTimeFormatter;
    private final FLogger fLogger;

    public Path createBackup(Collection<String> imageNames) throws IOException {
        Path editorBackupsRoot = backupPath.resolve("editor");
        String stamp = LocalDateTime.now().format(dateTimeFormatter) + "_" + System.currentTimeMillis();
        Path snapshotDir = editorBackupsRoot.resolve(stamp);
        Files.createDirectories(snapshotDir);

        List<Path> filesToBackup = new ArrayList<>();
        filesToBackup.add(filePathProvider.get(fileFacade.config()));
        filesToBackup.add(filePathProvider.get(fileFacade.command()));
        filesToBackup.add(filePathProvider.get(fileFacade.integration()));
        filesToBackup.add(filePathProvider.get(fileFacade.message()));
        filesToBackup.add(filePathProvider.get(fileFacade.permission()));

        for (Localization localization : fileFacade.localizations().values()) {
            filesToBackup.add(filePathProvider.get(localization));
        }

        for (String name : imageNames) {
            Path imageFile = mediaProcessor.resolveSafePngPath(name);
            if (imageFile != null) {
                filesToBackup.add(imageFile);
            }
        }

        Path normalizedProject = projectPath.toAbsolutePath().normalize();
        for (Path source : filesToBackup) {
            if (!Files.isRegularFile(source)) continue;

            Path normalizedSource = source.toAbsolutePath().normalize();
            if (!normalizedSource.startsWith(normalizedProject)) continue;

            Path relative = normalizedProject.relativize(normalizedSource);
            Path target = snapshotDir.resolve(relative);

            if (target.getParent() != null) {
                Files.createDirectories(target.getParent());
            }

            Files.copy(normalizedSource, target, StandardCopyOption.REPLACE_EXISTING);
        }

        return snapshotDir;
    }

    public void restoreBackup(Path snapshotDir) throws IOException {
        if (snapshotDir == null || !Files.isDirectory(snapshotDir)) {
            throw new IOException("Backup directory does not exist");
        }

        Path normalizedSnapshot = snapshotDir.toAbsolutePath().normalize();
        Path normalizedProject = projectPath.toAbsolutePath().normalize();

        try (Stream<Path> walk = Files.walk(normalizedSnapshot)) {
            for (Path backupFile : walk.filter(Files::isRegularFile).toList()) {
                Path relative = normalizedSnapshot.relativize(backupFile);
                Path target = normalizedProject.resolve(relative).normalize();
                if (!target.startsWith(normalizedProject)) {
                    throw new IOException("Unsafe backup path: " + relative);
                }

                if (target.getParent() != null) {
                    Files.createDirectories(target.getParent());
                }

                Files.copy(backupFile, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    public @Nullable Path findLatestBackup() {
        Path editorBackupsRoot = backupPath.resolve("editor");
        if (!Files.isDirectory(editorBackupsRoot)) return null;

        try (Stream<Path> dirs = Files.list(editorBackupsRoot)) {
            return dirs.filter(Files::isDirectory)
                    .max(Comparator.comparing(path -> path.getFileName().toString()))
                    .orElse(null);
        } catch (IOException e) {
            fLogger.warning(e);
            return null;
        }
    }

}
