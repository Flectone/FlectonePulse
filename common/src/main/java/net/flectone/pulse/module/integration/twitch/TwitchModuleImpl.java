package net.flectone.pulse.module.integration.twitch;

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
import net.flectone.pulse.module.integration.twitch.listener.TwitchPulseListener;
import net.flectone.pulse.module.integration.twitch.sender.TwitchSender;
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
public class TwitchModuleImpl implements TwitchModule {

    private final FileFacade fileFacade;
    private final ReflectionResolver reflectionResolver;
    private final ModuleController moduleController;
    private final IntegrationFormatter integrationFormatter;
    private final ListenerRegistry listenerRegistry;
    private final TaskScheduler taskScheduler;
    private final SocialService socialService;
    private final LazyInstance<TwitchIntegration> twitchIntegration;
    private final LazyInstance<TwitchSender> twitchSender;

    @SuppressWarnings("java:S3077")
    private volatile CompletableFuture<Void> hookFuture = CompletableFuture.completedFuture(null);

    @Override
    public void onEnable() {
        reflectionResolver.hasClassOrElse("com.github.twitch4j.TwitchClient", this::loadLibraries);

        TwitchIntegration integration = twitchIntegration.get();
        long taskId = integration.requestHook();

        hookFuture = taskScheduler.runAsync(name(), () -> integration.hook(taskId))
                .future()
                .copy()
                .completeOnTimeout(null, FIntegration.HOOK_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);

        listenerRegistry.register(TwitchPulseListener.class);
    }

    @Override
    public void onDisable() {
        hookFuture = CompletableFuture.completedFuture(null);

        TwitchIntegration integration = twitchIntegration.get();

        integration.cancelPendingHook();

        taskScheduler.runAsync(name(), integration::disconnect);
    }

    @Override
    public ModuleName name() {
        return ModuleName.INTEGRATION_TWITCH;
    }

    @Override
    public Integration.Twitch config() {
        return fileFacade.integration().twitch();
    }

    @Override
    public Permission.Integration.Twitch permission() {
        return fileFacade.permission().integration().twitch();
    }

    @Override
    public Localization.Integration.Twitch localization(FPlayer fPlayer) {
        return fileFacade.localization(socialService.getSetting(fPlayer, SettingText.LOCALE)).integration().twitch();
    }

    @Override
    public void sendMessage(@NonNull ModuleName moduleName, @NonNull MessageContext messageContext, @NonNull IntegrationMessageFormat integrationMessageFormat) {
        CompletableFuture<Void> hook = hookFuture;
        if (hook.isDone()) {
            sendHookedMessage(moduleName, messageContext, integrationMessageFormat);
            return;
        }

        hook.whenComplete((_, _) -> taskScheduler.runAsync(ModuleName.INTEGRATION_TWITCH, () ->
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

        // send to twitch
        for (String specificMessageName : messageNames) {
            twitchSender.get().sendMessage(sender, specificMessageName, integrationFormat);
        }
    }

    private void loadLibraries(LibraryResolver libraryResolver) {
        libraryResolver.loadLibrary(Library.builder()
                .groupId("com{}github{}twitch4j")
                .artifactId("twitch4j")
                .version(BuildConfig.TWITCH4J_VERSION)
                .repository(BuildConfig.MAVEN_REPOSITORY)
                .resolveTransitiveDependencies(true)
                .excludeTransitiveDependency("com{}squareup{}okhttp3", "logging-interceptor")
                .relocate(Relocation.builder()
                        .pattern("com{}fasterxml{}jackson")
                        .relocatedPattern(BuildConfig.RELOCATED_PATTERN + ".twitch.jackson")
                        .build()
                )
                .relocate(Relocation.builder()
                        .pattern("com{}github{}benmanes{}caffeine")
                        .relocatedPattern(BuildConfig.RELOCATED_PATTERN + ".twitch.caffeine")
                        .build()
                )
                .build()
        );
    }
}
