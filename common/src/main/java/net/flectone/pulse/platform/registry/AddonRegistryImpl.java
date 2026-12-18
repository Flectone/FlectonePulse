package net.flectone.pulse.platform.registry;

import com.alessiodp.libby.Library;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.AddonInitializer;
import net.flectone.pulse.FlectonePulse;
import net.flectone.pulse.annotation.Addon;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.resolver.LibraryResolver;
import net.flectone.pulse.util.LazyInstance;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class AddonRegistryImpl implements AddonRegistry {

    private final Map<String, LoadedAddon> loadedAddons = new LinkedHashMap<>();
    private final List<LoadedAddon> enabledAddons = new ArrayList<>();
    private final List<AddonClassLoader> classLoaders = new CopyOnWriteArrayList<>();

    private final @Named("projectPath") Path projectPath;
    private final FLogger fLogger;
    private final LibraryResolver libraryResolver;
    private final ObjectMapper yamlMapper;
    private final LazyInstance<FlectonePulse> flectonePulse;

    private boolean enabled;

    @Override
    public void registerAll() {
        Path addonsDirectory = projectPath.resolve(AddonInitializer.ADDONS_FOLDER);
        if (!Files.isDirectory(addonsDirectory)) return;

        List<Path> jarFiles;
        try (Stream<Path> paths = Files.list(addonsDirectory)) {
            jarFiles = paths
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
        } catch (IOException e) {
            fLogger.warning("Failed to scan addons directory", e);
            return;
        }

        if (jarFiles.isEmpty()) return;

        Map<String, DiscoveredAddon> discovered = discoverAddons(jarFiles);
        if (discovered.isEmpty()) return;

        List<DiscoveredAddon> ordered = sortAddons(discovered);
        Set<String> orderedIds = new HashSet<>(ordered.size());
        for (DiscoveredAddon entry : ordered) {
            orderedIds.add(entry.id);
        }

        for (DiscoveredAddon entry : discovered.values()) {
            if (!orderedIds.contains(entry.id)) {
                closeClassLoader(entry.classLoader);
            }
        }

        for (DiscoveredAddon entry : ordered) {
            if (!hasLoadedDependencies(entry.id, entry.descriptor)) {
                closeClassLoader(entry.classLoader);
                continue;
            }

            AddonInitializer addon = loadStandaloneAddon(entry);
            if (addon == null) {
                closeClassLoader(entry.classLoader);
                continue;
            }

            registerAddon(entry.id, entry.descriptor, addon, entry.classLoader);
        }
    }

    @Override
    public void register(@NonNull AddonInitializer addon) {
        Addon annotation = addon.getClass().getAnnotation(Addon.class);
        if (annotation == null) {
            throw new IllegalArgumentException("Addon class " + addon.getClass().getName() + " must be annotated with @Addon");
        }

        String id = normalizeId(annotation.id());
        if (!AddonInitializer.ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid addon id '" + annotation.id() + "'");
        }

        LoadedAddon existing = loadedAddons.get(id);
        if (existing != null) {
            if (existing.addon == addon) return;

            throw new IllegalArgumentException("Addon id '" + id + "' is already registered");
        }

        AddonDescriptor descriptor = new AddonDescriptor(
                id,
                annotation.name(),
                annotation.version(),
                addon.getClass().getName(),
                List.of(annotation.authors()),
                List.of(annotation.dependencies()),
                List.of(annotation.libraries())
        );

        if (!hasLoadedDependencies(id, descriptor)) return;

        try {
            loadAddonLibraries(descriptor.libraries());
        } catch (Throwable e) {
            fLogger.warning("Failed to load libraries for addon '%s'", e, id);
            return;
        }

        registerAddon(id, descriptor, addon, null);
    }

    @Override
    public void onEnable() {
        enabled = true;

        FlectonePulse pulse = flectonePulse.get();
        Set<String> enabledIds = collectEnabledIds();
        for (LoadedAddon entry : sortLoadedAddons()) {
            if (enabledIds.contains(entry.id)) continue;
            if (!hasEnabledDependencies(entry, enabledIds)) continue;

            if (enableAddon(entry, pulse)) {
                enabledIds.add(entry.id);
            }
        }
    }

    @Override
    public void onDisable() {
        enabled = false;

        for (int index = enabledAddons.size() - 1; index >= 0; index--) {
            disableAddon(enabledAddons.get(index));
        }

        enabledAddons.clear();
    }

    @Override
    public void unregisterAll() {
        onDisable();

        List<LoadedAddon> entries = new ArrayList<>(loadedAddons.values());
        for (int index = entries.size() - 1; index >= 0; index--) {
            unregisterAddon(entries.get(index));
        }

        for (AddonClassLoader classLoader : new ArrayList<>(classLoaders)) {
            closeClassLoader(classLoader);
        }
    }

    @Override
    public void unregister(@NonNull AddonInitializer addon) {
        LoadedAddon entry = findLoadedAddon(addon);
        if (entry == null) return;

        unregisterAddon(entry);
    }

    @Override
    public @NonNull Collection<AddonInitializer> getAddons() {
        return loadedAddons.values().stream()
                .map(LoadedAddon::addon)
                .toList();
    }

    @Override
    public @NonNull Optional<AddonInitializer> getAddon(@NonNull String id) {
        LoadedAddon entry = loadedAddons.get(normalizeId(id));
        return entry == null ? Optional.empty() : Optional.of(entry.addon);
    }

    private void registerAddon(@NonNull String id,
                               @NonNull AddonDescriptor descriptor,
                               @NonNull AddonInitializer addon,
                               @Nullable AddonClassLoader classLoader) {
        FlectonePulse pulse = flectonePulse.get();
        try {
            addon.onLoad(pulse);
        } catch (Throwable e) {
            fLogger.warning("Failed to load addon '%s'", e, id);
            closeClassLoader(classLoader);
            return;
        }

        LoadedAddon entry = new LoadedAddon(id, descriptor, addon, classLoader);
        loadedAddons.put(id, entry);

        if (enabled && hasEnabledDependencies(entry, collectEnabledIds())) {
            enableAddon(entry, pulse);
        }
    }

    private void unregisterAddon(@NonNull LoadedAddon entry) {
        if (enabledAddons.remove(entry)) {
            disableAddon(entry);
        }

        loadedAddons.remove(entry.id);
        closeClassLoader(entry.classLoader);
    }

    private boolean enableAddon(@NonNull LoadedAddon entry, @NonNull FlectonePulse pulse) {
        try {
            entry.addon.onEnable(pulse);
            enabledAddons.add(entry);
            fLogger.info("[+] Enabled addon: %s v%s", entry.descriptor.displayName(), entry.descriptor.version());
            return true;
        } catch (Throwable e) {
            fLogger.warning("Failed to enable addon '%s'", e, entry.id);
            return false;
        }
    }

    private void disableAddon(@NonNull LoadedAddon entry) {
        try {
            entry.addon.onDisable();
        } catch (Throwable e) {
            fLogger.warning("Failed to disable addon '%s'", e, entry.id);
        }
    }

    private @Nullable AddonInitializer loadStandaloneAddon(@NonNull DiscoveredAddon entry) {
        try {
            loadAddonLibraries(entry.descriptor.libraries());

            Class<?> mainClass = Class.forName(entry.descriptor.main(), false, entry.classLoader);
            if (!AddonInitializer.class.isAssignableFrom(mainClass)) {
                fLogger.warning("Addon main class %s does not implement AddonInitializer, skipping", entry.descriptor.main());
                return null;
            }

            return (AddonInitializer) mainClass.getDeclaredConstructor().newInstance();
        } catch (UnsupportedClassVersionError e) {
            fLogger.warning("Addon '%s' (%s) requires a newer Java version: %s", entry.id, entry.jarFile.getFileName(), e.getMessage());
            return null;
        } catch (Throwable e) {
            fLogger.warning("Failed to load addon '%s'", e, entry.id);
            return null;
        }
    }

    private Map<String, DiscoveredAddon> discoverAddons(@NonNull List<Path> jarFiles) {
        Map<String, DiscoveredAddon> discovered = new LinkedHashMap<>();
        ClassLoader parent = getClass().getClassLoader();

        for (Path jarFile : jarFiles) {
            AddonClassLoader classLoader = null;
            try {
                classLoader = new AddonClassLoader(jarFile.toUri().toURL(), parent, classLoaders);
                URL descriptorUrl = classLoader.findResource(AddonInitializer.DESCRIPTOR_FILE);
                if (descriptorUrl == null) {
                    fLogger.warning("Skipping %s: missing %s", jarFile.getFileName(), AddonInitializer.DESCRIPTOR_FILE);
                    closeClassLoader(classLoader);
                    continue;
                }

                AddonDescriptor descriptor;
                URLConnection connection = descriptorUrl.openConnection();
                connection.setUseCaches(false);
                try (InputStream stream = connection.getInputStream()) {
                    descriptor = yamlMapper.readValue(stream, AddonDescriptor.class);
                }

                if (descriptor == null || descriptor.id().isEmpty() || descriptor.main().isEmpty()) {
                    fLogger.warning("Invalid %s in %s, skipping", AddonInitializer.DESCRIPTOR_FILE, jarFile.getFileName());
                    closeClassLoader(classLoader);
                    continue;
                }

                String id = normalizeId(descriptor.id());
                if (!AddonInitializer.ID_PATTERN.matcher(id).matches()) {
                    fLogger.warning("Invalid addon id '%s' in %s, skipping", descriptor.id(), jarFile.getFileName());
                    closeClassLoader(classLoader);
                    continue;
                }

                if (discovered.containsKey(id) || loadedAddons.containsKey(id)) {
                    fLogger.warning("Duplicate addon id '%s' in %s, skipping", id, jarFile.getFileName());
                    closeClassLoader(classLoader);
                    continue;
                }

                classLoaders.add(classLoader);
                discovered.put(id, new DiscoveredAddon(id, jarFile, descriptor, classLoader));
            } catch (Throwable e) {
                fLogger.warning("Failed to read addon %s", e, jarFile.getFileName());
                closeClassLoader(classLoader);
            }
        }

        return discovered;
    }

    private List<LoadedAddon> sortLoadedAddons() {
        List<LoadedAddon> ordered = new ArrayList<>(loadedAddons.size());
        Set<String> visited = new HashSet<>();
        Set<String> visiting = new HashSet<>();

        for (String id : loadedAddons.keySet()) {
            visitLoadedAddon(id, visited, visiting, ordered);
        }

        return ordered;
    }

    private void visitLoadedAddon(@NonNull String id,
                                  @NonNull Set<String> visited,
                                  @NonNull Set<String> visiting,
                                  @NonNull List<LoadedAddon> ordered) {
        if (visited.contains(id) || !visiting.add(id)) return;

        LoadedAddon entry = loadedAddons.get(id);
        if (entry == null) return;

        for (String dependency : entry.descriptor.dependencies()) {
            String depId = normalizeId(dependency);
            if (loadedAddons.containsKey(depId)) {
                visitLoadedAddon(depId, visited, visiting, ordered);
            }
        }

        visiting.remove(id);
        visited.add(id);
        ordered.add(entry);
    }

    private List<DiscoveredAddon> sortAddons(@NonNull Map<String, DiscoveredAddon> discovered) {
        List<DiscoveredAddon> ordered = new ArrayList<>(discovered.size());
        Set<String> visited = new HashSet<>();
        Set<String> visiting = new HashSet<>();
        Set<String> failed = new HashSet<>();

        for (String id : discovered.keySet()) {
            visitAddon(id, discovered, visited, visiting, failed, ordered);
        }

        return ordered;
    }

    private boolean visitAddon(@NonNull String id,
                               @NonNull Map<String, DiscoveredAddon> discovered,
                               @NonNull Set<String> visited,
                               @NonNull Set<String> visiting,
                               @NonNull Set<String> failed,
                               @NonNull List<DiscoveredAddon> ordered) {
        if (visited.contains(id)) return true;
        if (failed.contains(id)) return false;

        if (!visiting.add(id)) {
            fLogger.warning("Circular addon dependency detected involving '%s', skipping", id);
            failed.add(id);
            return false;
        }

        DiscoveredAddon entry = discovered.get(id);
        for (String dependency : entry.descriptor.dependencies()) {
            String depId = normalizeId(dependency);
            if (loadedAddons.containsKey(depId)) continue;

            if (!discovered.containsKey(depId)) {
                fLogger.warning("Addon '%s' requires missing addon '%s', skipping", id, depId);
                visiting.remove(id);
                failed.add(id);
                return false;
            }

            if (!visitAddon(depId, discovered, visited, visiting, failed, ordered)) {
                visiting.remove(id);
                failed.add(id);
                return false;
            }
        }

        visiting.remove(id);
        visited.add(id);
        ordered.add(entry);
        return true;
    }

    private boolean hasEnabledDependencies(@NonNull LoadedAddon entry, @NonNull Set<String> enabledIds) {
        for (String dependency : entry.descriptor.dependencies()) {
            String depId = normalizeId(dependency);
            if (!enabledIds.contains(depId)) {
                fLogger.warning("Skipping enable of addon '%s' because dependency '%s' failed to enable", entry.id, depId);
                return false;
            }
        }

        return true;
    }

    private boolean hasLoadedDependencies(@NonNull String id, @NonNull AddonDescriptor descriptor) {
        for (String dependency : descriptor.dependencies()) {
            String depId = normalizeId(dependency);
            if (!loadedAddons.containsKey(depId)) {
                fLogger.warning("Skipping addon '%s' because dependency '%s' is not loaded", id, depId);
                return false;
            }
        }

        return true;
    }

    private void loadAddonLibraries(@NonNull List<String> coordinates) {
        if (coordinates.isEmpty()) return;

        List<Library> libraries = new ArrayList<>(coordinates.size());
        for (String coordinate : coordinates) {
            String[] parts = coordinate.trim().split(":");
            if (parts.length != 3 || parts[0].isBlank() || parts[1].isBlank() || parts[2].isBlank()) {
                fLogger.warning("Invalid addon library coordinate '%s', expected 'groupId:artifactId:version'", coordinate);
                continue;
            }

            libraries.add(Library.builder()
                    .groupId(parts[0])
                    .artifactId(parts[1])
                    .version(parts[2])
                    .resolveTransitiveDependencies(true)
                    .build());
        }

        if (!libraries.isEmpty()) {
            libraryResolver.loadLibraries(libraries);
        }
    }

    private Set<String> collectEnabledIds() {
        Set<String> enabledIds = new HashSet<>(enabledAddons.size());
        for (LoadedAddon entry : enabledAddons) {
            enabledIds.add(entry.id);
        }

        return enabledIds;
    }

    private @Nullable LoadedAddon findLoadedAddon(@NonNull AddonInitializer addon) {
        for (LoadedAddon entry : loadedAddons.values()) {
            if (entry.addon == addon) return entry;
        }

        return null;
    }

    private void closeClassLoader(@Nullable AddonClassLoader classLoader) {
        if (classLoader == null) return;

        classLoaders.remove(classLoader);
        try {
            classLoader.close();
        } catch (IOException e) {
            fLogger.warning("Failed to close addon classloader", e);
        }
    }

    private String normalizeId(@NonNull String id) {
        return id.trim().toLowerCase(Locale.ROOT);
    }

    private record AddonDescriptor(
            String id,
            String name,
            String version,
            String main,
            List<String> authors,
            List<String> dependencies,
            List<String> libraries
    ) {

        AddonDescriptor {
            id = id == null ? "" : id.trim();
            name = name == null ? "" : name.trim();
            version = version == null || version.isEmpty() ? "1.0.0" : version;
            main = main == null ? "" : main.trim();
            authors = authors == null ? List.of() : List.copyOf(authors);
            dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
            libraries = libraries == null ? List.of() : List.copyOf(libraries);
        }

        String displayName() {
            return name.isEmpty() ? id : name;
        }

    }

    private record DiscoveredAddon(
            @NonNull String id,
            @NonNull Path jarFile,
            @NonNull AddonDescriptor descriptor,
            @NonNull AddonClassLoader classLoader
    ) {
    }

    private record LoadedAddon(
            @NonNull String id,
            @NonNull AddonDescriptor descriptor,
            @NonNull AddonInitializer addon,
            @Nullable AddonClassLoader classLoader
    ) {
    }

}
