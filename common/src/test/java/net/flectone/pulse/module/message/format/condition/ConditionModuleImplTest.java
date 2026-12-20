package net.flectone.pulse.module.message.format.condition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

import java.util.LinkedHashMap;
import java.util.Map;
import net.flectone.pulse.checker.PermissionChecker;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.config.setting.PermissionSetting;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.value.MultilineString;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.service.SocialService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("ConditionModuleImpl")
class ConditionModuleImplTest {

    @Test
    @DisplayName("should evaluate NUMBER thresholds, STRING defaults, PERMISSION checks, and recursive nested conditions")
    void shouldEvaluateNumberStringPermissionAndRecursiveConditions() {
        // given
        FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
        PermissionChecker permissionChecker = mock(PermissionChecker.class);
        MessagePipeline messagePipeline = mock(MessagePipeline.class);
        SocialService socialService = mock(SocialService.class);

        given(socialService.getSetting(any(), any(SettingText.class))).willReturn("en_us");
        given(permissionChecker.check(any(), (PermissionSetting) isNull())).willReturn(true);
        given(fileFacade.permission().message().format().condition().values()).willReturn(Map.of());

        Map<String, Message.Format.Condition.Criteria> criteriaMap = new LinkedHashMap<>();
        criteriaMap.put("ping", new Message.Format.Condition.Criteria("%ping%", Message.Format.Condition.Criteria.Type.NUMBER));
        criteriaMap.put("world", new Message.Format.Condition.Criteria("%world%", Message.Format.Condition.Criteria.Type.STRING));
        criteriaMap.put("vip", new Message.Format.Condition.Criteria("group.vip", Message.Format.Condition.Criteria.Type.PERMISSION));
        criteriaMap.put("outer", new Message.Format.Condition.Criteria("group.vip", Message.Format.Condition.Criteria.Type.PERMISSION));
        given(fileFacade.message().format().condition()).willReturn(new Message.Format.Condition(true, criteriaMap));

        Map<String, Map<String, MultilineString>> locValues = new LinkedHashMap<>();
        locValues.put("ping", Map.of(
                "0", MultilineString.of("LOW"),
                "100", MultilineString.of("MED"),
                "300", MultilineString.of("HIGH"),
                "default", MultilineString.of("UNKNOWN")
        ));
        locValues.put("world", Map.of(
                "world_nether", MultilineString.of("Nether"),
                "default", MultilineString.of("Other")
        ));
        locValues.put("vip", Map.of(
                "true", MultilineString.of("[VIP]"),
                "false", MultilineString.of("[Player]")
        ));
        locValues.put("outer", Map.of(
                "true", MultilineString.of("Rank=<condition:'vip'>"),
                "default", MultilineString.of("None")
        ));
        given(fileFacade.localization("en_us").message().format().condition()).willReturn(new Localization.Message.Format.Condition(locValues));

        ConditionModuleImpl module = new ConditionModuleImpl(
                fileFacade, mock(ModuleController.class), mock(ListenerRegistry.class),
                permissionChecker, messagePipeline, socialService
        );
        FPlayer player = mock(FPlayer.class);

        // when & then
        // NUMBER thresholds and fallback
        given(messagePipeline.buildPlain(any())).willReturn("150");
        assertEquals("MED", module.getConditionValue("ping", player));

        given(messagePipeline.buildPlain(any())).willReturn("300");
        assertEquals("HIGH", module.getConditionValue("ping", player));

        given(messagePipeline.buildPlain(any())).willReturn("-5");
        assertEquals("UNKNOWN", module.getConditionValue("ping", player));

        given(messagePipeline.buildPlain(any())).willReturn("not_a_number");
        assertEquals("UNKNOWN", module.getConditionValue("ping", player));

        // when & then
        // STRING case-insensitivity and fallback
        given(messagePipeline.buildPlain(any())).willReturn("WORLD_NETHER");
        assertEquals("Nether", module.getConditionValue("world", player));

        given(messagePipeline.buildPlain(any())).willReturn("world_the_end");
        assertEquals("Other", module.getConditionValue("world", player));

        // when & then
        // PERMISSION + recursive nested condition + missing key
        given(permissionChecker.check(player, "group.vip")).willReturn(true);
        assertEquals("Prefix Rank=[VIP] ", module.replaceCondition("Prefix <condition:outer> <condition:missing>", player));
        assertNull(module.getConditionValue("missing", player));
    }
}
