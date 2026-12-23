package net.flectone.pulse.module.command.flectonepulse.editor;

import net.flectone.pulse.config.*;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.file.FilePathProviderImpl;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.module.command.flectonepulse.editor.model.PatchOperation;
import net.flectone.pulse.module.command.flectonepulse.editor.model.SessionMedia;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EditorTest {

    @TempDir
    Path tempDir;

    private Path projectPath;
    private Path imagePath;
    private Message message;
    private ObjectMapper yamlMapper;
    private ObjectMapper jsonMapper;
    private EditorPatchApplier patchApplier;
    private EditorMediaProcessor mediaProcessor;
    private EditorBackupCreator backupCreator;

    @BeforeEach
    void setUp() throws IOException {
        projectPath = tempDir.resolve("FlectonePulse");
        Path backupPath = projectPath.resolve("backups");
        imagePath = projectPath.resolve("images");
        Files.createDirectories(projectPath.resolve("localizations"));
        Files.createDirectories(imagePath);

        yamlMapper = YAMLMapper.builder().build();
        jsonMapper = new ObjectMapper();

        FileFacade fileFacade = mock(FileFacade.class);
        Config config = mock(Config.class);
        Command command = mock(Command.class, RETURNS_DEEP_STUBS);
        Integration integration = mock(Integration.class);
        message = mock(Message.class, RETURNS_DEEP_STUBS);
        Permission permission = mock(Permission.class);
        Localization ruLoc = mock(Localization.class);
        when(ruLoc.language()).thenReturn("ru_ru");

        when(fileFacade.config()).thenReturn(config);
        when(fileFacade.command()).thenReturn(command);
        when(fileFacade.integration()).thenReturn(integration);
        when(fileFacade.message()).thenReturn(message);
        when(fileFacade.permission()).thenReturn(permission);
        when(fileFacade.localizations()).thenReturn(Map.of("ru_ru", ruLoc));

        Files.writeString(projectPath.resolve("config.yml"), """
                version: "1.9.0"
                database:
                  password: "super-secret-db-pass"
                language:
                  type: "ru_ru"
                """);
        Files.writeString(projectPath.resolve("command.yml"), """
                flectonepulse:
                  editor:
                    token: "fp_my_live_secret_token"
                    url: "https://flectone.net"
                """);
        Files.writeString(projectPath.resolve("integration.yml"), """
                discord:
                  token: "discord-bot-token"
                  enable: false
                """);
        Files.writeString(projectPath.resolve("message.yml"), "chat:\n  enable: true\n");
        Files.writeString(projectPath.resolve("permission.yml"), "command:\n  flectonepulse:\n    name: \"fp\"\n");
        Files.writeString(projectPath.resolve("localizations/ru_ru.yml"), "command:\n  ban:\n    format: \"old\"\n");

        FilePathProviderImpl pathProvider = new FilePathProviderImpl(projectPath);
        FLogger logger = mock(FLogger.class);

        patchApplier = new EditorPatchApplier(fileFacade, pathProvider, yamlMapper, jsonMapper, projectPath);
        mediaProcessor = new EditorMediaProcessor(fileFacade, jsonMapper, imagePath, logger);
        backupCreator = new EditorBackupCreator(fileFacade, pathProvider, mediaProcessor, projectPath, backupPath, DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss"), logger);
    }

    @Test
    void buildRedactedBundleHidesAllSecretsIncludingEditorToken() throws IOException {
        ObjectNode bundle = patchApplier.buildRedactedBundle();

        assertEquals(EditorPatchApplier.SECRET_SENTINEL, bundle.path("config").path("database").path("password").asString());
        assertEquals(EditorPatchApplier.SECRET_SENTINEL, bundle.path("command").path("flectonepulse").path("editor").path("token").asString());
        assertEquals(EditorPatchApplier.SECRET_SENTINEL, bundle.path("integration").path("discord").path("token").asString());
        assertEquals("ru_ru", bundle.path("config").path("language").path("type").asString());
        assertEquals("old", bundle.path("localizations").path("ru_ru").path("command").path("ban").path("format").asString());
    }

    @Test
    void applyOperationsPreservesSecretsAndSupportsBackupUndo() throws IOException {
        Path backupDir = backupCreator.createBackup(List.of());
        assertTrue(Files.isDirectory(backupDir));

        int applied = patchApplier.applyOperations(List.of(
                new PatchOperation("command.yml", "replace", "/flectonepulse/editor/token", StringNode.valueOf(EditorPatchApplier.SECRET_SENTINEL)),
                new PatchOperation("config.yml", "replace", "/database/password", StringNode.valueOf(EditorPatchApplier.SECRET_SENTINEL)),
                new PatchOperation("config.yml", "replace", "/language/type", StringNode.valueOf("en_us")),
                new PatchOperation("localizations/ru_ru.yml", "replace", "/command/ban/format", StringNode.valueOf("new_ban_msg")),
                new PatchOperation("localizations/de_de.yml", "add", "/", jsonMapper.readTree("{\"command\":{\"ban\":{\"format\":\"hallo\"}}}"))
        ));

        assertEquals(3, applied);

        JsonNode updatedCommand = yamlMapper.readTree(Files.readString(projectPath.resolve("command.yml")));
        assertEquals("fp_my_live_secret_token", updatedCommand.path("flectonepulse").path("editor").path("token").asString());

        JsonNode updatedConfig = yamlMapper.readTree(Files.readString(projectPath.resolve("config.yml")));
        assertEquals("super-secret-db-pass", updatedConfig.path("database").path("password").asString());
        assertEquals("en_us", updatedConfig.path("language").path("type").asString());

        JsonNode updatedRu = yamlMapper.readTree(Files.readString(projectPath.resolve("localizations/ru_ru.yml")));
        assertEquals("new_ban_msg", updatedRu.path("command").path("ban").path("format").asString());

        JsonNode createdDe = yamlMapper.readTree(Files.readString(projectPath.resolve("localizations/de_de.yml")));
        assertEquals("hallo", createdDe.path("command").path("ban").path("format").asString());

        int removed = patchApplier.applyOperations(List.of(
                new PatchOperation("localizations/de_de.yml", "remove", "/", null)
        ));
        assertEquals(1, removed);
        assertFalse(Files.exists(projectPath.resolve("localizations/de_de.yml")));

        Path latest = backupCreator.findLatestBackup();
        assertNotNull(latest);
        backupCreator.restoreBackup(latest);

        JsonNode restoredConfig = yamlMapper.readTree(Files.readString(projectPath.resolve("config.yml")));
        assertEquals("ru_ru", restoredConfig.path("language").path("type").asString());
    }

    @Test
    void resolveTargetFileRejectsPathTraversal() {
        assertThrows(IOException.class, () -> patchApplier.resolveTargetFile("localizations/../config"));
        assertThrows(IOException.class, () -> patchApplier.resolveTargetFile("unknown"));
    }

    @Test
    void collectMediaValidatesJsonTexturesAndHandlesStandaloneFiles() throws IOException {
        when(message.status().icon().values()).thenReturn(List.of("server-icon-1.png"));

        Files.writeString(imagePath.resolve("server-icon-1.png"), "icon-bytes");
        Files.writeString(imagePath.resolve("logo.png"), "logo-png-bytes");
        Files.writeString(imagePath.resolve("logo.json"), "{\"lastModified\":1,\"frames\":[{\"x\":0,\"y\":0,\"value\":\"abc\"}]}");
        Files.writeString(imagePath.resolve("standalone.json"), "{\"frames\":[{\"x\":0,\"y\":0,\"value\":\"xyz\"}]}");
        Files.writeString(imagePath.resolve("broken.json"), "{\"hello\":\"world\"}");
        Files.writeString(imagePath.resolve("raw.png"), "raw-png-bytes");

        SessionMedia media = mediaProcessor.collect();
        assertTrue(media.images().has("server-icon-1.png"));
        assertTrue(media.images().has("raw.png"));
        assertFalse(media.images().has("logo.png"));
        assertTrue(media.textures().has("logo.json"));
        assertTrue(media.textures().has("standalone.json"));
        assertFalse(media.textures().has("broken.json"));
    }

    @Test
    void saveImagesWritesUploadedPngsAndRestoresBackupOnUndo() throws IOException {
        Files.writeString(imagePath.resolve("server-icon-1.png"), "old-icon");

        Path backupDir = backupCreator.createBackup(List.of("server-icon-1.png", "new-icon.png"));
        String encoded = "data:image/png;base64," + Base64.getEncoder().encodeToString("new-bytes".getBytes());
        int saved = mediaProcessor.saveImages(Map.of(
                "server-icon-1.png", encoded,
                "new-icon.png", encoded,
                "../evil.png", encoded,
                ".hidden.png", encoded
        ));

        assertEquals(2, saved);
        assertEquals("new-bytes", Files.readString(imagePath.resolve("server-icon-1.png")));
        assertEquals("new-bytes", Files.readString(imagePath.resolve("new-icon.png")));

        backupCreator.restoreBackup(backupDir);
        assertEquals("old-icon", Files.readString(imagePath.resolve("server-icon-1.png")));
    }

}
