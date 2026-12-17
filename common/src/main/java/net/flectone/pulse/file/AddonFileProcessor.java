package net.flectone.pulse.file;

import net.flectone.pulse.model.file.FilePack;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Merges registered addon configs into {@link FilePack} and supplies YAML comment metadata.
 */
public interface AddonFileProcessor {

    @NonNull FilePack mergeAddons(@NonNull FilePack files);

    void initialize();

    @NonNull List<AddonDescription> getDescriptions(@NonNull Object fileResource);

    record AddonDescription(
            @NonNull String path,
            @NonNull Class<?> type,
            @Nullable String description
    ) {
    }

}
