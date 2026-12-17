package net.flectone.pulse.module.integration.discord;

import com.alessiodp.libby.Library;
import com.alessiodp.libby.relocation.Relocation;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.BuildConfig;
import net.flectone.pulse.config.Integration;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.config.Permission;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FEntity;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.IntegrationMessageFormat;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.module.integration.FIntegration;
import net.flectone.pulse.module.integration.discord.listener.DiscordPulseListener;
import net.flectone.pulse.module.integration.discord.sender.DiscordSender;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.formatter.IntegrationFormatter;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.resolver.LibraryResolver;
import net.flectone.pulse.resolver.ReflectionResolver;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.service.SocialService;
import net.flectone.pulse.util.LazyInstance;
import org.jspecify.annotations.NonNull;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class DiscordModuleImpl implements DiscordModule {

    private final FileFacade fileFacade;
    private final ReflectionResolver reflectionResolver;
    private final ModuleController moduleController;
    private final IntegrationFormatter integrationFormatter;
    private final ListenerRegistry listenerRegistry;
    private final TaskScheduler taskScheduler;
    private final SocialService socialService;
    private final LazyInstance<DiscordIntegration> discordIntegration;
    private final LazyInstance<DiscordSender> discordSender;

    @SuppressWarnings("java:S3077")
    private volatile CompletableFuture<Void> hookFuture = CompletableFuture.completedFuture(null);

    @Override
    public void onEnable() {
        reflectionResolver.hasClassOrElse("discord4j.core.DiscordClient", this::loadLibraries);

        DiscordIntegration integration = discordIntegration.get();
        long taskId = integration.requestHook();

        hookFuture = taskScheduler.runAsync(name(), () -> integration.hook(taskId))
                .future()
                .copy()
                .completeOnTimeout(null, FIntegration.HOOK_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);

        listenerRegistry.register(DiscordPulseListener.class);
    }

    @Override
    public void onDisable() {
        hookFuture = CompletableFuture.completedFuture(null);

        DiscordIntegration integration = discordIntegration.get();

        integration.cancelPendingHook();

        taskScheduler.runAsync(name(), integration::disconnect);
    }

    @Override
    public ModuleName name() {
        return ModuleName.INTEGRATION_DISCORD;
    }

    @Override
    public Integration.Discord config() {
        return fileFacade.integration().discord();
    }

    @Override
    public Permission.Integration.Discord permission() {
        return fileFacade.permission().integration().discord();
    }

    @Override
    public Localization.Integration.Discord localization(FPlayer fPlayer) {
        return fileFacade.localization(socialService.getSetting(fPlayer, SettingText.LOCALE)).integration().discord();
    }

    private void loadLibraries(LibraryResolver libraryResolver) {
        libraryResolver.loadLibrary(Library.builder()
                .groupId("com{}discord4j")
                .artifactId("discord4j-core")
                .version(BuildConfig.DISCORD4J_VERSION)
                .repository(BuildConfig.MAVEN_REPOSITORY)
                .resolveTransitiveDependencies(true)
                .relocate(Relocation.builder()
                        .pattern("io{}netty")
                        .relocatedPattern(BuildConfig.RELOCATED_PATTERN + ".discord.netty")
                        .build()
                )
                .relocate(Relocation.builder()
                        .pattern("com{}fasterxml")
                        .relocatedPattern(BuildConfig.RELOCATED_PATTERN + ".discord.fasterxml")
                        .build()
                )
                .relocate(Relocation.builder()
                        .pattern("com{}github{}benmanes{}caffeine")
                        .relocatedPattern(BuildConfig.RELOCATED_PATTERN + ".discord.caffeine")
                        .build()
                )
                .relocate(Relocation.builder()
                        .pattern("io{}micrometer")
                        .relocatedPattern(BuildConfig.RELOCATED_PATTERN + ".discord.micrometer")
                        .build()
                )
                .build()
        );
    }

    @Override
    public void sendMessage(@NonNull ModuleName moduleName, @NonNull MessageContext messageContext, @NonNull IntegrationMessageFormat integrationMessageFormat) {
        CompletableFuture<Void> hook = hookFuture;
        if (hook.isDone()) {
            sendHookedMessage(moduleName, messageContext, integrationMessageFormat);
            return;
        }

        hook.whenComplete((_, _) -> taskScheduler.runAsync(name(), () ->
                sendHookedMessage(moduleName, messageContext, integrationMessageFormat)
        ));
    }

    private void sendHookedMessage(@NonNull ModuleName moduleName, @NonNull MessageContext messageContext, @NonNull IntegrationMessageFormat integrationMessageFormat) {
        // skip empty message names
        List<String> messageNames = integrationFormatter.getExistedMessageNames(moduleName, integrationMessageFormat, config());
        if (messageNames.isEmpty()) return;

        // skip vanished player
        if (integrationFormatter.isVanished(messageContext)) return;

        FEntity sender = messageContext.sender();
        if (moduleController.isDisabledFor(this, sender)) return;

        // create formatter
        UnaryOperator<String> integrationFormat = integrationFormatter.createFormat(integrationMessageFormat, messageContext);

        // send to discord
        for (String specificMessageName : messageNames) {
            discordSender.get().sendMessage(sender, specificMessageName, integrationFormat);
        }
    }

}
