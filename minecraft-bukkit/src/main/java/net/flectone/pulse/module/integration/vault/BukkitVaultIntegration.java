package net.flectone.pulse.module.integration.vault;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.module.integration.FIntegration;
import net.milkbowl.vault.chat.Chat;
import net.milkbowl.vault.permission.Permission;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class BukkitVaultIntegration implements FIntegration {

    private final Plugin plugin;
    @Getter private final FLogger fLogger;

    private Chat chat;
    private Permission permission;

    @Override
    public String getIntegrationName() {
        return "Vault";
    }

    @Override
    public void hook() {
        try {
            RegisteredServiceProvider<Permission> permissionProvider = plugin.getServer().getServicesManager().getRegistration(Permission.class);
            if (permissionProvider != null) {
                this.permission = permissionProvider.getProvider();
            }

            RegisteredServiceProvider<Chat> chatProvider = plugin.getServer().getServicesManager().getRegistration(Chat.class);
            if (chatProvider != null) {
                this.chat = chatProvider.getProvider();
            }

            logHook();
        } catch (Exception e) {
            logHookFailed(e);
        }
    }

    public boolean hasPermission(FPlayer fPlayer, String permissionName) {
        if (permission == null) return false;
        if (permissionName == null) return false;

        Player player = Bukkit.getPlayer(fPlayer.uuid());
        if (player != null) {
            return permission.has(player, permissionName);
        }

        OfflinePlayer offlinePlayer = Bukkit.getOfflinePlayer(fPlayer.uuid());
        if (offlinePlayer.getName() == null) return false;

        List<World> worlds = Bukkit.getWorlds();
        if (worlds.isEmpty()) return false;

        World world = worlds.getFirst();

        return permission.playerHas(world.getName(), offlinePlayer, permissionName);
    }

    public String getSuffix(FPlayer fPlayer) {
        if (chat == null) return null;

        Player player = Bukkit.getPlayer(fPlayer.uuid());
        if (player == null) return null;

        return chat.getPlayerSuffix(player);
    }

    public String getPrefix(FPlayer fPlayer) {
        if (chat == null) return null;

        Player player = Bukkit.getPlayer(fPlayer.uuid());
        if (player == null) return null;

        return chat.getPlayerPrefix(player);
    }

    public Set<String> getGroups() {
        if (chat == null) return Set.of();

        String[] groups = chat.getGroups();
        if (groups == null || groups.length == 0) return Set.of();

        Set<String> result = new HashSet<>(groups.length);
        for (String group : groups) {
            if (group != null) {
                result.add(group);
            }
        }

        return Set.copyOf(result);
    }

}
