package net.flectone.pulse.module.command.geolocate;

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
import net.flectone.pulse.module.command.geolocate.model.GeolocateMessageContext;
import net.flectone.pulse.module.command.geolocate.model.IpResponse;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.platform.controller.ModuleCommandController;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.formatter.TimeFormatter;
import net.flectone.pulse.platform.provider.CommandParserProvider;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.service.SocialService;
import net.flectone.pulse.util.WebUtil;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.incendo.cloud.context.CommandContext;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.Scanner;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class GeolocateModuleImpl implements GeolocateModule {

    private final @Named("defaultMapper") ObjectMapper objectMapper;
    private final FileFacade fileFacade;
    private final FPlayerService fPlayerService;
    private final PlatformPlayerAdapter platformPlayerAdapter;
    private final CommandParserProvider commandParserProvider;
    private final TimeFormatter timeFormatter;
    private final MessagePipeline messagePipeline;
    private final MessageDispatcher messageDispatcher;
    private final ModuleController moduleController;
    private final ModuleCommandController commandModuleController;
    private final SocialService socialService;
    private final TaskScheduler taskScheduler;
    private final FLogger fLogger;
    private final WebUtil webUtil;

    @Override
    public void onEnable() {
        String promptPlayer = commandModuleController.addPrompt(this, 0, Localization.Command.Prompt::player);
        commandModuleController.registerCommand(this, manager -> manager
                .permission(permission().name())
                .required(promptPlayer, commandParserProvider.playerParser(config().suggestOfflinePlayers()))
        );
    }

    @Override
    public void onDisable() {
        commandModuleController.clearPrompts(this);
    }

    @Override
    public void execute(FPlayer fPlayer, CommandContext<FPlayer> commandContext) {
        if (moduleController.isDisabledFor(this, fPlayer, true)) return;

        String playerName = commandModuleController.getArgument(this, commandContext, 0);

        FPlayer tempFTarget = fPlayerService.getFPlayer(playerName);

        FPlayer fTarget;
        String ip;
        if (tempFTarget.isUnknown()) {
            fTarget = tempFTarget.toBuilder().name(playerName).build();
            ip = playerName;
        } else {
            fTarget = tempFTarget;
            ip = platformPlayerAdapter.isOnline(fTarget) ? platformPlayerAdapter.getIp(fTarget) : fTarget.ip();
        }

        // the lookup goes to another server, the command thread does not wait for it
        taskScheduler.runAsync(name(), () -> sendGeolocation(fPlayer, fTarget, ip));
    }

    private void sendGeolocation(FPlayer fPlayer, FPlayer fTarget, @Nullable String ip) {
        IpResponse response = getGeolocation(ip);
        if (response == null || !response.isSuccess()) {
            if (fTarget.isUnknown()) {
                messageDispatcher.dispatch(EventMetadata.builder()
                        .messageContext(fResolver -> MessageContext.builder()
                                .module(ModuleName.ERROR)
                                .sender(fPlayer)
                                .receiver(fResolver)
                                .message(localization(fResolver).nullPlayer())
                                .build()
                        )
                        .build()
                );
                return;
            }

            messageDispatcher.dispatch(EventMetadata.builder()
                    .messageContext(fResolver -> MessageContext.builder()
                            .module(ModuleName.ERROR)
                            .sender(fPlayer)
                            .receiver(fResolver)
                            .message(localization(fResolver).nullOrError())
                            .build()
                    )
                    .build()
            );
            return;
        }

        long userCurrentTime = getUserCurrentTime(response);

        messageDispatcher.dispatch(EventMetadata.builder()
                .destination(config().destination())
                .sound(soundOrThrow())
                .messageContext(fResolver -> GeolocateMessageContext.builder()
                        .base(MessageContext.builder()
                                .module(this.name())
                                .sender(fPlayer)
                                .receiver(fResolver)
                                .message(StringUtils.replaceEach(localization(fResolver).format(),
                                        new String[]{"<country>", "<region_name>", "<city>", "<timezone>", "<mobile>", "<proxy>", "<hosting>", "<query>", "<current_time>"},
                                        new String[]{response.country(), response.region(), response.city(), response.timezone(), String.valueOf(response.mobile()), String.valueOf(response.proxy()), String.valueOf(response.hosting()), response.query(), timeFormatter.formatDate(fResolver, userCurrentTime)}
                                ))
                                .tagResolver(messagePipeline.targetTag(fResolver, fTarget))
                                .build()
                        )
                        .response(response)
                        .build()
                )
                .build()
        );
    }

    @Nullable
    private IpResponse getGeolocation(@Nullable String ip) {
        if (ip == null) return null;

        String template = config().url();
        if (StringUtils.isEmpty(template)) return null;

        Map<String, String> fields = config().fields();
        String url = Strings.CS.replace(template, "<ip>", URLEncoder.encode(ip, StandardCharsets.UTF_8));

        HttpURLConnection connection = null;
        try {
            connection = webUtil.createConnection(url);

            try (Scanner scanner = new Scanner(connection.getInputStream(), StandardCharsets.UTF_8).useDelimiter("\\A")) {
                if (!scanner.hasNext()) return null;

                JsonNode root = objectMapper.readTree(scanner.next());
                if (root == null) return null;

                JsonNode statusNode = getNode(root, fields.get("status"));

                boolean success = statusNode == null
                        || statusNode.asBoolean(false)
                        || "success".equalsIgnoreCase(statusNode.asString(""));

                return new IpResponse(
                        success ? "success" : "fail",
                        getText(root, fields.get("country")),
                        getText(root, fields.get("region_name")),
                        getText(root, fields.get("city")),
                        getText(root, fields.get("timezone")),
                        getInteger(root, fields.get("offset")),
                        getBoolean(root, fields.get("mobile")),
                        getBoolean(root, fields.get("proxy")),
                        getBoolean(root, fields.get("hosting")),
                        getText(root, fields.get("query"))
                );
            }
        } catch (Exception _) {
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private @Nullable JsonNode getNode(@NonNull JsonNode root, @Nullable String path) {
        if (StringUtils.isEmpty(path)) return null;

        JsonNode current = root;
        for (String part : path.split("\\.")) {
            current = current.path(part);
        }

        return current.isMissingNode() || current.isNull() ? null : current;
    }

    private @NonNull String getText(@NonNull JsonNode root, @Nullable String path) {
        JsonNode node = getNode(root, path);
        return node == null ? StringUtils.EMPTY : StringUtils.defaultString(node.asString(StringUtils.EMPTY));
    }

    private boolean getBoolean(@NonNull JsonNode root, @Nullable String path) {
        JsonNode node = getNode(root, path);
        return node != null && node.asBoolean(false);
    }

    private int getInteger(@NonNull JsonNode root, @Nullable String path) {
        JsonNode node = getNode(root, path);
        return node == null ? 0 : node.asInt(0);
    }

    private long getUserCurrentTime(IpResponse response) {
        try {
            if (response.offset() != null) {
                int offsetSeconds = response.offset();
                return Instant.now()
                        .atZone(ZoneId.of("UTC"))
                        .withZoneSameLocal(ZoneId.systemDefault())
                        .plusSeconds(offsetSeconds)
                        .toInstant()
                        .toEpochMilli();
            }
        } catch (Exception e) {
            fLogger.warning(e);
        }

        return Instant.now().toEpochMilli();
    }

    @Override
    public ModuleName name() {
        return ModuleName.COMMAND_GEOLOCATE;
    }

    @Override
    public Command.Geolocate config() {
        return fileFacade.command().geolocate();
    }

    @Override
    public Permission.Command.Geolocate permission() {
        return fileFacade.permission().command().geolocate();
    }

    @Override
    public Localization.Command.Geolocate localization(FPlayer fPlayer) {
        return fileFacade.localization(socialService.getSetting(fPlayer, SettingText.LOCALE)).command().geolocate();
    }

}