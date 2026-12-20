package net.flectone.pulse.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

import com.google.gson.Gson;
import java.util.Map;
import java.util.UUID;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.value.Moderation;
import net.flectone.pulse.module.ModuleSimple;
import net.flectone.pulse.module.integration.IntegrationModule;
import net.flectone.pulse.persistence.repository.ModerationRepository;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.platform.sender.ProxySender;
import net.flectone.pulse.util.LazyInstance;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("ModerationServiceImpl")
class ModerationServiceImplTest {

    @Test
    @DisplayName("should prune expired violations, restrict at limit, and isolate per-player invalidation")
    void shouldTrackViolationsPruneExpiredAndIsolateInvalidation() {
        // given
        ModerationServiceImpl service = createModerationService(
                mock(ModerationRepository.class), mock(FileFacade.class, RETURNS_DEEP_STUBS),
                mock(ProxySender.class), mock(PlatformPlayerAdapter.class), mock(IntegrationModule.class)
        );
        ModuleSimple caps = mock(ModuleSimple.class);
        given(caps.name()).willReturn(ModuleName.MESSAGE_FORMAT_MODERATION_CAPS);
        Message.Format.Moderation.Caps setting = new Message.Format.Moderation.Caps(true, 2, 1200L, 0.7);
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        long now = System.currentTimeMillis();

        // when
        // expired violation added
        service.addViolation(new ModerationService.ViolationKey(alice, caps.name()), now - 10_000L);

        // then
        // expired violation ignored and pruned
        assertFalse(service.isViolationRestricted(alice, caps, setting));
        assertNull(service.getFirstViolationTimestamp(alice, caps));

        // when
        // 1st active violation added (below limit 2)
        long firstActive = now + 60_000L;
        service.addViolation(new ModerationService.ViolationKey(alice, caps.name()), firstActive);

        // then
        assertFalse(service.isViolationRestricted(alice, caps, setting));
        assertEquals(firstActive, service.getFirstViolationTimestamp(alice, caps));

        // when
        // 2nd active violation reaches limit and bob gets independent violation
        service.addViolation(new ModerationService.ViolationKey(alice, caps.name()), now + 70_000L);
        service.addViolation(new ModerationService.ViolationKey(bob, caps.name()), now + 60_000L);

        // then
        assertTrue(service.isViolationRestricted(alice, caps, setting));

        // when
        // invalidate Alice only, then invalidate all
        service.invalidate(alice);

        // then
        assertFalse(service.isViolationRestricted(alice, caps, setting));
        assertNotNull(service.getFirstViolationTimestamp(bob, caps));

        service.invalidate();
        assertNull(service.getFirstViolationTimestamp(bob, caps));
    }

    @Test
    @DisplayName("should enforce duration limits by group weight and allow permanent only with -1 limit or console")
    void shouldEnforceDurationLimitsByGroupWeight() {
        // given
        IntegrationModule integration = mock(IntegrationModule.class);
        ModerationServiceImpl service = createModerationService(
                mock(ModerationRepository.class), mock(FileFacade.class, RETURNS_DEEP_STUBS),
                mock(ProxySender.class), mock(PlatformPlayerAdapter.class), integration
        );
        FPlayer console = mock(FPlayer.class);
        given(console.isConsole()).willReturn(true);
        FPlayer mod = mock(FPlayer.class);
        given(mod.isConsole()).willReturn(false);

        Map<Integer, Long> limits = Map.of(
                10, 3_600_000L,
                50, 86_400_000L,
                100, -1L
        );

        // when & then
        // zero/negative non-permanent always denied and console permanent allowed
        assertFalse(service.isAllowedTime(console, 0L, limits));
        assertFalse(service.isAllowedTime(console, -500L, limits));
        assertTrue(service.isAllowedTime(console, -1L, limits));
        assertTrue(service.isAllowedTime(mod, 10_000L, Map.of()));

        // when & then
        // helper weight 10
        given(integration.getGroupWeight(mod)).willReturn(10);
        assertTrue(service.isAllowedTime(mod, 3_600_000L, limits));
        assertFalse(service.isAllowedTime(mod, 3_600_001L, limits));
        assertFalse(service.isAllowedTime(mod, -1L, limits));

        // when & then
        // moderator weight 60 inherits weight 50 limit
        given(integration.getGroupWeight(mod)).willReturn(60);
        assertTrue(service.isAllowedTime(mod, 86_400_000L, limits));
        assertFalse(service.isAllowedTime(mod, -1L, limits));

        // when & then
        // admin weight 100 grants permanent and unlimited durations
        given(integration.getGroupWeight(mod)).willReturn(100);
        assertTrue(service.isAllowedTime(mod, -1L, limits));
        assertTrue(service.isAllowedTime(mod, Long.MAX_VALUE, limits));

        // when & then
        // unranked weight 5 denied
        given(integration.getGroupWeight(mod)).willReturn(5);
        assertFalse(service.isAllowedTime(mod, 1_000L, limits));
    }

    @Test
    @DisplayName("should compare hierarchy with console > operator > strict group weight precedence")
    void shouldCompareHierarchyWithConsoleAndOperatorPrecedence() {
        // given
        PlatformPlayerAdapter adapter = mock(PlatformPlayerAdapter.class);
        IntegrationModule integration = mock(IntegrationModule.class);
        ModerationServiceImpl service = createModerationService(
                mock(ModerationRepository.class), mock(FileFacade.class, RETURNS_DEEP_STUBS),
                mock(ProxySender.class), adapter, integration
        );
        FPlayer console = mock(FPlayer.class);
        given(console.isConsole()).willReturn(true);
        FPlayer op = mock(FPlayer.class);
        FPlayer helper = mock(FPlayer.class);
        FPlayer otherHelper = mock(FPlayer.class);

        given(adapter.isOperator(op)).willReturn(true);
        given(adapter.isOperator(helper)).willReturn(false);
        given(adapter.isOperator(otherHelper)).willReturn(false);

        // when & then
        // console and op precedence
        assertTrue(service.hasHigherGroupThan(console, op));
        assertTrue(service.hasHigherGroupThan(op, helper));
        assertFalse(service.hasHigherGroupThan(helper, op));

        // when & then
        // equal op status compares strict > on group weight
        given(integration.getGroupWeight(helper)).willReturn(50);
        given(integration.getGroupWeight(otherHelper)).willReturn(50);
        assertFalse(service.hasHigherGroupThan(helper, otherHelper));

        given(integration.getGroupWeight(helper)).willReturn(51);
        assertTrue(service.hasHigherGroupThan(helper, otherHelper));
    }

    @Test
    @DisplayName("should save mapped unmoderation record and reject unremovable types")
    void shouldMapUnmoderationTypesAndRejectUnremovableTypes() {
        // given
        ModerationRepository repo = mock(ModerationRepository.class);
        FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
        given(fileFacade.config().server()).willReturn("lobby");

        ModerationServiceImpl service = createModerationService(
                repo, fileFacade, mock(ProxySender.class), mock(PlatformPlayerAdapter.class), mock(IntegrationModule.class)
        );
        FPlayer mod = mock(FPlayer.class);
        given(mod.id()).willReturn(1);
        FPlayer target = mock(FPlayer.class);
        given(target.id()).willReturn(2);
        given(target.uuid()).willReturn(UUID.randomUUID());

        // when
        service.remove(mod, target, Moderation.Type.MUTE, -1, "forgiven");

        // then
        then(repo).should().save(eq(target), anyLong(), eq(-1L), eq("forgiven"), eq(1), eq(Moderation.Type.UNMUTE), any());
        assertThrows(IllegalArgumentException.class, () -> service.remove(mod, target, Moderation.Type.KICK, -1, "nope"));
    }

    @SuppressWarnings("unchecked")
    private static ModerationServiceImpl createModerationService(ModerationRepository repo,
                                                                 FileFacade fileFacade,
                                                                 ProxySender proxySender,
                                                                 PlatformPlayerAdapter adapter,
                                                                 IntegrationModule integration) {
        LazyInstance<IntegrationModule> lazyIntegration = mock(LazyInstance.class);
        given(lazyIntegration.get()).willReturn(integration);
        return new ModerationServiceImpl(repo, fileFacade, proxySender, adapter, new Gson(), lazyIntegration);
    }
}
