package net.flectone.pulse.e2e;

import com.github.retrooper.packetevents.protocol.component.ComponentTypes;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import net.flectone.debugstick.common.ComponentAssertions;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.debugstick.minecraft.state.InventoryState;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.NullMarked;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.*;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.ServerSpec;

/**
 * Shared utilities for FlectonePulse live E2E tests (plugin JAR resolution, indentation-aware YAML
 * mutations via DebugStick's native bridge, and deterministic {@code /flectonepulse reload}).
 */
@NullMarked
public final class FlectonePulseTestSupport {

    public static final String PLUGIN_PROPERTY = "flectonepulse.bukkit.jar";
    public static final String PLUGIN_PLACEHOLDER = "${" + PLUGIN_PROPERTY + "}";
    public static final String FABRIC_PLUGIN_PROPERTY = "flectonepulse.fabric.jar";
    public static final String FABRIC_PLUGIN_PLACEHOLDER = "${" + FABRIC_PLUGIN_PROPERTY + "}";
    public static final String NEOFORGE_PLUGIN_PROPERTY = "flectonepulse.neoforge.jar";
    public static final String NEOFORGE_PLUGIN_PLACEHOLDER = "${" + NEOFORGE_PLUGIN_PROPERTY + "}";
    public static final String SPONGE_PLUGIN_PROPERTY = "flectonepulse.sponge.jar";
    public static final String SPONGE_PLUGIN_PLACEHOLDER = "${" + SPONGE_PLUGIN_PROPERTY + "}";
    public static final String LIBRARIES_CACHE_PROPERTY = "flectonepulse.e2e.libraries.cache";
    public static final String MESSAGE_YML = "plugins/FlectonePulse/message.yml";

    private FlectonePulseTestSupport() {
    }

    public static Path librariesCacheDir() {
        String configured = System.getProperty(LIBRARIES_CACHE_PROPERTY);
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured);
        }

        return Path.of(System.getProperty("user.home"), ".debugstick-cache", "flectonepulse-libraries");
    }

    public static String librariesRelativePath(Platform platform) {
        return switch (platform) {
            case FABRIC, NEOFORGE, SPONGE -> "config/flectonepulse/libraries";
            default -> "plugins/FlectonePulse/libraries";
        };
    }

    public static ServerSpec withSeededLibraries(ServerSpec spec) {
        Path cacheDir = librariesCacheDir();
        if (!Files.isDirectory(cacheDir)) {
            return spec;
        }

        return spec.toBuilder()
                .seededPath(librariesRelativePath(spec.platform()), cacheDir)
                .build();
    }

    public static void cacheDownloadedLibraries(Path workingDirectory, Platform platform) {
        Path source = workingDirectory.resolve(librariesRelativePath(platform));
        if (!Files.isDirectory(source)) {
            return;
        }

        Path cacheDir = librariesCacheDir();
        try {
            Files.createDirectories(cacheDir);
            try (Stream<Path> walk = Files.walk(source)) {
                for (Path current : walk.toList()) {
                    if (Files.isDirectory(current)) {
                        continue;
                    }

                    Path relative = source.relativize(current);
                    Path destination = cacheDir.resolve(relative);
                    if (Files.exists(destination)) {
                        continue;
                    }

                    if (destination.getParent() != null) {
                        Files.createDirectories(destination.getParent());
                    }

                    Path tempFile = Files.createTempFile(destination.getParent(), ".cache-", ".tmp");
                    try {
                        Files.copy(current, tempFile, StandardCopyOption.REPLACE_EXISTING);
                        Files.move(tempFile, destination);
                    } catch (FileAlreadyExistsException ignored) {
                        Files.deleteIfExists(tempFile);
                    } catch (IOException exception) {
                        Files.deleteIfExists(tempFile);
                        throw exception;
                    }
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to persist FlectonePulse E2E libraries cache", exception);
        }
    }

    public static Path resolvePluginJar() {
        return resolveJarProperty(PLUGIN_PROPERTY);
    }

    public static Path resolveJarProperty(String propertyName) {
        String raw = System.getProperty(propertyName);
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("System property -D" + propertyName + "=... is not set");
        }

        return Path.of(raw);
    }

    public static void updateYamlValue(TestServer server, String relativePath, String dottedKeyPath, String newValue) {
        String content = server.nativeBridge().readServerFile(relativePath);
        String updated = replaceYamlPath(content, dottedKeyPath, newValue);
        server.nativeBridge().writeServerFile(relativePath, updated);
    }

    public static ConfigSnapshot snapshotConfigs(TestServer server, String... relativePaths) {
        Map<String, String> originalContents = new LinkedHashMap<>();
        for (String relativePath : relativePaths) {
            originalContents.put(relativePath, server.nativeBridge().readServerFile(relativePath));
        }

        return () -> {
            for (Map.Entry<String, String> entry : originalContents.entrySet()) {
                server.nativeBridge().writeServerFile(entry.getKey(), entry.getValue());
            }

            reloadFlectonePulse(server);
        };
    }

    public static LocatedSlot awaitInventorySlotByName(
            MinecraftClient client,
            String nameFragment,
            Duration timeout
    ) {
        return awaitInventorySlotByName(client, inv -> !inv.titlePlain().isBlank(), nameFragment, timeout);
    }

    public static LocatedSlot awaitInventorySlotByName(
            MinecraftClient client,
            Predicate<InventoryState.OpenInventory> menuPredicate,
            String nameFragment,
            Duration timeout
    ) {
        String normalized = nameFragment.toLowerCase(Locale.ROOT);
        InventoryState.OpenInventory inventory = client.inventory().awaitOpen(
                inv -> menuPredicate.test(inv) && findSlotIndexByName(inv, normalized) >= 0,
                timeout
        );
        int slotIndex = findSlotIndexByName(inventory, normalized);
        ItemStack item = inventory.slot(slotIndex);
        if (item == null) {
            throw new IllegalStateException("Slot #" + slotIndex + " disappeared from inventory '" + inventory.titlePlain() + "'");
        }

        return new LocatedSlot(inventory.containerId(), slotIndex, item);
    }

    private static int findSlotIndexByName(InventoryState.OpenInventory inventory, String lowerNameFragment) {
        return inventory.slots().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .filter(entry -> itemDisplayNamePlain(entry.getValue()).toLowerCase(Locale.ROOT).contains(lowerNameFragment))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(-1);
    }

    private static String itemDisplayNamePlain(ItemStack item) {
        if (item == null || item.isEmpty()) {
            return "";
        }

        Optional<Component> name = item.getComponent(ComponentTypes.ITEM_NAME)
                .or(() -> item.getComponent(ComponentTypes.CUSTOM_NAME));
        return name.map(ComponentAssertions::plainText).orElse("");
    }

    public static void reloadFlectonePulse(TestServer server) {
        long logMark = server.logWatcher().markLogs();
        int errorMark = server.logWatcher().markErrors();

        server.nativeBridge().executeConsoleCommand("flectonepulse reload");
        server.logWatcher().awaitLogSince(
                logMark,
                line -> line.contains("FlectonePulse") && line.contains("reloaded"),
                Duration.ofSeconds(15),
                "FlectonePulse reload completion"
        );
        server.logWatcher().assertNoErrorsSince(errorMark);
    }

    public static String stripAnsi(String text) {
        return text == null ? "" : text.replaceAll("\\u001B\\[[;\\d]*m", "");
    }

    public static void sleepQuietly(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted during E2E test wait", exception);
        }
    }

    static String replaceYamlPath(String yaml, String dottedKeyPath, String newValue) {
        String[] segments = dottedKeyPath.split("\\.");
        String[] lines = yaml.split("\r?\n", -1);
        Deque<PathEntry> stack = new ArrayDeque<>();
        boolean replaced = false;

        Pattern keyLinePattern = Pattern.compile("^(\\s*)([A-Za-z0-9_\\-\"']+):(.*)$");

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("-")) {
                continue;
            }

            Matcher matcher = keyLinePattern.matcher(line);
            if (!matcher.matches()) {
                continue;
            }

            int indent = matcher.group(1).length();
            String key = stripQuotes(matcher.group(2));

            while (!stack.isEmpty() && stack.peek().indent >= indent) {
                stack.pop();
            }

            stack.push(new PathEntry(indent, key));

            if (matchesPath(stack, segments)) {
                lines[i] = matcher.group(1) + matcher.group(2) + ": " + newValue;
                replaced = true;
                break;
            }
        }

        if (!replaced) {
            throw new IllegalStateException("YAML path '" + dottedKeyPath + "' not found in config file");
        }

        return String.join("\n", lines);
    }

    private static boolean matchesPath(Deque<PathEntry> stack, String[] targetSegments) {
        if (stack.size() != targetSegments.length) {
            return false;
        }

        int index = targetSegments.length - 1;
        for (PathEntry entry : stack) {
            if (!entry.key.equals(targetSegments[index])) {
                return false;
            }

            index--;
        }

        return true;
    }

    private static String stripQuotes(String raw) {
        if (raw.length() >= 2 && ((raw.startsWith("\"") && raw.endsWith("\"")) || (raw.startsWith("'") && raw.endsWith("'")))) {
            return raw.substring(1, raw.length() - 1);
        }

        return raw;
    }

    public interface ConfigSnapshot extends AutoCloseable {

        @Override
        void close();
    }

    public record LocatedSlot(int containerId, int slotIndex, ItemStack item) {
    }

    private record PathEntry(int indent, String key) {
    }
}
