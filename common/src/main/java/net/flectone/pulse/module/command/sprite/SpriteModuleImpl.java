package net.flectone.pulse.module.command.sprite;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Command;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.config.Permission;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.dispatcher.MessageDispatcher;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.EventMetadata;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.platform.adapter.PlatformServerAdapter;
import net.flectone.pulse.platform.controller.ModuleCommandController;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.provider.CommandParserProvider;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.service.MojangAssetService;
import net.flectone.pulse.service.SocialService;
import org.apache.commons.lang3.RegExUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.incendo.cloud.context.CommandContext;
import org.incendo.cloud.suggestion.BlockingSuggestionProvider;
import org.incendo.cloud.suggestion.Suggestion;
import org.jspecify.annotations.NonNull;

import java.io.File;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class SpriteModuleImpl implements SpriteModule {

    private static final Pattern SPRITE_PATTERN = Pattern.compile("^minecraft:|\\s+x=.*");

    private final Map<String, List<String>> atlasSpritesMap = new ConcurrentHashMap<>();

    private final FileFacade fileFacade;
    private final CommandParserProvider commandParserProvider;
    private final MessageDispatcher messageDispatcher;
    private final PlatformServerAdapter platformServerAdapter;
    private final TaskScheduler taskScheduler;
    private final ModuleController moduleController;
    private final ModuleCommandController commandModuleController;
    private final MojangAssetService mojangAssetService;
    private final FLogger fLogger;
    private final SocialService socialService;
    private final @Named("minecraftPath") Path minecraftPath;

    @Override
    public void onEnable() {
        atlasSpritesMap.clear();
        taskScheduler.runAsync(this::loadLocalAtlases);

        String promptCategory = commandModuleController.addPrompt(this, 0, Localization.Command.Prompt::category);
        String promptNumber = commandModuleController.addPrompt(this, 1, Localization.Command.Prompt::number);
        commandModuleController.registerCommand(this, manager -> manager
                .required(promptCategory, commandParserProvider.singleMessageParser(), categorySuggestion())
                .optional(promptNumber, commandParserProvider.integerParser())
                .permission(permission().name())
        );
    }

    @Override
    public void onDisable() {
        commandModuleController.clearPrompts(this);
    }

    private @NonNull BlockingSuggestionProvider<FPlayer> categorySuggestion() {
        return (_, _) -> config().categories()
                .stream()
                .map(Suggestion::suggestion)
                .toList();
    }

    @Override
    public void execute(FPlayer fPlayer, CommandContext<FPlayer> commandContext) {
        if (moduleController.isDisabledFor(this, fPlayer, true)) return;

        String atlas = commandModuleController.getArgument(this, commandContext, 0);
        if (!config().categories().contains(atlas)) {
            messageDispatcher.dispatch(EventMetadata.builder()
                    .messageContext(fResolver -> MessageContext.builder()
                            .module(ModuleName.ERROR)
                            .sender(fPlayer)
                            .receiver(fResolver)
                            .message(localization(fResolver).nullAtlas())
                            .build()
                    )
                    .build()
            );

            return;
        }

        String normalizedAtlas = normalizeAtlasName(atlas);
        if (atlasSpritesMap.containsKey(normalizedAtlas)) {
            sendSprites(fPlayer, atlas, commandContext);
            return;
        }

        messageDispatcher.dispatch(EventMetadata.builder()
                .messageContext(fResolver -> MessageContext.builder()
                        .module(this.name())
                        .sender(fPlayer)
                        .receiver(fResolver)
                        .message(Strings.CS.replace(localization(fResolver).atlasDownloading(), "<atlas>", atlas))
                        .build()
                )
                .build()
        );

        taskScheduler.runAsync(name(), () -> {
            int responseCode = downloadAtlasFile(atlas);
            if (responseCode != HttpURLConnection.HTTP_OK) {
                messageDispatcher.dispatch(EventMetadata.builder()
                        .messageContext(fResolver -> MessageContext.builder()
                                .module(ModuleName.ERROR)
                                .sender(fPlayer)
                                .receiver(fResolver)
                                .message(responseCode != HttpURLConnection.HTTP_NOT_FOUND ? localization(fResolver).downloadError() : localization(fResolver).nullAtlas())
                                .build()
                        )
                        .build()
                );
                return;
            }

            loadLocalAtlases();
            sendSprites(fPlayer, atlas, commandContext);
        });
    }

    @Override
    public ModuleName name() {
        return ModuleName.COMMAND_SPRITE;
    }

    @Override
    public Command.Sprite config() {
        return fileFacade.command().sprite();
    }

    @Override
    public Permission.Command.Sprite permission() {
        return fileFacade.permission().command().sprite();
    }

    @Override
    public Localization.Command.Sprite localization(FPlayer fPlayer) {
        return fileFacade.localization(socialService.getSetting(fPlayer, SettingText.LOCALE)).command().sprite();
    }

    private void sendSprites(FPlayer fPlayer, String atlas, CommandContext<FPlayer> commandContext) {
        List<String> sprites = atlasSpritesMap.get(normalizeAtlasName(atlas));
        if (sprites == null || sprites.isEmpty()) {
            messageDispatcher.dispatch(EventMetadata.builder()
                    .messageContext(fResolver -> MessageContext.builder()
                            .module(ModuleName.ERROR)
                            .sender(fPlayer)
                            .receiver(fResolver)
                            .message(localization(fResolver).nullAtlas())
                            .build()
                    )
                    .build()
            );

            return;
        }

        int size = sprites.size();

        String promptNumber = commandModuleController.getPrompt(this, 1);
        Optional<Integer> optionalNumber = commandContext.optional(promptNumber);
        int page = optionalNumber.orElse(1);

        int perPage = config().perPage();

        int countPage = (int) Math.ceil((double) size / perPage);
        if (page > countPage || page < 1) {
            messageDispatcher.dispatch(EventMetadata.builder()
                    .messageContext(fResolver -> MessageContext.builder()
                            .module(ModuleName.ERROR)
                            .sender(fPlayer)
                            .receiver(fResolver)
                            .message(localization(fResolver).nullPage())
                            .build()
                    )
                    .build()
            );

            return;
        }

        List<String> finalSprites = sprites.stream()
                .skip((long) (page - 1) * perPage)
                .limit(perPage)
                .toList();

        StringBuilder stringBuilder = new StringBuilder();

        // header
        stringBuilder
                .append(StringUtils.replaceEach(
                        localization(fPlayer).header(),
                        new String[]{"<atlas>", "<count>"},
                        new String[]{atlas, String.valueOf(size)}
                ))
                .append("<br>");

        // line
        for (String sprite : finalSprites) {
            stringBuilder.append(StringUtils.replaceEach(
                    localization(fPlayer).lineElement(),
                    new String[]{"<atlas>", "<sprite>"},
                    // "chest" atlas in game files is called "chest", but to display it, you need to use the name "chests"
                    // Why Mojang?
                    new String[]{"chest".equalsIgnoreCase(atlas) ? "chests" : atlas, sprite}
            ));
        }

        // footer
        String commandLine = "/" + commandModuleController.getCommandName(this) + " " + atlas;
        stringBuilder
                .append("<br>")
                .append(StringUtils.replaceEach(
                        localization(fPlayer).footer(),
                        new String[]{"<command>", "<prev_page>", "<next_page>", "<current_page>", "<last_page>"},
                        new String[]{
                                commandLine,
                                String.valueOf(page - 1),
                                String.valueOf(page + 1),
                                String.valueOf(page),
                                String.valueOf(countPage)
                        }
                ));

        String message = stringBuilder.toString();

        messageDispatcher.dispatch(EventMetadata.builder()
                .sound(soundOrThrow())
                .messageContext(fResolver -> MessageContext.builder()
                        .module(this.name())
                        .sender(fPlayer)
                        .receiver(fResolver)
                        .message(message)
                        .build()
                )
                .build()
        );
    }

    private void loadLocalAtlases() {
        File atlasesFolder = resolveAtlasesFolder().toFile();
        if (!atlasesFolder.exists()) return;

        File[] atlases = atlasesFolder.listFiles();
        if (atlases == null) return;

        for (File atlas : atlases) {
            if (!atlas.isFile() || !atlas.getName().endsWith(".txt")) continue;

            String atlasName = normalizeAtlasName(StringUtils.replaceEach(
                    atlas.getName(),
                    new String[]{"minecraft_textures_atlas_", ".png.txt", ".txt"},
                    new String[]{"", "", ""}
            ));

            if (atlasSpritesMap.containsKey(atlasName)) continue;

            try (Stream<String> lines = Files.lines(atlas.toPath(), StandardCharsets.UTF_8)) {
                List<String> sprites = lines
                        .map(string -> RegExUtils.replaceAll((CharSequence) string, SPRITE_PATTERN, ""))
                        .filter(StringUtils::isNotEmpty)
                        .toList();
                atlasSpritesMap.put(atlasName, sprites);
            } catch (IOException e) {
                fLogger.warning(e);
            }
        }
    }

    private int downloadAtlasFile(String atlasName) {
        String normalizedAtlas = normalizeAtlasName(atlasName);
        Path atlasesFolder = resolveAtlasesFolder();
        if (Files.exists(atlasesFolder.resolve(normalizedAtlas + ".txt")) || Files.exists(atlasesFolder.resolve("minecraft_textures_atlas_" + atlasName + ".png.txt"))) {
            return HttpURLConnection.HTTP_OK;
        }

        return mojangAssetService.downloadAtlases(platformServerAdapter.getServerVersionName(), normalizedAtlas, atlasesFolder);
    }

    private String normalizeAtlasName(String atlasName) {
        // "chest" in older configs maps to Mojang's "chests" atlas
        return "chest".equalsIgnoreCase(atlasName) ? "chests" : atlasName;
    }

    private Path resolveAtlasesFolder() {
        return minecraftPath
                .resolve(platformServerAdapter.getServerVersionName())
                .resolve("atlases");
    }

}