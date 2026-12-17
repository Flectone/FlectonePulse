package net.flectone.pulse.platform.registry;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Permission;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class HytalePermissionRegistry implements PermissionRegistry {

    private final Map<String, Permission.Type> permissions = new ConcurrentHashMap<>();

    @Override
    public void register(String name, Permission.Type type) {
        if (StringUtils.isEmpty(name)) return;
        if (type == null) return;

        permissions.put(name, type);
    }

    @Override
    public Permission.@Nullable Type getType(@NonNull String name) {
        return permissions.get(name);
    }

    @Override
    public void onDisable() {
        permissions.clear();
    }

}
