package net.flectone.pulse.module.message.format.fading;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

import java.util.function.BiFunction;
import net.flectone.pulse.checker.PermissionChecker;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.config.Permission;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.model.event.message.context.StringMessageContext;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.service.SocialService;
import net.flectone.pulse.util.random.RandomGenerator;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.Context;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.ArgumentQueue;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("FadingModuleImpl")
class FadingModuleImplTest {

    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();

    @Test
    @DisplayName("should garble text by distance, preserve spaces, handle cross-world and degenerate bounds, and respect bypass")
    void shouldGarbleByDistanceHandleCrossWorldAndRespectBypass() {
        // given
        FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
        SocialService socialService = mock(SocialService.class);
        PermissionChecker permissionChecker = mock(PermissionChecker.class);
        RandomGenerator randomGenerator = mock(RandomGenerator.class);
        PlatformPlayerAdapter playerAdapter = mock(PlatformPlayerAdapter.class);
        Permission.PermissionEntry bypassSend = mock(Permission.PermissionEntry.class);
        Permission.PermissionEntry bypassView = mock(Permission.PermissionEntry.class);

        given(socialService.getSetting(any(), any(SettingText.class))).willReturn("en_us");
        given(fileFacade.localization("en_us").message().format().fading()).willReturn(new Localization.Message.Format.Fading("*"));
        given(fileFacade.message().format().fading()).willReturn(new Message.Format.Fading(true, true, 10.0, 20.0));
        given(fileFacade.permission().message().format().fading().bypassSend()).willReturn(bypassSend);
        given(fileFacade.permission().message().format().fading().bypassView()).willReturn(bypassView);

        FadingModuleImpl module = new FadingModuleImpl(
                fileFacade, socialService, mock(ModuleController.class), mockPipeline(),
                permissionChecker, randomGenerator, playerAdapter, mock(ListenerRegistry.class)
        );
        FPlayer sender = mock(FPlayer.class);
        FPlayer receiver = mock(FPlayer.class);
        MessageContext base = MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(sender)
                .receiver(receiver)
                .message("<fading>")
                .build();
        StringMessageContext ctx = StringMessageContext.builder()
                .base(base)
                .string("hi there")
                .build();

        // when & then
        // within minDistance stays clear
        given(playerAdapter.distance(sender, receiver)).willReturn(5.0);
        assertEquals("hi there", render(module.addTag(ctx), "<fading>"));

        // when & then
        // different world (-1.0) with hideDifferentWorld=true garbles text while preserving spaces
        given(playerAdapter.distance(sender, receiver)).willReturn(-1.0);
        given(randomGenerator.nextDouble()).willReturn(0.5);
        assertEquals("** *****", render(module.addTag(ctx), "<fading>"));

        // when & then
        // halfway ratio 0.5 (0.49 garbles, 0.50 preserves)
        given(playerAdapter.distance(sender, receiver)).willReturn(15.0);
        given(randomGenerator.nextDouble()).willReturn(0.49);
        assertEquals("** *****", render(module.addTag(ctx), "<fading>"));

        given(randomGenerator.nextDouble()).willReturn(0.50);
        assertEquals("hi there", render(module.addTag(ctx), "<fading>"));

        // when & then
        // degenerate maxDistance <= minDistance avoids division by zero
        given(fileFacade.message().format().fading()).willReturn(new Message.Format.Fading(true, false, 10.0, 10.0));
        given(playerAdapter.distance(sender, receiver)).willReturn(12.0);
        given(randomGenerator.nextDouble()).willReturn(0.0);
        assertEquals("** *****", render(module.addTag(ctx), "<fading>"));

        // when & then
        // bypassView restores full text
        given(permissionChecker.check(receiver, bypassView)).willReturn(true);
        assertEquals("hi there", render(module.addTag(ctx), "<fading>"));
    }

    @SuppressWarnings("unchecked")
    private MessagePipeline mockPipeline() {
        MessagePipeline pipeline = mock(MessagePipeline.class);
        given(pipeline.resolver(anyString(), any(BiFunction.class))).willAnswer(inv ->
                TagResolver.resolver((String) inv.getArgument(0), (BiFunction<ArgumentQueue, Context, Tag>) inv.getArgument(1))
        );
        given(pipeline.messageComponent(any(), any(), anyString())).willAnswer(inv -> Component.text((String) inv.getArgument(2)));
        return pipeline;
    }

    private String render(MessageContext ctx, String template) {
        return plain.serialize(miniMessage.deserialize(template, ctx.tagResolver()));
    }
}
