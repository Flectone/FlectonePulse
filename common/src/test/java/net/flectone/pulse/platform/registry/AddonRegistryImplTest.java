package net.flectone.pulse.platform.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import net.flectone.pulse.AddonInitializer;
import net.flectone.pulse.FlectonePulse;
import net.flectone.pulse.annotation.Addon;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.resolver.LibraryResolver;
import net.flectone.pulse.util.LazyInstance;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.dataformat.yaml.YAMLMapper;

@DisplayName("AddonRegistryImpl")
class AddonRegistryImplTest {

    private static final ObjectMapper YAML_MAPPER = YAMLMapper.builder()
            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
            .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_PROPERTIES)
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .build();

    @Test
    @DisplayName("should validate external registration, respect dependency order, handle late registration, and disable in reverse")
    void shouldValidateExternalRegistrationAndOrderLifecycle(@TempDir Path tempDir) {
        // given
        AddonRegistryImpl registry = createRegistry(tempDir, mock(FLogger.class));
        List<String> events = new ArrayList<>();
        BaseAddon base = new BaseAddon(events);
        ChildAddon child = new ChildAddon(events);
        LateAddon late = new LateAddon(events);

        // when & then
        // invalid addons rejected and unmet dependency skipped
        assertThrows(IllegalArgumentException.class, () -> registry.register(new UnannotatedAddon()));
        assertThrows(IllegalArgumentException.class, () -> registry.register(new InvalidIdAddon()));
        registry.register(child);
        assertTrue(registry.getAddons().isEmpty());

        // when
        // register base (idempotent on same instance, throws on duplicate ID) and child
        registry.register(base);
        registry.register(base);
        assertThrows(IllegalArgumentException.class, () -> registry.register(new BaseAddon(events)));
        registry.register(child);

        // then
        assertEquals(2, registry.getAddons().size());
        assertTrue(registry.getAddon("BASE_ADDON").isPresent());

        // when
        // enable, late-register, unregister late, then full disable
        registry.onEnable();
        registry.register(late);
        registry.unregister(late);
        registry.onDisable();

        // then
        assertTrue(registry.getAddon("late_addon").isEmpty());
        assertEquals(
                List.of(
                        "load:base", "load:child", "enable:base", "enable:child",
                        "load:late", "enable:late", "disable:late", "disable:child", "disable:base"
                ),
                events
        );
    }

    @Test
    @DisplayName("should skip enabling dependent addon when its parent throws in onEnable")
    void shouldSkipDependentWhenParentFailsOnEnable(@TempDir Path tempDir) {
        // given
        AddonRegistryImpl registry = createRegistry(tempDir, mock(FLogger.class));
        List<String> events = new ArrayList<>();
        registry.register(new FailingBaseAddon(events));
        registry.register(new DependentOnFailingAddon(events));

        // when
        registry.onEnable();

        // then
        assertEquals(List.of("load:failing", "load:dep", "enable:failing"), events);
        registry.unregisterAll();
    }

    @Test
    @DisplayName("should discover standalone JARs in topological order and skip cycles, missing deps, duplicates, and descriptor-less JARs")
    void shouldDiscoverJarsTopologicallyAndSkipInvalidJars(@TempDir Path tempDir) throws IOException {
        // given
        Path addonsDir = Files.createDirectories(tempDir.resolve(AddonInitializer.ADDONS_FOLDER));
        createAddonJar(addonsDir.resolve("a-child.jar"), """
                id: jar_child
                name: JarChild
                version: 1.0.0
                main: %s
                dependencies:
                  - jar_base
                """.formatted(JarChildAddon.class.getName()), JarChildAddon.class);
        createAddonJar(addonsDir.resolve("z-base.jar"), """
                id: jar_base
                name: JarBase
                version: 1.0.0
                main: %s
                """.formatted(JarBaseAddon.class.getName()), JarBaseAddon.class);
        createAddonJar(addonsDir.resolve("c-cycle-a.jar"), """
                id: cycle_a
                main: %s
                dependencies:
                  - cycle_b
                """.formatted(JarBaseAddon.class.getName()), null);
        createAddonJar(addonsDir.resolve("c-cycle-b.jar"), """
                id: cycle_b
                main: %s
                dependencies:
                  - cycle_a
                """.formatted(JarBaseAddon.class.getName()), null);
        createAddonJar(addonsDir.resolve("d-missing-dep.jar"), """
                id: orphan_addon
                main: %s
                dependencies:
                  - nonexistent_parent
                """.formatted(JarBaseAddon.class.getName()), null);
        createAddonJar(addonsDir.resolve("e-no-descriptor.jar"), null, null);
        createAddonJar(addonsDir.resolve("z-base-dup.jar"), """
                id: jar_base
                main: %s
                """.formatted(JarBaseAddon.class.getName()), null);

        AddonRegistryImpl registry = createRegistry(tempDir, mock(FLogger.class));

        // when
        try {
            registry.registerAll();

            // then
            assertEquals(2, registry.getAddons().size());
            assertTrue(registry.getAddon("jar_base").isPresent());
            assertTrue(registry.getAddon("jar_child").isPresent());
            assertTrue(registry.getAddon("cycle_a").isEmpty());
            assertTrue(registry.getAddon("cycle_b").isEmpty());
            assertTrue(registry.getAddon("orphan_addon").isEmpty());

            registry.onEnable();
        } finally {
            registry.unregisterAll();
        }

        assertTrue(registry.getAddons().isEmpty());
    }

    @SuppressWarnings("unchecked")
    private static AddonRegistryImpl createRegistry(Path tempDir, FLogger fLogger) {
        LibraryResolver libraryResolver = mock(LibraryResolver.class);
        FlectonePulse pulse = mock(FlectonePulse.class);
        LazyInstance<FlectonePulse> lazyPulse = mock(LazyInstance.class);
        given(lazyPulse.get()).willReturn(pulse);
        return new AddonRegistryImpl(tempDir, fLogger, libraryResolver, YAML_MAPPER, lazyPulse);
    }

    private static void createAddonJar(Path jarPath, String addonYml, Class<?> classToInclude) throws IOException {
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jarPath))) {
            if (addonYml != null) {
                jos.putNextEntry(new JarEntry(AddonInitializer.DESCRIPTOR_FILE));
                jos.write(addonYml.getBytes(StandardCharsets.UTF_8));
                jos.closeEntry();
            }

            if (classToInclude != null) {
                String resource = classToInclude.getName().replace('.', '/') + ".class";
                try (InputStream is = classToInclude.getClassLoader().getResourceAsStream(resource)) {
                    if (is != null) {
                        jos.putNextEntry(new JarEntry(resource));
                        is.transferTo(jos);
                        jos.closeEntry();
                    }
                }
            }
        }
    }

    static final class UnannotatedAddon implements AddonInitializer {
        @Override
        public void onEnable(FlectonePulse flectonePulse) {
        }
    }

    @Addon(id = "Invalid ID!", name = "Invalid")
    static final class InvalidIdAddon implements AddonInitializer {
        @Override
        public void onEnable(FlectonePulse flectonePulse) {
        }
    }

    @Addon(id = "base_addon", name = "Base", version = "1.0.0")
    static final class BaseAddon implements AddonInitializer {
        private final List<String> events;

        BaseAddon(List<String> events) {
            this.events = events;
        }

        @Override
        public void onLoad(FlectonePulse flectonePulse) {
            events.add("load:base");
        }

        @Override
        public void onEnable(FlectonePulse flectonePulse) {
            events.add("enable:base");
        }

        @Override
        public void onDisable() {
            events.add("disable:base");
        }
    }

    @Addon(id = "child_addon", name = "Child", version = "1.0.0", dependencies = {"base_addon"})
    static final class ChildAddon implements AddonInitializer {
        private final List<String> events;

        ChildAddon(List<String> events) {
            this.events = events;
        }

        @Override
        public void onLoad(FlectonePulse flectonePulse) {
            events.add("load:child");
        }

        @Override
        public void onEnable(FlectonePulse flectonePulse) {
            events.add("enable:child");
        }

        @Override
        public void onDisable() {
            events.add("disable:child");
        }
    }

    @Addon(id = "late_addon", name = "Late", version = "1.0.0", dependencies = {"child_addon"})
    static final class LateAddon implements AddonInitializer {
        private final List<String> events;

        LateAddon(List<String> events) {
            this.events = events;
        }

        @Override
        public void onLoad(FlectonePulse flectonePulse) {
            events.add("load:late");
        }

        @Override
        public void onEnable(FlectonePulse flectonePulse) {
            events.add("enable:late");
        }

        @Override
        public void onDisable() {
            events.add("disable:late");
        }
    }

    @Addon(id = "failing_base", name = "FailingBase")
    static final class FailingBaseAddon implements AddonInitializer {
        private final List<String> events;

        FailingBaseAddon(List<String> events) {
            this.events = events;
        }

        @Override
        public void onLoad(FlectonePulse flectonePulse) {
            events.add("load:failing");
        }

        @Override
        public void onEnable(FlectonePulse flectonePulse) {
            events.add("enable:failing");
            throw new IllegalStateException("Simulated parent crash");
        }
    }

    @Addon(id = "dep_on_failing", name = "Dep", dependencies = {"failing_base"})
    static final class DependentOnFailingAddon implements AddonInitializer {
        private final List<String> events;

        DependentOnFailingAddon(List<String> events) {
            this.events = events;
        }

        @Override
        public void onLoad(FlectonePulse flectonePulse) {
            events.add("load:dep");
        }

        @Override
        public void onEnable(FlectonePulse flectonePulse) {
            events.add("enable:dep");
        }
    }

    public static final class JarBaseAddon implements AddonInitializer {
        @Override
        public void onEnable(FlectonePulse flectonePulse) {
        }
    }

    public static final class JarChildAddon implements AddonInitializer {
        @Override
        public void onEnable(FlectonePulse flectonePulse) {
        }
    }
}
