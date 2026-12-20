package net.flectone.pulse.e2e.platform;


import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.chat.ChatTypes;
import com.github.retrooper.packetevents.protocol.chat.message.ChatMessageLegacy;
import com.github.retrooper.packetevents.protocol.chat.message.ChatMessage_v1_16;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientClickWindow;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChatMessage;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerListHeaderAndFooter;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSystemChatMessage;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.ServerSpec;
import net.flectone.debugstick.junit.DebugStick;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.debugstick.minecraft.MinecraftVersion;
import net.flectone.debugstick.minecraft.inmemory.InMemoryMinecraftServer;
import net.flectone.debugstick.minecraft.inmemory.InMemoryPlayer;
import net.flectone.debugstick.minecraft.state.InventoryState;
import net.flectone.debugstick.minecraft.state.PluginMessageState;
import net.flectone.debugstick.minecraft.state.ScoreboardState;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.converter.ColorConverterImpl;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.model.inventory.MinecraftInventory;
import net.flectone.pulse.model.value.BossBar;
import net.flectone.pulse.model.value.HeadText;
import net.flectone.pulse.model.value.Range;
import net.flectone.pulse.model.value.Ticker;
import net.flectone.pulse.model.value.Times;
import net.flectone.pulse.model.value.Toast;
import net.flectone.pulse.module.ModuleSimple;
import net.flectone.pulse.module.integration.IntegrationModule;
import net.flectone.pulse.module.message.format.converter.LegacyMessageConverter;
import net.flectone.pulse.module.message.format.uniform.MinecraftUniformModule;
import net.flectone.pulse.module.message.format.uniform.listener.MinecraftUniformPacketListener;
import net.flectone.pulse.module.message.scoreboard.MinecraftScoreboardModule;
import net.flectone.pulse.module.message.tab.playerlist.MinecraftPlayerlistnameModule;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.platform.adapter.PlatformServerAdapter;
import net.flectone.pulse.platform.controller.MinecraftInventoryController;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.filter.RangeFilter;
import net.flectone.pulse.platform.provider.MinecraftPacketProvider;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.platform.registry.ProxyRegistry;
import net.flectone.pulse.platform.render.MinecraftActionBarRender;
import net.flectone.pulse.platform.render.MinecraftBossBarRender;
import net.flectone.pulse.platform.render.MinecraftBrandRender;
import net.flectone.pulse.platform.render.MinecraftHeadTextRender;
import net.flectone.pulse.platform.render.MinecraftListFooterRender;
import net.flectone.pulse.platform.render.MinecraftTitleRender;
import net.flectone.pulse.platform.render.MinecraftToastRender;
import net.flectone.pulse.platform.sender.MinecraftMessageSender;
import net.flectone.pulse.platform.sender.MinecraftPacketSender;
import net.flectone.pulse.scheduler.SchedulerRunnable;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.serializer.BrandPacketSerializer;
import net.flectone.pulse.serializer.ComponentSerializer;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.service.MinecraftSkinService;
import net.flectone.pulse.service.NearbyService;
import net.flectone.pulse.service.PlayerSwitchServiceImpl;
import net.flectone.pulse.service.SocialService;
import net.flectone.pulse.util.LazyInstance;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.object.PlayerHeadObjectContents;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

@Tag("in-memory")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("In-memory Minecraft protocol matrix (1.8.8 -> 26.4.1)")
class InMemoryProtocolMatrixTest {

    private DebugStick debugStick;

    @BeforeAll
    void setUpDebugStick() {
        this.debugStick = DebugStick.create();
    }

    @AfterAll
    void tearDownDebugStick() {
        if (debugStick != null) {
            debugStick.close();
        }
    }

    @Nested
    @DisplayName("Core packet renderers")
    class CoreRenderersSpec {

        @ParameterizedTest(name = "{0}")
        @EnumSource(
                value = ServerVersion.class,
                names = {
                        "V_1_8_8", "V_1_9_4", "V_1_12_2", "V_1_13_2", "V_1_14_4",
                        "V_1_16_5", "V_1_17_1", "V_1_19_2", "V_1_19_4", "V_1_20_4",
                        "V_1_21_4", "V_1_21_11", "V_26_4_1"
                }
        )
        @DisplayName("should encode and decode chat, actionbar, title, bossbar, brand, tab footer, and toast across all protocol eras")
        void shouldVerifyCorePacketRenderersAcrossAllProtocolEras(ServerVersion serverVersion) {
            try (InMemoryMinecraftServer server = startInMemory(debugStick, serverVersion)) {
                // given
                MinecraftClient client = (MinecraftClient) server.connectClient("ProtoAlice");
                InMemoryPlayer player = server.player("ProtoAlice");
                FPlayer fPlayer = fPlayer(1, "ProtoAlice", player.uniqueId());
                PacketBridgeFixture bridge = PacketBridgeFixture.create(server, serverVersion, Map.of(fPlayer.uuid(), player));
                TaskScheduler immediateScheduler = mock(TaskScheduler.class);

                MinecraftMessageSender messageSender = new MinecraftMessageSender(
                        bridge.packetSender, bridge.packetProvider, mock(IntegrationModule.class), mock(FLogger.class)
                );
                MinecraftActionBarRender actionBarRender = new MinecraftActionBarRender(
                        bridge.packetProvider, bridge.packetSender, immediateScheduler
                );
                MinecraftTitleRender titleRender = new MinecraftTitleRender(bridge.packetProvider);
                MinecraftBossBarRender bossBarRender = new MinecraftBossBarRender(
                        bridge.packetSender, bridge.packetProvider, immediateScheduler
                );
                ComponentSerializer componentSerializer = mock(ComponentSerializer.class);
                given(componentSerializer.toLegacy(any())).willAnswer(inv ->
                        LegacyComponentSerializer.legacySection().serialize(inv.getArgument(0))
                );
                MinecraftBrandRender brandRender = new MinecraftBrandRender(
                        bridge.packetSender, bridge.packetProvider, new BrandPacketSerializer(), componentSerializer
                );
                MinecraftListFooterRender footerRender = new MinecraftListFooterRender(bridge.packetSender);
                MinecraftToastRender toastRender = new MinecraftToastRender(bridge.packetProvider);

                // when & then
                // 1. Chat via ChatMessageLegacy (<1.16), ChatMessage_v1_16 (1.16-1.18), or SystemChatMessage (1.19+)
                long chatMark = client.mark();
                messageSender.sendMessage(fPlayer, Component.text("PulseChat_" + serverVersion.name()), false);
                client.expectChat()
                        .since(chatMark)
                        .containsPlain("PulseChat_" + serverVersion.name())
                        .within(Duration.ofSeconds(3));

                // when & then
                // 2. ActionBar across all 4 protocol branches (<1.16, 1.16, 1.17-1.18, 1.19+)
                long actionBarMark = client.mark();
                actionBarRender.render(fPlayer, Component.text("PulseActionBar_" + serverVersion.name()), 0);
                client.expectActionBar()
                        .since(actionBarMark)
                        .containsPlain("PulseActionBar_" + serverVersion.name())
                        .within(Duration.ofSeconds(3));

                // when & then
                // 3. Title via legacy TITLE (<1.17) or SET_TITLE_TIMES + SET_TITLE_TEXT + SET_TITLE_SUBTITLE (>=1.17)
                titleRender.render(
                        fPlayer,
                        Component.text("PulseTitle_" + serverVersion.name()),
                        Component.text("PulseSub_" + serverVersion.name()),
                        new Times(5, 20, 5)
                );
                client.titles().awaitTitleContaining("PulseTitle_" + serverVersion.name(), Duration.ofSeconds(3));

                // when & then
                // 4. BossBar skipped on <1.9 and sent via BOSS_BAR packet on >=1.9
                BossBar bossBar = new BossBar(
                        40L,
                        0.75f,
                        net.kyori.adventure.bossbar.BossBar.Overlay.PROGRESS,
                        net.kyori.adventure.bossbar.BossBar.Color.PURPLE
                );
                bossBarRender.render(fPlayer, Component.text("PulseBoss_" + serverVersion.name()), bossBar);
                if (serverVersion.isNewerThanOrEquals(ServerVersion.V_1_9)) {
                    client.bossBars().awaitBossBar(
                            bar -> bar.titlePlain().contains("PulseBoss_" + serverVersion.name()),
                            Duration.ofSeconds(3)
                    );
                } else {
                    assertTrue(client.bossBars().all().isEmpty(), "BossBar must not be sent on pre-1.9 servers");
                }

                // when & then
                // 5. Brand channel MC|Brand (<1.13) vs modern brand channel (>=1.13)
                brandRender.render(fPlayer, Component.text("FlectonePulseBrand"));
                String expectedBrandChannel = serverVersion.isNewerThanOrEquals(ServerVersion.V_1_13)
                        ? BrandPacketSerializer.MINECRAFT_BRAND
                        : "MC|Brand";
                PluginMessageState.PluginPayload brandPayload = client.pluginMessages().awaitMessage(
                        expectedBrandChannel, Duration.ofSeconds(3)
                );
                assertTrue(
                        brandPayload.dataAsUtf8().contains("FlectonePulseBrand"),
                        "Expected brand payload on channel " + expectedBrandChannel + ", got: " + brandPayload.dataAsUtf8()
                );

                // when & then
                // 6. Tab Header/Footer on all eras 1.8.8 -> 26.4.1
                footerRender.render(
                        fPlayer,
                        Component.text("Header_" + serverVersion.name()),
                        Component.text("Footer_" + serverVersion.name())
                );
                client.tabList().awaitHeaderFooter(
                        h -> h.contains("Header_" + serverVersion.name()),
                        f -> f.contains("Footer_" + serverVersion.name()),
                        Duration.ofSeconds(3)
                );

                // when & then
                // 7. Toast skipped on <1.12 and sent via UPDATE_ADVANCEMENTS on >=1.12
                toastRender.render(
                        fPlayer,
                        Component.text("Toast_" + serverVersion.name()),
                        Component.empty(),
                        new Toast("minecraft:diamond", Toast.Type.TASK)
                );
                if (serverVersion.isNewerThanOrEquals(ServerVersion.V_1_12)) {
                    client.toasts().awaitToast("Toast_" + serverVersion.name(), Duration.ofSeconds(3));
                } else {
                    assertTrue(client.toasts().all().isEmpty(), "Advancement toasts must not be sent on pre-1.12 servers");
                }
            }
        }
    }

    @Nested
    @DisplayName("HeadText bubble rendering")
    class HeadTextBubblesSpec {

        @ParameterizedTest(name = "{0}")
        @EnumSource(
                value = ServerVersion.class,
                names = {
                        "V_1_8_8", "V_1_9_4", "V_1_12_2", "V_1_14_4", "V_1_16_5",
                        "V_1_17_1", "V_1_19_2", "V_1_19_4", "V_1_20_4", "V_1_21_4", "V_26_4_1"
                }
        )
        @DisplayName("should skip pre-1.9, spawn legacy entities on 1.9-1.19.2, and mount TextDisplay passengers on 1.19.4+")
        void shouldRenderHeadTextBubblesAcrossLegacyAndModernEras(ServerVersion serverVersion) {
            try (InMemoryMinecraftServer server = startInMemory(debugStick, serverVersion)) {
                // given
                MinecraftClient alice = (MinecraftClient) server.connectClient("BubAlice");
                MinecraftClient bob = (MinecraftClient) server.connectClient("BubBob");
                InMemoryPlayer alicePlayer = server.player("BubAlice");
                InMemoryPlayer bobPlayer = server.player("BubBob");

                FPlayer fAlice = fPlayer(1, "BubAlice", alicePlayer.uniqueId());
                FPlayer fBob = fPlayer(2, "BubBob", bobPlayer.uniqueId());
                PacketBridgeFixture bridge = PacketBridgeFixture.create(
                        server, serverVersion, Map.of(fAlice.uuid(), alicePlayer, fBob.uuid(), bobPlayer)
                );

                PlatformPlayerAdapter playerAdapter = mock(PlatformPlayerAdapter.class);
                PlatformPlayerAdapter.Coordinates aliceCoords = new PlatformPlayerAdapter.Coordinates(0, 64, 0, 0f, 0f);
                PlatformPlayerAdapter.Coordinates bobCoords = new PlatformPlayerAdapter.Coordinates(4, 64, 0, 0f, 0f);
                given(playerAdapter.getCoordinates(fAlice.uuid())).willReturn(aliceCoords);
                given(playerAdapter.getCoordinates(fBob)).willReturn(bobCoords);
                given(playerAdapter.getCoordinates(fBob.uuid())).willReturn(bobCoords);
                given(playerAdapter.getWorldName(fAlice.uuid())).willReturn("world");
                given(playerAdapter.getWorldName(fBob)).willReturn("world");
                given(playerAdapter.getWorldName(fBob.uuid())).willReturn("world");
                given(playerAdapter.getEntityId(fAlice.uuid())).willReturn(alicePlayer.entityId());
                given(playerAdapter.getEntityId(fBob.uuid())).willReturn(bobPlayer.entityId());
                given(playerAdapter.getGamemode(fAlice.uuid())).willReturn("SURVIVAL");
                given(playerAdapter.getPassengers(fAlice.uuid())).willReturn(List.of());
                given(playerAdapter.isOnline(fAlice.uuid())).willReturn(true);
                given(playerAdapter.isOnline(fBob.uuid())).willReturn(true);

                AtomicInteger entityIds = new AtomicInteger(5000);
                PlatformServerAdapter serverAdapter = mock(PlatformServerAdapter.class);
                given(serverAdapter.generateEntityId()).willAnswer(inv -> entityIds.incrementAndGet());

                SocialService socialService = mock(SocialService.class);
                given(socialService.canSeeVanished(any(), any())).willReturn(true);
                given(socialService.isIgnored(any(), any())).willReturn(false);

                FPlayerService fPlayerService = mock(FPlayerService.class);
                given(fPlayerService.getFPlayer(fAlice.uuid())).willReturn(fAlice);
                given(fPlayerService.getFPlayer(fBob.uuid())).willReturn(fBob);

                ComponentSerializer componentSerializer = mock(ComponentSerializer.class);
                given(componentSerializer.toLegacy(any())).willAnswer(inv ->
                        LegacyComponentSerializer.legacySection().serialize(inv.getArgument(0))
                );

                MinecraftHeadTextRender headTextRender = new MinecraftHeadTextRender(
                        playerAdapter,
                        serverAdapter,
                        mock(TaskScheduler.class),
                        fPlayerService,
                        socialService,
                        bridge.packetProvider,
                        bridge.packetSender,
                        new ColorConverterImpl(mock(FLogger.class)),
                        componentSerializer,
                        mock(NearbyService.class)
                );

                HeadText headText = HeadText.builder()
                        .visibleToSelf(false)
                        .hideWhenSneaking(false)
                        .filterIgnores(true)
                        .movable(true)
                        .row(0)
                        .maxCount(3)
                        .distance(32.0)
                        .lifeTime(100L)
                        .modern(HeadText.Modern.builder()
                                .enable(true)
                                .hasShadow(true)
                                .seeThrough(false)
                                .disableSeeThroughWhenSneaking(false)
                                .background("#40000000")
                                .animationTime(2)
                                .offsetX(0f)
                                .offsetY(0.2f)
                                .offsetZ(0f)
                                .scale(1.0f)
                                .scaleWithPlayer(false)
                                .space(0.25f)
                                .billboard(HeadText.Modern.Billboard.CENTER)
                                .build())
                        .build();

                String bubblePayload = "HeadBubble_" + serverVersion.name();

                // when
                headTextRender.render(
                        ModuleName.MESSAGE_BUBBLE,
                        fAlice,
                        fBob,
                        viewer -> Component.text(bubblePayload),
                        headText,
                        aliceCoords,
                        "world"
                );

                // then
                if (serverVersion.isOlderThan(ServerVersion.V_1_9)) {
                    assertTrue(bob.entities().all().isEmpty(), "HeadText must safely skip pre-1.9 servers");
                } else if (serverVersion.isNewerThanOrEquals(ServerVersion.V_1_19_4)) {
                    bob.entities().awaitPassengerOf(
                            alice.entityId(),
                            entity -> entity.type().equals(EntityTypes.TEXT_DISPLAY) && entity.containsMetadataText(bubblePayload),
                            Duration.ofSeconds(3),
                            "Modern TextDisplay bubble on " + serverVersion
                    );
                } else {
                    bob.entities().awaitEntity(
                            entity -> entity.containsMetadataText(bubblePayload),
                            Duration.ofSeconds(3),
                            "Legacy AreaEffectCloud/ArmorStand bubble on " + serverVersion
                    );
                }
            }
        }
    }

    @Nested
    @DisplayName("MinecraftScoreboardModule")
    class ScoreboardSpec {

        @ParameterizedTest(name = "{0}")
        @EnumSource(
                value = ServerVersion.class,
                names = {"V_1_8_8", "V_1_12_2", "V_1_13_2", "V_1_16_5", "V_1_19_2", "V_1_20_4", "V_1_21_4", "V_26_4_1"}
        )
        @DisplayName("should sync team prefix/suffix across eras and use UPDATE_ATTRIBUTES for 26.2+ nametag hiding")
        void shouldSyncScoreboardTeamsAndModern262AttributeHiding(ServerVersion serverVersion) {
            try (InMemoryMinecraftServer server = startInMemory(debugStick, serverVersion)) {
                // given
                MinecraftClient bob = (MinecraftClient) server.connectClient("TeamBob");
                InMemoryPlayer bobPlayer = server.player("TeamBob");
                FPlayer fAlice = fPlayer(1, "TeamAlice", UUID.randomUUID());
                FPlayer fBob = fPlayer(2, "TeamBob", bobPlayer.uniqueId());
                PacketBridgeFixture bridge = PacketBridgeFixture.create(server, serverVersion, Map.of(fBob.uuid(), bobPlayer));

                FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
                Message.Scoreboard scoreboardConfig = new Message.Scoreboard(
                        true, 100L, false, 64.0, true, false, "<white>", new Ticker(false, 20L),
                        mock(Message.Scoreboard.Objective.class)
                );
                given(fileFacade.message().scoreboard()).willReturn(scoreboardConfig);

                Localization.Message.Scoreboard locScoreboard = new Localization.Message.Scoreboard(
                        "[VIP] ", " [END]",
                        mock(Localization.Message.Scoreboard.Objective.class)
                );
                given(fileFacade.localization(any()).message().scoreboard()).willReturn(locScoreboard);

                TaskScheduler immediateScheduler = mock(TaskScheduler.class);
                willAnswer(inv -> {
                    ((SchedulerRunnable) inv.getArgument(0)).run();
                    return null;
                }).given(immediateScheduler).runAsync(any(SchedulerRunnable.class));

                MessagePipeline pipeline = mock(MessagePipeline.class);
                given(pipeline.build(any(MessageContext.class))).willAnswer(inv -> {
                    MessageContext ctx = inv.getArgument(0);
                    return Component.text(ctx.message() != null ? ctx.message() : "");
                });

                PlatformPlayerAdapter playerAdapter = mock(PlatformPlayerAdapter.class);
                given(playerAdapter.getOnlinePlayers()).willReturn(List.of(fBob.uuid()));
                given(playerAdapter.getEntityId(fBob.uuid())).willReturn(bobPlayer.entityId());

                ModuleController moduleController = mock(ModuleController.class);
                given(moduleController.isDisabledFor(any(ModuleSimple.class), any())).willReturn(false);

                SocialService socialService = mock(SocialService.class);
                given(socialService.getSetting(any(), eq(SettingText.LOCALE))).willReturn("en_us");

                FPlayerService fPlayerService = mock(FPlayerService.class);
                given(fPlayerService.getPlatformFPlayers()).willReturn(List.of(fBob));

                IntegrationModule integration = mock(IntegrationModule.class);
                given(integration.getGroupWeight(any())).willReturn(0);

                @SuppressWarnings("unchecked")
                LazyInstance<IntegrationModule> lazyIntegration = mock(LazyInstance.class);
                given(lazyIntegration.get()).willReturn(integration);

                MinecraftScoreboardModule scoreboardModule = new MinecraftScoreboardModule(
                        fileFacade,
                        immediateScheduler,
                        pipeline,
                        bridge.packetSender,
                        bridge.packetProvider,
                        mock(ListenerRegistry.class),
                        playerAdapter,
                        moduleController,
                        lazyIntegration,
                        socialService,
                        fPlayerService
                );

                // when
                scoreboardModule.createOrUpdate(fAlice);

                // then
                ScoreboardState.TeamState team = bob.scoreboard().awaitTeamOf(
                        "TeamAlice",
                        t -> t.prefixPlain().contains("[VIP]"),
                        Duration.ofSeconds(3)
                );
                assertTrue(team.suffixPlain().contains("[END]"), "Expected team suffix on " + serverVersion);

                if (serverVersion.isNewerThanOrEquals(ServerVersion.V_26_2)) {
                    assertTrue(scoreboardModule.isModernPlayer(fBob.uuid()));
                    long attrMark = bob.mark();
                    scoreboardModule.sendForAll(false);
                    bob.recorder().awaitPacket(
                            attrMark,
                            p -> p.packetName().contains("UPDATE_ATTRIBUTES"),
                            Duration.ofSeconds(3),
                            "26.2+ nametag hiding UPDATE_ATTRIBUTES packet"
                    );
                } else {
                    assertFalse(scoreboardModule.isModernPlayer(fBob.uuid()));
                    assertEquals(WrapperPlayServerTeams.NameTagVisibility.HIDE_FOR_OTHER_TEAMS, team.tagVisibility());
                }
            }
        }
    }

    @Nested
    @DisplayName("MinecraftPlayerlistnameModule")
    class PlayerlistnameSpec {

        @ParameterizedTest(name = "{0}")
        @EnumSource(
                value = ServerVersion.class,
                names = {"V_1_8_8", "V_1_12_2", "V_1_16_5", "V_1_19_2", "V_1_19_4", "V_1_20_4", "V_1_21_4", "V_26_4_1"}
        )
        @DisplayName("should deliver formatted player list names using legacy PLAYER_INFO and modern PLAYER_INFO_UPDATE packets")
        void shouldDeliverPlayerlistnamePacketsAcrossEras(ServerVersion serverVersion) {
            try (InMemoryMinecraftServer server = startInMemory(debugStick, serverVersion)) {
                // given
                MinecraftClient alice = (MinecraftClient) server.connectClient("TabAlice");
                MinecraftClient bob = (MinecraftClient) server.connectClient("TabBob");
                InMemoryPlayer alicePlayer = server.player("TabAlice");
                InMemoryPlayer bobPlayer = server.player("TabBob");

                FPlayer fAlice = fPlayer(1, "TabAlice", alicePlayer.uniqueId());
                FPlayer fBob = fPlayer(2, "TabBob", bobPlayer.uniqueId());
                PacketBridgeFixture bridge = PacketBridgeFixture.create(
                        server, serverVersion, Map.of(fAlice.uuid(), alicePlayer, fBob.uuid(), bobPlayer)
                );

                FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
                Message.Tab.Playerlistname plConfig = new Message.Tab.Playerlistname(
                        true, 100L, false, false, false, Range.get(Range.Type.SERVER), new Ticker(false, 20L)
                );
                given(fileFacade.message().tab().playerlistname()).willReturn(plConfig);
                given(fileFacade.localization(any()).message().tab().playerlistname())
                        .willReturn(new Localization.Message.Tab.Playerlistname("[TAB] <player>"));

                SocialService socialService = mock(SocialService.class);
                given(socialService.getSetting(any(), eq(SettingText.LOCALE))).willReturn("en_us");
                given(socialService.canSeeVanished(any(), any())).willReturn(true);

                FPlayerService fPlayerService = mock(FPlayerService.class);
                given(fPlayerService.getOnlineFPlayers()).willReturn(List.of(fAlice, fBob));
                given(fPlayerService.getPlatformFPlayers()).willReturn(List.of(fAlice, fBob));

                PlatformPlayerAdapter playerAdapter = mock(PlatformPlayerAdapter.class);
                given(playerAdapter.isOnline(any(FPlayer.class))).willReturn(true);
                given(playerAdapter.getGamemode(any(FPlayer.class))).willReturn("SURVIVAL");
                given(playerAdapter.getPing(any(FPlayer.class))).willReturn(15);

                MessagePipeline pipeline = mock(MessagePipeline.class);
                given(pipeline.build(any(MessageContext.class))).willAnswer(inv -> {
                    MessageContext ctx = inv.getArgument(0);
                    return Component.text("[TAB] " + ctx.sender().name());
                });

                TaskScheduler immediateScheduler = mock(TaskScheduler.class);
                willAnswer(inv -> {
                    ((SchedulerRunnable) inv.getArgument(0)).run();
                    return null;
                }).given(immediateScheduler).runAsync(any(SchedulerRunnable.class));

                ModuleController moduleController = mock(ModuleController.class);
                given(moduleController.isEnable(any(ModuleSimple.class))).willReturn(true);
                given(moduleController.isDisabledFor(any(ModuleSimple.class), any())).willReturn(false);

                ProxyRegistry proxyRegistry = mock(ProxyRegistry.class);
                given(proxyRegistry.hasEnabledProxy()).willReturn(false);

                RangeFilter rangeFilter = mock(RangeFilter.class);
                given(rangeFilter.createFilter(any(), any(), any())).willReturn(ignored -> true);

                MinecraftSkinService skinService = mock(MinecraftSkinService.class);
                given(skinService.getProfilePropertyFromCache(any()))
                        .willReturn(PlayerHeadObjectContents.property("textures", ""));

                MinecraftPlayerlistnameModule module = new MinecraftPlayerlistnameModule(
                        fileFacade,
                        socialService,
                        fPlayerService,
                        playerAdapter,
                        pipeline,
                        bridge.packetSender,
                        bridge.packetProvider,
                        immediateScheduler,
                        mock(ListenerRegistry.class),
                        skinService,
                        proxyRegistry,
                        moduleController,
                        mock(MinecraftScoreboardModule.class),
                        mock(IntegrationModule.class),
                        rangeFilter,
                        new PlayerSwitchServiceImpl()
                );

                // when
                module.update();

                // then
                bob.tabList().awaitEntry(
                        "TabAlice",
                        entry -> entry.displayNamePlain().contains("[TAB] TabAlice"),
                        Duration.ofSeconds(3)
                );
                assertTrue(alice.isConnected());
            }
        }
    }

    @Nested
    @DisplayName("MinecraftUniformPacketListener")
    class UniformPacketListenerSpec {

        @ParameterizedTest(name = "{0}")
        @EnumSource(
                value = ServerVersion.class,
                names = {"V_1_8_8", "V_1_12_2", "V_1_16_5", "V_1_19_2", "V_1_20_4", "V_1_21_4", "V_26_4_1"}
        )
        @DisplayName("should intercept and re-encode chat and tab header/footer packets across all protocol eras")
        void shouldInterceptAndReEncodeServerPacketsAcrossEras(ServerVersion serverVersion) {
            try (InMemoryMinecraftServer server = startInMemory(debugStick, serverVersion)) {
                // given
                MinecraftClient client = (MinecraftClient) server.connectClient("UniBob");
                InMemoryPlayer bobPlayer = server.player("UniBob");
                FPlayer fBob = fPlayer(1, "UniBob", bobPlayer.uniqueId());

                FPlayerService fPlayerService = mock(FPlayerService.class);
                given(fPlayerService.getFPlayer(bobPlayer.uniqueId())).willReturn(fBob);

                FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
                given(fileFacade.message().format().uniform().enable()).willReturn(true);
                given(fileFacade.message().format().uniform().types().systemChat()).willReturn(true);
                given(fileFacade.message().format().uniform().types().tabHeader()).willReturn(true);
                given(fileFacade.message().format().uniform().types().tabFooter()).willReturn(true);
                given(fileFacade.message().format().uniform().types().actionBar()).willReturn(true);

                LegacyMessageConverter converter = mock(LegacyMessageConverter.class);
                given(converter.convert(any(Component.class), eq(fBob))).willAnswer(inv -> {
                    Component input = inv.getArgument(0);
                    String plain = PlainTextComponentSerializer.plainText().serialize(input);
                    if (plain.contains("RAW_UNIFORM_TOKEN")) {
                        return Component.text(plain.replace("RAW_UNIFORM_TOKEN", "REWRITTEN_" + serverVersion.name()));
                    }

                    return input;
                });

                ComponentSerializer componentSerializer = mock(ComponentSerializer.class);
                given(componentSerializer.fromJson(any())).willAnswer(inv ->
                        GsonComponentSerializer.gson().deserialize(inv.getArgument(0))
                );
                given(componentSerializer.toJson(any(Component.class))).willAnswer(inv ->
                        GsonComponentSerializer.gson().serialize(inv.getArgument(0))
                );
                given(componentSerializer.toPlain(any())).willAnswer(inv ->
                        PlainTextComponentSerializer.plainText().serialize(inv.getArgument(0))
                );

                MinecraftUniformModule uniformModule = new MinecraftUniformModule(
                        fileFacade,
                        mock(ListenerRegistry.class),
                        Caffeine.newBuilder().build(),
                        converter,
                        componentSerializer
                );
                server.registerPacketListener(
                        new MinecraftUniformPacketListener(uniformModule, fPlayerService),
                        PacketListenerPriority.NORMAL
                );

                ClientVersion clientVersion = MinecraftVersion.of(serverVersion).clientVersion();
                PacketWrapper<?> rawChatPacket;
                if (clientVersion.isNewerThanOrEquals(ClientVersion.V_1_19)) {
                    rawChatPacket = new WrapperPlayServerSystemChatMessage(false, Component.text("Say RAW_UNIFORM_TOKEN"));
                } else if (clientVersion.isNewerThanOrEquals(ClientVersion.V_1_16)) {
                    rawChatPacket = new WrapperPlayServerChatMessage(
                            new ChatMessage_v1_16(Component.text("Say RAW_UNIFORM_TOKEN"), ChatTypes.SYSTEM, new UUID(0L, 0L))
                    );
                } else {
                    rawChatPacket = new WrapperPlayServerChatMessage(
                            new ChatMessageLegacy(Component.text("Say RAW_UNIFORM_TOKEN"), ChatTypes.SYSTEM)
                    );
                }

                // when
                // send raw chat and tab header/footer packets
                long chatMark = client.mark();
                server.sendPacket(bobPlayer, rawChatPacket);
                server.sendPacket(
                        bobPlayer,
                        new WrapperPlayServerPlayerListHeaderAndFooter(
                                Component.text("Hdr RAW_UNIFORM_TOKEN"),
                                Component.text("Ftr RAW_UNIFORM_TOKEN")
                        )
                );

                // then
                client.expectChat()
                        .since(chatMark)
                        .containsPlain("REWRITTEN_" + serverVersion.name())
                        .within(Duration.ofSeconds(3));
                client.tabList().awaitHeaderFooter(
                        h -> h.contains("REWRITTEN_" + serverVersion.name()),
                        f -> f.contains("REWRITTEN_" + serverVersion.name()),
                        Duration.ofSeconds(3)
                );
            }
        }
    }

    @Nested
    @DisplayName("MinecraftInventoryController packet GUI")
    class PacketInventoryGuiSpec {

        @ParameterizedTest(name = "{0}")
        @EnumSource(
                value = ServerVersion.class,
                names = {"V_1_8_8", "V_1_12_2", "V_1_14_4", "V_1_16_5", "V_1_17_1", "V_1_20_4", "V_1_21_4", "V_26_4_1"}
        )
        @DisplayName("should open packet inventory, receive slot clicks, and swap items across all protocol eras")
        void shouldOpenClickAndSwapPacketInventoryItemsAcrossEras(ServerVersion serverVersion) {
            try (InMemoryMinecraftServer server = startInMemory(debugStick, serverVersion)) {
                // given
                MinecraftClient client = (MinecraftClient) server.connectClient("GuiProto");
                InMemoryPlayer player = server.player("GuiProto");
                FPlayer fPlayer = fPlayer(1, "GuiProto", player.uniqueId());
                PacketBridgeFixture bridge = PacketBridgeFixture.create(server, serverVersion, Map.of(fPlayer.uuid(), player));

                TaskScheduler immediateScheduler = mock(TaskScheduler.class);
                willAnswer(inv -> {
                    ((SchedulerRunnable) inv.getArgument(0)).run();
                    return null;
                }).given(immediateScheduler).runAsync(any(SchedulerRunnable.class));

                MinecraftInventoryController controller = new MinecraftInventoryController(
                        bridge.packetSender, mock(PlatformPlayerAdapter.class), bridge.packetProvider, immediateScheduler
                );
                server.onClientPacket(PacketType.Play.Client.CLICK_WINDOW, (sender, frame) -> {
                    WrapperPlayClientClickWindow click = frame.decodeServerbound(
                            sender.serverUser(), sender.channel(), WrapperPlayClientClickWindow::new
                    );
                    controller.process(sender.uniqueId(), click);
                });

                ItemStack enabledItem = ItemStack.builder().type(ItemTypes.DIAMOND).build();
                ItemStack disabledItem = ItemStack.builder().type(ItemTypes.COAL).build();
                MinecraftInventory inventory = new MinecraftInventory.Builder()
                        .name(Component.text("PulseGUI_" + serverVersion.name()))
                        .size(54)
                        .addItem(10, enabledItem)
                        .addClickHandler(10, (clickedItem, inv) -> controller.changeItem(fPlayer, inv, 10, disabledItem))
                        .build(serverVersion.isNewerThanOrEquals(ServerVersion.V_1_14));

                // when
                // open inventory
                controller.open(fPlayer, inventory);

                // then
                InventoryState.OpenInventory opened = client.inventory().awaitOpen(
                        inv -> inv.titlePlain().contains("PulseGUI_" + serverVersion.name()),
                        Duration.ofSeconds(3)
                );
                client.inventory().awaitSlot(10, item -> item.getType().equals(ItemTypes.DIAMOND), Duration.ofSeconds(3));

                // when
                // click slot 10
                client.clickWindowSlot(opened.containerId(), 10, 0);

                // then
                client.inventory().awaitSlot(10, item -> item.getType().equals(ItemTypes.COAL), Duration.ofSeconds(3));
            }
        }
    }

    private static FPlayer fPlayer(int id, String name, UUID uuid) {
        return FPlayer.builder()
                .id(id)
                .name(name)
                .uuid(uuid)
                .build();
    }

    private static InMemoryMinecraftServer startInMemory(DebugStick debugStick, ServerVersion version) {
        return (InMemoryMinecraftServer) debugStick.startServer(ServerSpec.builder()
                .platform(Platform.IN_MEMORY)
                .version(MinecraftVersion.of(version))
                .build());
    }

    private record PacketBridgeFixture(MinecraftPacketProvider packetProvider, MinecraftPacketSender packetSender) {

        static PacketBridgeFixture create(
                InMemoryMinecraftServer server,
                ServerVersion serverVersion,
                Map<UUID, InMemoryPlayer> playersByUuid
        ) {
            MinecraftPacketProvider provider = mock(MinecraftPacketProvider.class);
            given(provider.getServerVersion()).willReturn(serverVersion);

            Map<UUID, User> userSpies = new HashMap<>();
            for (Map.Entry<UUID, InMemoryPlayer> entry : playersByUuid.entrySet()) {
                UUID uuid = entry.getKey();
                InMemoryPlayer player = entry.getValue();
                User userSpy = spy(player.serverUser());
                given(userSpy.getPacketVersion()).willReturn(player.serverUser().getClientVersion());
                willAnswer(inv -> {
                    server.sendPacket(player, inv.getArgument(0));
                    return null;
                }).given(userSpy).sendPacket(any(PacketWrapper.class));
                willAnswer(inv -> {
                    server.sendPacketSilently(player, inv.getArgument(0));
                    return null;
                }).given(userSpy).sendPacketSilently(any(PacketWrapper.class));

                userSpies.put(uuid, userSpy);
                given(provider.getUser(uuid)).willReturn(userSpy);
                given(provider.getChannel(uuid)).willReturn(player.channel());
            }

            given(provider.getUser(any(FPlayer.class))).willAnswer(inv -> {
                FPlayer fp = inv.getArgument(0);
                return fp != null ? userSpies.get(fp.uuid()) : null;
            });

            MinecraftPacketSender sender = mock(MinecraftPacketSender.class);
            willAnswer(inv -> {
                FPlayer target = inv.getArgument(0);
                PacketWrapper<?> wrapper = inv.getArgument(1);
                InMemoryPlayer player = playersByUuid.get(target.uuid());
                if (player != null) {
                    server.sendPacket(player, wrapper);
                }

                return null;
            }).given(sender).send(any(FPlayer.class), any(PacketWrapper.class));

            willAnswer(inv -> {
                FPlayer target = inv.getArgument(0);
                PacketWrapper<?> wrapper = inv.getArgument(1);
                boolean silent = inv.getArgument(2);
                InMemoryPlayer player = playersByUuid.get(target.uuid());
                if (player != null) {
                    if (silent) {
                        server.sendPacketSilently(player, wrapper);
                    } else {
                        server.sendPacket(player, wrapper);
                    }
                }

                return null;
            }).given(sender).send(any(FPlayer.class), any(PacketWrapper.class), anyBoolean());

            willAnswer(inv -> {
                UUID targetUuid = inv.getArgument(0);
                PacketWrapper<?> wrapper = inv.getArgument(1);
                InMemoryPlayer player = playersByUuid.get(targetUuid);
                if (player != null) {
                    server.sendPacket(player, wrapper);
                }

                return null;
            }).given(sender).send(any(UUID.class), any(PacketWrapper.class));

            willAnswer(inv -> {
                UUID targetUuid = inv.getArgument(0);
                PacketWrapper<?> wrapper = inv.getArgument(1);
                boolean silent = inv.getArgument(2);
                InMemoryPlayer player = playersByUuid.get(targetUuid);
                if (player != null) {
                    if (silent) {
                        server.sendPacketSilently(player, wrapper);
                    } else {
                        server.sendPacket(player, wrapper);
                    }
                }

                return null;
            }).given(sender).send(any(UUID.class), any(PacketWrapper.class), anyBoolean());

            return new PacketBridgeFixture(provider, sender);
        }
    }
}
