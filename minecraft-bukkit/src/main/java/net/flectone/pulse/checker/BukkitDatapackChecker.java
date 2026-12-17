package net.flectone.pulse.checker;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.Strings;
import org.bukkit.Bukkit;
import org.bukkit.packs.DataPack;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class BukkitDatapackChecker {

    // if datapack file has been renamed, it cannot be checked here,
    // API does not provide the ability to check this anyway
    public boolean isEnabled(String name) {
        return Bukkit.getDataPackManager().getDataPacks().stream()
                .filter(DataPack::isEnabled)
                .anyMatch(datapack -> Strings.CI.contains(datapack.getTitle(), name));
    }

}
