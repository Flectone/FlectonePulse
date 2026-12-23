package net.flectone.pulse.module.command.flectonepulse.editor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.module.command.flectonepulse.editor.model.EditorPatchResult;
import net.flectone.pulse.module.command.flectonepulse.editor.model.EditorSessionResult;
import net.flectone.pulse.module.command.flectonepulse.editor.model.PatchOperation;
import net.flectone.pulse.module.command.flectonepulse.editor.model.SessionMedia;
import net.flectone.pulse.platform.adapter.PlatformServerAdapter;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class EditorFacade {

    private static final List<String> KNOWN_INSPECTOR_PLUGINS = List.of(
            "TAB", "LiteBans", "Essentials", "CMI", "SuperVanish", "PremiumVanish",
            "LuckPerms", "PlaceholderAPI", "SkinsRestorer", "InteractiveChat", "DiscordSRV", "MiniMOTD"
    );

    private final FileFacade fileFacade;
    private final PlatformServerAdapter platformServerAdapter;
    private final EditorClient client;
    private final EditorPatchApplier patchApplier;
    private final EditorMediaProcessor mediaProcessor;
    private final EditorBackupCreator backupCreator;
    private final @Named("defaultMapper") ObjectMapper jsonMapper;
    private final FLogger fLogger;

    public EditorSessionResult createSession(@Nullable String playerLocale) {
        try {
            ObjectNode payload = jsonMapper.createObjectNode();
            payload.put("serverUuid", platformServerAdapter.getServerUUID());
            payload.put("projectVersion", StringUtils.defaultString(fileFacade.config().version()));
            payload.put("serverCore", platformServerAdapter.getServerCore());
            payload.put("serverVersion", StringUtils.defaultString(platformServerAdapter.getServerVersionName()));
            payload.put("platform", platformServerAdapter.getPlatformType().name().toLowerCase(Locale.ROOT));
            payload.put("locale", resolveLocale(playerLocale));

            ArrayNode pluginsNode = payload.putArray("plugins");
            for (String plugin : KNOWN_INSPECTOR_PLUGINS) {
                if (hasPlugin(plugin)) {
                    pluginsNode.add(plugin);
                }
            }

            payload.set("bundle", patchApplier.buildRedactedBundle());

            SessionMedia media = mediaProcessor.collect();
            if (!media.images().isEmpty()) {
                payload.set("images", media.images());
            }

            if (!media.textures().isEmpty()) {
                payload.set("textures", media.textures());
            }

            return client.createSession(payload);
        } catch (IOException e) {
            fLogger.warning(e);
            return EditorSessionResult.error("BUNDLE_ERROR", StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
        }
    }

    public EditorPatchResult fetchPatch(String rawCode) {
        return client.fetchPatch(rawCode, platformServerAdapter.getServerUUID());
    }

    public Path createEditorBackup(Collection<String> imageNames) throws IOException {
        return backupCreator.createBackup(imageNames);
    }

    public int applyPatch(List<PatchOperation> operations, Map<String, String> images) throws IOException {
        return patchApplier.applyOperations(operations) + mediaProcessor.saveImages(images);
    }

    public void restoreBackup(Path snapshotDir) throws IOException {
        backupCreator.restoreBackup(snapshotDir);
    }

    public @Nullable Path findLatestEditorBackup() {
        return backupCreator.findLatestBackup();
    }

    private boolean hasPlugin(String plugin) {
        try {
            return platformServerAdapter.hasProject(plugin);
        } catch (Exception _) {
            return false;
        }
    }

    private String resolveLocale(@Nullable String playerLocale) {
        if (StringUtils.isNotBlank(playerLocale)) {
            return playerLocale.trim().toLowerCase(Locale.ROOT);
        }

        String configLang = fileFacade.config().language().type();
        return StringUtils.isNotBlank(configLang) ? configLang.trim().toLowerCase(Locale.ROOT) : "en_us";
    }

}
