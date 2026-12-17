package net.flectone.pulse;

import net.flectone.pulse.constant.HookType;
import net.flectone.pulse.constant.LoginStatus;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.listener.BungeecordLoginStateListener;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.platform.adapter.JavaLogAdapter;
import net.flectone.pulse.platform.proxy.Proxy;
import net.flectone.pulse.platform.sender.ProxySender;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.connection.Server;
import net.md_5.bungee.api.event.PlayerDisconnectEvent;
import net.md_5.bungee.api.event.PluginMessageEvent;
import net.md_5.bungee.api.event.ServerConnectEvent;
import net.md_5.bungee.api.event.ServerKickEvent;
import net.md_5.bungee.api.event.ServerSwitchEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.event.EventHandler;
import net.md_5.bungee.event.EventPriority;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.logging.Logger;

public final class BungeecordFlectonePulse implements LoaderBootstrap, Listener {

    private static final String UNKNOWN_SERVER_NAME = "Unknown";
    private static final String CHANNEL = Proxy.CHANNEL;

    private final Set<UUID> pendingConnections = Collections.synchronizedSet(new HashSet<>());

    private final Supplier<BungeecordFlectonePulseLoader> loader;
    private final BungeecordLoginStateListener bungeeDisconnectListener = new BungeecordLoginStateListener();

    private final FLogger fLogger;

    public BungeecordFlectonePulse(Supplier<BungeecordFlectonePulseLoader> loader) {
        this.loader = loader;

        Plugin plugin = loader.get();
        Logger logger = plugin.getLogger();

        this.fLogger = new FLogger(new JavaLogAdapter(logger), () -> null);
    }

    @Override
    public void onLoad() {
        fLogger.logEnabling();

        Plugin plugin = loader.get();
        plugin.getProxy().registerChannel(CHANNEL);
        plugin.getProxy().getPluginManager().registerListener(plugin, this);
        plugin.getProxy().getPluginManager().registerListener(plugin, bungeeDisconnectListener);

        fLogger.logEnabled();
    }

    @Override
    public void onDisable() {
        fLogger.logDisabling();

        Plugin plugin = loader.get();
        plugin.getProxy().unregisterChannel(CHANNEL);
        plugin.getProxy().getPluginManager().unregisterListener(this);
        plugin.getProxy().getPluginManager().unregisterListener(bungeeDisconnectListener);

        fLogger.logDisabled();
    }

    @Override
    public void hook(HookType type, Object... args) {
        // nothing
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onServerConnectEvent(ServerConnectEvent event) {
        if (event.isCancelled()) return;

        ProxiedPlayer player = event.getPlayer();
        Server oldServer = player.getServer();
        if (oldServer != null) {
            if (!oldServer.getInfo().getName().equals(event.getTarget().getName())) {
                sendPlayerSwitchingEvent(player.getUniqueId(), oldServer.getInfo(), true);
            }

            return;
        }

        pendingConnections.add(player.getUniqueId());
    }

    @EventHandler
    public void onServerSwitchEvent(ServerSwitchEvent event) {
        if (event.getFrom() == null) return;

        sendPlayerConnectedEvent(event.getPlayer().getUniqueId(), false);
    }

    @EventHandler
    public void onServerKickEvent(ServerKickEvent event) {
        if (event.getState() != ServerKickEvent.State.CONNECTING) return;

        ProxyServer.getInstance().getServers().values().stream()
                .filter(serverInfo -> !serverInfo.getPlayers().isEmpty())
                .forEach(serverInfo -> sendPlayerSwitchingEvent(event.getPlayer().getUniqueId(), serverInfo, false));
    }

    @EventHandler
    public void onPluginMessageEvent(PluginMessageEvent event) {
        if (!event.getTag().equals(CHANNEL)) return;

        event.setCancelled(true);

        // only backend servers may talk on this channel, never clients
        if (event.getSender() instanceof Server) {
            ProxySender.send(event.getData(), bytes -> ProxyServer.getInstance().getServers().values().stream()
                    .filter(serverInfo -> !serverInfo.getPlayers().isEmpty())
                    .forEach(serverInfo -> serverInfo.sendData(CHANNEL, bytes)),
                    playerUUID -> {
                        if (pendingConnections.remove(playerUUID)) {
                            sendPlayerConnectedEvent(playerUUID, true);
                        }
                    }
            );
        }
    }

    @EventHandler
    public void onDisconnectEvent(PlayerDisconnectEvent event) {
        ProxiedPlayer player = event.getPlayer();
        UUID playerUUID = player.getUniqueId();

        // clear pending connection
        pendingConnections.remove(playerUUID);

        if (bungeeDisconnectListener.getLoginStatus(playerUUID) == LoginStatus.CONNECTED) {
            Server server = event.getPlayer().getServer();
            String serverName = server != null ? server.getInfo().getName() : UNKNOWN_SERVER_NAME;
            ProxyServer.getInstance().getServers().values().stream()
                    .filter(serverInfo -> !serverInfo.getPlayers().isEmpty())
                    .forEach(serverInfo -> ProxySender.send(
                            ModuleName.PLAYER_DISCONNECTED,
                            outputStream -> {
                                outputStream.writeUTF(playerUUID.toString());
                                outputStream.writeBoolean(serverInfo.getName().equals(serverName));
                            },
                            bytes -> serverInfo.sendData(CHANNEL, bytes)
                    ));
        }
    }

    private void sendPlayerSwitchingEvent(UUID playerUUID, ServerInfo serverInfo, boolean switching) {
        ProxySender.send(
                ModuleName.PLAYER_SWITCHING,
                outputStream -> {
                    outputStream.writeUTF(playerUUID.toString());
                    outputStream.writeBoolean(switching);
                },
                bytes -> serverInfo.sendData(CHANNEL, bytes)
        );
    }

    private void sendPlayerConnectedEvent(UUID playerUUID, boolean firstTime) {
        ProxiedPlayer player = ProxyServer.getInstance().getPlayer(playerUUID);

        String serverName = player != null
                ? player.getServer() != null
                  ? player.getServer().getInfo().getName() : UNKNOWN_SERVER_NAME
                : UNKNOWN_SERVER_NAME;

        ProxyServer.getInstance().getServers().values().stream()
                .filter(serverInfo -> !serverInfo.getPlayers().isEmpty())
                .forEach(serverInfo -> ProxySender.send(
                        ModuleName.PLAYER_CONNECTED,
                        outputStream -> {
                            outputStream.writeUTF(playerUUID.toString());
                            outputStream.writeBoolean(serverInfo.getName().equals(serverName));
                            outputStream.writeBoolean(firstTime);
                        },
                        bytes -> serverInfo.sendData(CHANNEL, bytes)
                ));
    }

}
