package net.flectone.pulse.constant;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Core YAML file where an addon stores its section under {@code addons.<key>}.
 *
 * @author TheFaser
 * @since 1.16.0
 */
@Getter
@RequiredArgsConstructor
public enum AddonFileTarget {

    COMMAND(FilePath.COMMAND),
    CONFIG(FilePath.CONFIG),
    INTEGRATION(FilePath.INTEGRATION),
    MESSAGE(FilePath.MESSAGE),
    PERMISSION(FilePath.PERMISSION);

    private final FilePath filePath;

    /**
     * Relative YAML path inside the plugin folder.
     *
     * @return the relative path
     */
    public String getPath() {
        return filePath.getPath();
    }

}
