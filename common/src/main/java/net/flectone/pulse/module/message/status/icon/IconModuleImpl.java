package net.flectone.pulse.module.message.status.icon;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.config.Permission;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.converter.IconConverter;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.module.ModuleSimple;
import net.flectone.pulse.platform.adapter.PlatformServerAdapter;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.util.random.RandomGenerator;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class IconModuleImpl implements IconModule {

    private final List<String> iconList = new CopyOnWriteArrayList<>();

    private final FileFacade fileFacade;
    private final PlatformServerAdapter platformServerAdapter;
    private final ModuleController moduleController;
    private final RandomGenerator randomGenerator;
    private final IconConverter iconConverter;
    private final FLogger fLogger;
    private final @Named("projectPath") Path projectPath;
    private final @Named("imagePath") Path iconPath;

    private final AtomicInteger index = new AtomicInteger();

    @Override
    public void onEnable() {
        initIcons();
    }

    @Override
    public void onDisable() {
        iconList.clear();
        index.set(0);
    }

    public void initIcons() {
        List<String> iconNames = config().values();
        if (iconNames.isEmpty()) return;

        iconNames.forEach(iconName -> {
            if (iconPath.resolve(iconName).toFile().exists()) return;

            try {
                platformServerAdapter.saveResource(projectPath, "images/" + iconName);
            } catch (IOException e) {
                fLogger.warning(e);
            }
        });

        File folder = iconPath.toFile();
        if (!folder.isDirectory()) return;

        File[] icons = folder.listFiles();
        if (icons == null) return;

        iconNames.forEach(iconName -> {
            for (File icon : icons) {
                if (!icon.isFile()) continue;
                if (!icon.getName().equals(iconName)) continue;

                String convertedIcon = iconConverter.convert(icon);
                if (convertedIcon == null) continue;
                iconList.add(convertedIcon);
            }
        });
    }

    @Override
    public @Nullable String next(FPlayer fPlayer) {
        if (moduleController.isDisabledFor(this, fPlayer)) return null;

        List<String> icons = List.copyOf(iconList);
        if (icons.isEmpty()) return null;

        int nextIndex = config().random()
                ? randomGenerator.nextInt(0, icons.size())
                : Math.floorMod(index.getAndIncrement(), icons.size());

        return icons.get(nextIndex);
    }

    @Override
    public ModuleName name() {
        return ModuleName.MESSAGE_STATUS_ICON;
    }

    @Override
    public Message.Status.Icon config() {
        return fileFacade.message().status().icon();
    }

    @Override
    public Permission.Message.Status.Icon permission() {
        return fileFacade.permission().message().status().icon();
    }

}
