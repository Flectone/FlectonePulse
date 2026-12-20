package net.flectone.pulse.module.message.tab.playerlist.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoRemove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import net.flectone.pulse.PacketEventsTestFixture;
import net.flectone.pulse.module.message.tab.playerlist.MinecraftPlayerlistnameModule;
import net.flectone.pulse.service.PlayerSwitchService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("MinecraftPacketPlayerlistnameListener")
class MinecraftPacketPlayerlistnameListenerTest {

    private MinecraftPlayerlistnameModule module;
    private PlayerSwitchService switchService;
    private MinecraftPacketPlayerlistnameListener listener;
    private UUID receiver;

    @BeforeAll
    static void installPacketEvents() {
        PacketEventsTestFixture.ensureInstalled();
    }

    @BeforeEach
    void setUp() {
        this.module = mock(MinecraftPlayerlistnameModule.class);
        this.switchService = mock(PlayerSwitchService.class);
        this.listener = new MinecraftPacketPlayerlistnameListener(module, switchService);
        this.receiver = UUID.randomUUID();
    }

    @Nested
    @DisplayName("PLAYER_INFO_REMOVE handling")
    class PlayerInfoRemoveSpec {

        @Test
        @DisplayName("should cancel removal in proxy mode when all targets are switching servers")
        void shouldCancelRemoveInProxyModeWhenAllTargetsAreSwitching() {
            // given
            UUID switchingA = UUID.randomUUID();
            UUID switchingB = UUID.randomUUID();
            given(module.isProxyMode()).willReturn(true);
            given(switchService.isSwitching(switchingA)).willReturn(true);
            given(switchService.isSwitching(switchingB)).willReturn(true);
            PacketSendEvent event = sendEvent(
                    PacketType.Play.Server.PLAYER_INFO_REMOVE,
                    encodeRemove(List.of(switchingA, switchingB))
            );

            // when
            listener.onPacketSend(event);

            // then
            assertTrue(event.isCancelled());
            then(module).should(never()).forgetEntry(any(), any());
        }

        @Test
        @DisplayName("should filter switching players out of mixed removal and re-encode remaining IDs")
        void shouldFilterSwitchingPlayersFromMixedRemoveAndMarkForReEncode() {
            // given
            UUID switchingPlayer = UUID.randomUUID();
            UUID disconnectedPlayer = UUID.randomUUID();
            given(module.isProxyMode()).willReturn(true);
            given(switchService.isSwitching(switchingPlayer)).willReturn(true);
            given(switchService.isSwitching(disconnectedPlayer)).willReturn(false);
            PacketSendEvent event = sendEvent(
                    PacketType.Play.Server.PLAYER_INFO_REMOVE,
                    encodeRemove(List.of(switchingPlayer, disconnectedPlayer))
            );

            // when
            listener.onPacketSend(event);

            // then
            assertFalse(event.isCancelled());
            assertTrue(event.needsReEncode());
            then(module).should().forgetEntry(receiver, disconnectedPlayer);
            then(module).should(never()).forgetEntry(receiver, switchingPlayer);

            WrapperPlayServerPlayerInfoRemove reEncoded = (WrapperPlayServerPlayerInfoRemove) event.getLastUsedWrapper();
            assertEquals(List.of(disconnectedPlayer), reEncoded.getProfileIds());
        }

        @Test
        @DisplayName("should never cancel removal outside proxy mode and forget all entries")
        void shouldNeverCancelRemoveOutsideProxyModeAndForgetAllEntries() {
            // given
            UUID target = UUID.randomUUID();
            given(module.isProxyMode()).willReturn(false);
            given(switchService.isSwitching(target)).willReturn(true);
            PacketSendEvent event = sendEvent(
                    PacketType.Play.Server.PLAYER_INFO_REMOVE,
                    encodeRemove(List.of(target))
            );

            // when
            listener.onPacketSend(event);

            // then
            assertFalse(event.isCancelled());
            assertFalse(event.needsReEncode());
            then(module).should().forgetEntry(receiver, target);
        }

        @Test
        @DisplayName("should ignore packets when receiver UUID is null")
        void shouldIgnorePacketWhenReceiverUuidIsNull() {
            // given
            User anonymous = new User(null, ConnectionState.PLAY, ClientVersion.V_1_21_4, new UserProfile(null, "Anon"));
            PacketSendEvent event = new PacketSendEvent(
                    0, PacketType.Play.Server.PLAYER_INFO_REMOVE, ServerVersion.V_1_21_4,
                    null, anonymous, null, encodeRemove(List.of(UUID.randomUUID()))
            ) {};

            // when
            listener.onPacketSend(event);

            // then
            assertFalse(event.isCancelled());
            then(module).should(never()).forgetEntry(any(), any());
        }
    }

    @Nested
    @DisplayName("PLAYER_INFO_UPDATE handling")
    class PlayerInfoUpdateSpec {

        @Test
        @DisplayName("should forget entries on overwriting display name updates while ignoring latency-only updates")
        void shouldForgetEntriesOnOverwritingUpdateAndIgnoreLatencyOnlyUpdates() {
            // given
            UUID target = UUID.randomUUID();
            ByteBuf latencyBuf = encodeUpdate(
                    EnumSet.of(WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_LATENCY),
                    List.of(new WrapperPlayServerPlayerInfoUpdate.PlayerInfo(new UserProfile(target, "Target")))
            );
            ByteBuf displayBuf = encodeUpdate(
                    EnumSet.of(WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_DISPLAY_NAME),
                    List.of(new WrapperPlayServerPlayerInfoUpdate.PlayerInfo(new UserProfile(target, "Target")))
            );

            // when
            // UPDATE_LATENCY alone does not overwrite tab display name
            listener.onPacketSend(sendEvent(PacketType.Play.Server.PLAYER_INFO_UPDATE, latencyBuf));

            // then
            then(module).should(never()).forgetEntry(any(), any());

            // when
            // UPDATE_DISPLAY_NAME overwrites custom display name
            listener.onPacketSend(sendEvent(PacketType.Play.Server.PLAYER_INFO_UPDATE, displayBuf));

            // then
            then(module).should().forgetEntry(receiver, target);
        }
    }

    private PacketSendEvent sendEvent(PacketType.Play.Server type, ByteBuf payload) {
        User user = new User(null, ConnectionState.PLAY, ClientVersion.V_1_21_4, new UserProfile(receiver, "Viewer"));
        return new PacketSendEvent(0, type, ServerVersion.V_1_21_4, null, user, null, payload) {};
    }

    private static ByteBuf encodeRemove(List<UUID> uuids) {
        ByteBuf buf = Unpooled.buffer();
        WrapperPlayServerPlayerInfoRemove wrapper = new WrapperPlayServerPlayerInfoRemove(uuids);
        wrapper.setServerVersion(ServerVersion.V_1_21_4);
        wrapper.setBuffer(buf);
        wrapper.write();
        return buf;
    }

    private static ByteBuf encodeUpdate(EnumSet<WrapperPlayServerPlayerInfoUpdate.Action> actions,
                                        List<WrapperPlayServerPlayerInfoUpdate.PlayerInfo> entries) {
        ByteBuf buf = Unpooled.buffer();
        WrapperPlayServerPlayerInfoUpdate wrapper = new WrapperPlayServerPlayerInfoUpdate(actions, entries);
        wrapper.setServerVersion(ServerVersion.V_1_21_4);
        wrapper.setBuffer(buf);
        wrapper.write();
        return buf;
    }
}
