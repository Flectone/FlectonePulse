package net.flectone.pulse.platform.filter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.util.UUID;
import java.util.function.Predicate;
import net.flectone.pulse.checker.PermissionChecker;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.value.Range;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.service.SocialService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("RangeFilterImpl")
class RangeFilterImplTest {

    @Test
    @DisplayName("should enforce player, block radius, different world, ignore, console, world, and permission scopes")
    void shouldEnforceAllRangeScopesAndBypassRules() {
        // given
        SocialService socialService = mock(SocialService.class);
        PlatformPlayerAdapter adapter = mock(PlatformPlayerAdapter.class);
        PermissionChecker permissions = mock(PermissionChecker.class);
        RangeFilterImpl rangeFilter = new RangeFilterImpl(socialService, adapter, permissions);

        FPlayer sender = mockPlayer("Alice", false, false);
        FPlayer receiver = mockPlayer("Bob", false, false);
        FPlayer console = mockPlayer("Console", false, true);

        // when & then
        // PLAYER scope matches only sender
        Predicate<FPlayer> playerOnly = rangeFilter.createFilter(sender, Range.get(Range.Type.PLAYER), ModuleName.MESSAGE_CHAT);
        assertTrue(playerOnly.test(sender));
        assertFalse(playerOnly.test(receiver));

        // when & then
        // BLOCKS scope enforces exact radius and rejects -1.0 (different world)
        Predicate<FPlayer> blocks50 = rangeFilter.createFilter(sender, Range.get(50), ModuleName.MESSAGE_CHAT);
        given(adapter.distance(sender, receiver)).willReturn(50.0);
        assertTrue(blocks50.test(receiver));
        given(adapter.distance(sender, receiver)).willReturn(50.01);
        assertFalse(blocks50.test(receiver));
        given(adapter.distance(sender, receiver)).willReturn(-1.0);
        assertFalse(blocks50.test(receiver));

        // when & then
        // ignore blocks player receiver while console always passes
        given(socialService.isIgnored(receiver, sender)).willReturn(true);
        given(adapter.distance(sender, receiver)).willReturn(5.0);
        assertFalse(blocks50.test(receiver));
        assertTrue(blocks50.test(console));
        given(socialService.isIgnored(receiver, sender)).willReturn(false);

        // when & then
        // WORLD_NAME checks permission node and falls back cleanly on empty world name
        Predicate<FPlayer> worldName = rangeFilter.createFilter(sender, Range.get(Range.Type.WORLD_NAME), ModuleName.MESSAGE_CHAT);
        given(adapter.getWorldName(sender)).willReturn("world_nether");
        given(permissions.check(receiver, "flectonepulse.world.name.world_nether")).willReturn(true);
        assertTrue(worldName.test(receiver));
        given(adapter.getWorldName(sender)).willReturn("");
        assertTrue(worldName.test(receiver));

        // when & then
        // custom permission node vs default module permission node
        Predicate<FPlayer> customPerm = rangeFilter.createFilter(sender, Range.fromJson("custom.vip.chat"), ModuleName.MESSAGE_CHAT);
        given(permissions.check(receiver, "custom.vip.chat")).willReturn(true);
        assertTrue(customPerm.test(receiver));

        Predicate<FPlayer> defaultPerm = rangeFilter.createFilter(sender, Range.get(Range.Type.PERMISSION), ModuleName.MESSAGE_CHAT);
        given(permissions.check(receiver, "flectonepulse.permission.message_chat")).willReturn(false);
        assertFalse(defaultPerm.test(receiver));
    }

    private static FPlayer mockPlayer(String name, boolean unknown, boolean console) {
        FPlayer player = mock(FPlayer.class);
        given(player.name()).willReturn(name);
        given(player.uuid()).willReturn(UUID.nameUUIDFromBytes(name.getBytes()));
        given(player.isUnknown()).willReturn(unknown);
        given(player.isConsole()).willReturn(console);
        return player;
    }
}
