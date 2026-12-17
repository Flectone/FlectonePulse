package net.flectone.pulse.platform.registry;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.scheduler.TaskScheduler;
import org.apache.commons.lang3.StringUtils;
import org.bukkit.Bukkit;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.jspecify.annotations.NonNull;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class BukkitPermissionRegistry implements PermissionRegistry {

    private final TaskScheduler taskScheduler;

    @Override
    public void register(String name, net.flectone.pulse.config.Permission.Type type) {
        if (StringUtils.isEmpty(name)) return;
        if (type == null) return;

        PermissionDefault permissionDefault = switch (type) {
            case TRUE -> PermissionDefault.TRUE;
            case FALSE -> PermissionDefault.FALSE;
            case OP -> PermissionDefault.OP;
            case NOT_OP -> PermissionDefault.NOT_OP;
        };

        Runnable action = () -> {
            Permission permission = Bukkit.getPluginManager().getPermission(name);
            if (permission != null) {
                if (permission.getDefault() == permissionDefault) return;

                // does not always work correctly, requires a full restart
                Bukkit.getPluginManager().removePermission(permission);
            }

            Bukkit.getPluginManager().addPermission(new Permission(name, permissionDefault));
        };

        if (Bukkit.isPrimaryThread()) {
            action.run();
        } else {
            taskScheduler.runSync(action::run);
        }
    }

    @Override
    public net.flectone.pulse.config.Permission.Type getType(@NonNull String name) {
        org.bukkit.permissions.Permission bukkitPermission = Bukkit.getPluginManager().getPermission(name);
        if (bukkitPermission == null) return null;

        return switch (bukkitPermission.getDefault()) {
            case TRUE -> net.flectone.pulse.config.Permission.Type.TRUE;
            case FALSE -> net.flectone.pulse.config.Permission.Type.FALSE;
            case OP -> net.flectone.pulse.config.Permission.Type.OP;
            case NOT_OP -> net.flectone.pulse.config.Permission.Type.NOT_OP;
        };
    }

}
