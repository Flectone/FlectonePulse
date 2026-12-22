package net.flectone.pulse.module.command.flectonepulse.editor;

import net.flectone.pulse.config.Command;
import net.flectone.pulse.config.Config;
import net.flectone.pulse.config.Integration;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.config.Permission;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.file.FilePathProviderImpl;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.platform.adapter.PlatformServerAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WebEditorServiceTest {

    @TempDir
    Path tempDir;

    private Path projectPath;
    private Path backupPath;
    private ObjectMapper yamlMapper;
    private ObjectMapper jsonMapper;
    private WebEditorService service;

    @BeforeEach
    void setUp() throws IOException {
        projectPath = tempDir.resolve("FlectonePulse");
        backupPath = projectPath.resolve("backups");
        Files.createDirectories(projectPath.resolve("localizations"));

        yamlMapper = YAMLMapper.builder().build();
        jsonMapper = new ObjectMapper();

        FileFacade fileFacade = mock(FileFacade.class);
        Config config = mock(Config.class);
        Command command = mock(Command.class);
        Integration integration = mock(Integration.class);
        Message message = mock(Message.class);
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

        service = new WebEditorService(
                fileFacade,
                new FilePathProviderImpl(projectPath),
                mock(PlatformServerAdapter.class),
                mock(HttpClient.class),
                yamlMapper,
                jsonMapper,
                projectPath,
                backupPath,
                DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss"),
                mock(FLogger.class)
        );
    }

    @Test
    void buildRedactedBundleHidesAllSecretsIncludingEditorToken() throws IOException {
        ObjectNode bundle = service.buildRedactedBundle();

        assertEquals(WebEditorService.SECRET_SENTINEL, bundle.path("config").path("database").path("password").asString());
        assertEquals(WebEditorService.SECRET_SENTINEL, bundle.path("command").path("flectonepulse").path("editor").path("token").asString());
        assertEquals(WebEditorService.SECRET_SENTINEL, bundle.path("integration").path("discord").path("token").asString());
        assertEquals("ru_ru", bundle.path("config").path("language").path("type").asString());
        assertEquals("old", bundle.path("localizations").path("ru_ru").path("command").path("ban").path("format").asString());
    }

    @Test
    void applyOperationsPreservesSecretsAndSupportsBackupUndo() throws IOException {
        Path backupDir = service.createEditorBackup();
        assertTrue(Files.isDirectory(backupDir));

        int applied = service.applyOperations(List.of(
                new WebEditorService.PatchOp("command.yml", "replace", "/flectonepulse/editor/token", StringNode.valueOf(WebEditorService.SECRET_SENTINEL)),
                new WebEditorService.PatchOp("config.yml", "replace", "/database/password", StringNode.valueOf(WebEditorService.SECRET_SENTINEL)),
                new WebEditorService.PatchOp("config.yml", "replace", "/language/type", StringNode.valueOf("en_us")),
                new WebEditorService.PatchOp("localizations/ru_ru.yml", "replace", "/command/ban/format", StringNode.valueOf("new_ban_msg")),
                new WebEditorService.PatchOp("localizations/de_de.yml", "add", "/", jsonMapper.readTree("{\"command\":{\"ban\":{\"format\":\"hallo\"}}}"))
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

        int removed = service.applyOperations(List.of(
                new WebEditorService.PatchOp("localizations/de_de.yml", "remove", "/", null)
        ));
        assertEquals(1, removed);
        assertFalse(Files.exists(projectPath.resolve("localizations/de_de.yml")));

        Path latest = service.findLatestEditorBackup();
        assertNotNull(latest);
        service.restoreBackup(latest);

        JsonNode restoredConfig = yamlMapper.readTree(Files.readString(projectPath.resolve("config.yml")));
        assertEquals("ru_ru", restoredConfig.path("language").path("type").asString());
    }

    @Test
    void resolveTargetFileRejectsPathTraversal() {
        assertThrows(IOException.class, () -> service.resolveTargetFile("localizations/../config"));
        assertThrows(IOException.class, () -> service.resolveTargetFile("unknown"));
    }

}
