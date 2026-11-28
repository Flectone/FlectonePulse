package net.flectone.pulse.model.entity;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.jspecify.annotations.NonNull;

public final class HytaleHeadText implements Component<EntityStore> {

    public static final HytaleHeadText INSTANCE = new HytaleHeadText();

    private static final ComponentType<EntityStore, HytaleHeadText> TYPE = EntityStore.REGISTRY.registerComponent(
            HytaleHeadText.class,
            "FlectonePulseHeadText",
            BuilderCodec.builder(HytaleHeadText.class, () -> INSTANCE).build()
    );

    private HytaleHeadText() {
    }

    public static @NonNull ComponentType<EntityStore, HytaleHeadText> getComponentType() {
        return TYPE;
    }

    @Override
    public @NonNull Component<EntityStore> clone() {
        return this;
    }

}
