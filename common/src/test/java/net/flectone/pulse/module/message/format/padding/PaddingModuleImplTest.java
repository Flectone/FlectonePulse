package net.flectone.pulse.module.message.format.padding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

import java.util.Map;
import java.util.function.BiFunction;
import net.flectone.pulse.checker.PermissionChecker;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.config.setting.PermissionSetting;
import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.module.ModuleSimple;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.service.SocialService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.Context;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.ArgumentQueue;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("PaddingModuleImpl")
class PaddingModuleImplTest {

    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();

    @ParameterizedTest
    @CsvSource({
            "LEFT, 3, '   hi'",
            "RIGHT, 3, 'hi   '",
            "CENTER, 3, '  hi '",
            "CENTER_LEFT, 3, '  hi '",
            "CENTER_RIGHT, 3, ' hi  '",
            "CENTER, 4, '  hi  '",
            "LEFT, 100, '     hi'"
    })
    @DisplayName("should distribute odd, even, and max-clamped padding across all alignment types")
    void shouldDistributePaddingAcrossAlignmentTypes(String type, int length, String expected) {
        // given
        FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
        ModuleController moduleController = mock(ModuleController.class);
        PermissionChecker permissionChecker = mock(PermissionChecker.class);

        given(moduleController.isEnable(any(ModuleSimple.class))).willReturn(true);
        given(permissionChecker.check(any(), any(PermissionSetting.class))).willReturn(true);
        given(permissionChecker.check(any(), (PermissionSetting) isNull())).willReturn(true);
        given(fileFacade.message().format().padding()).willReturn(new Message.Format.Padding(true, 5, Map.of()));
        given(fileFacade.permission().message().format().padding().values()).willReturn(Map.of());

        PaddingModuleImpl module = new PaddingModuleImpl(
                fileFacade, mock(ListenerRegistry.class), moduleController,
                mock(SocialService.class), mockPipeline(), permissionChecker
        );
        FPlayer player = mock(FPlayer.class);
        MessageContext ctx = baseContext(player).addFlag(MessageFlag.PADDING_MODULE, true);

        // when
        String rendered = render(module.addTag(ctx), "<padding:" + type + ":" + length + ":hi>");

        // then
        assertEquals(expected, rendered);
    }

    @Test
    @DisplayName("should clamp negative length while keeping delimiters and bypass padding when flag is false")
    void shouldClampNegativeLengthAndRespectDisabledFlag() {
        // given
        FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
        ModuleController moduleController = mock(ModuleController.class);
        PermissionChecker permissionChecker = mock(PermissionChecker.class);

        given(moduleController.isEnable(any(ModuleSimple.class))).willReturn(true);
        given(permissionChecker.check(any(), (PermissionSetting) isNull())).willReturn(true);
        given(fileFacade.message().format().padding()).willReturn(new Message.Format.Padding(true, 10, Map.of()));
        given(fileFacade.permission().message().format().padding().values()).willReturn(Map.of());

        PaddingModuleImpl module = new PaddingModuleImpl(
                fileFacade, mock(ListenerRegistry.class), moduleController,
                mock(SocialService.class), mockPipeline(), permissionChecker
        );
        FPlayer player = mock(FPlayer.class);
        MessageContext enabled = baseContext(player).addFlag(MessageFlag.PADDING_MODULE, true);
        MessageContext disabledFlag = baseContext(player).addFlag(MessageFlag.PADDING_MODULE, false);

        // when
        String negativeClamped = render(module.addTag(enabled), "<padding:-5:hi:[:]>");
        String bypassed = render(module.addTag(disabledFlag), "<padding:4:hi:[:]>");

        // then
        assertEquals("[hi]", negativeClamped);
        assertEquals("hi", bypassed);
    }

    @SuppressWarnings("unchecked")
    private MessagePipeline mockPipeline() {
        MessagePipeline pipeline = mock(MessagePipeline.class);
        given(pipeline.resolver(anyString(), any(BiFunction.class))).willAnswer(inv ->
                TagResolver.resolver((String) inv.getArgument(0), (BiFunction<ArgumentQueue, Context, Tag>) inv.getArgument(1))
        );
        given(pipeline.messageComponent(any(), any(), anyString())).willAnswer(inv -> Component.text((String) inv.getArgument(2)));
        given(pipeline.build(any(MessageContext.class))).willAnswer(inv -> {
            MessageContext ctx = inv.getArgument(0);
            return miniMessage.deserialize(ctx.message(), ctx.tagResolver());
        });
        return pipeline;
    }

    private String render(MessageContext ctx, String template) {
        return plain.serialize(miniMessage.deserialize(template, ctx.tagResolver()));
    }

    private static MessageContext baseContext(FPlayer player) {
        return MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(player)
                .receiver(player)
                .message("")
                .build();
    }
}
