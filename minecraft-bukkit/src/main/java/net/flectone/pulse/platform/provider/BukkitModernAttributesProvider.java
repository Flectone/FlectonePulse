package net.flectone.pulse.platform.provider;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import net.flectone.pulse.resolver.ReflectionResolver;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

import java.lang.invoke.MethodHandle;

@Singleton
public class BukkitModernAttributesProvider implements BukkitAttributesProvider {

    private final ReflectionResolver reflectionResolver;
    private final @Nullable MethodHandle valueOfMethod;
    private final @Nullable Attribute armorAttribute;
    private final @Nullable Attribute attackDamageAttribute;

    @Inject
    public BukkitModernAttributesProvider(ReflectionResolver reflectionResolver) {
        this.reflectionResolver = reflectionResolver;
        this.valueOfMethod = reflectionResolver.unreflectMethod(Attribute.class, "valueOf", String.class);
        this.armorAttribute = resolveAttribute("ARMOR", "GENERIC_ARMOR", "armor", "generic.armor");
        this.attackDamageAttribute = resolveAttribute("ATTACK_DAMAGE", "GENERIC_ATTACK_DAMAGE", "attack_damage", "generic.attack_damage");
    }

    private @Nullable Attribute resolveAttribute(String modernField, String legacyField, String modernKey, String legacyKey) {
        Attribute attribute = resolveField(modernField);
        if (attribute != null) return attribute;

        attribute = resolveField(legacyField);
        if (attribute != null) return attribute;

        attribute = resolveRegistry(modernKey, legacyKey);
        if (attribute != null) return attribute;

        if (valueOfMethod != null) {
            try {
                return (Attribute) valueOfMethod.invoke(modernField);
            } catch (Throwable _) {
            }

            try {
                return (Attribute) valueOfMethod.invoke(legacyField);
            } catch (Throwable _) {
            }
        }

        return null;
    }

    private @Nullable Attribute resolveField(String name) {
        try {
            Object value = Attribute.class.getField(name).get(null);
            return value instanceof Attribute attribute ? attribute : null;
        } catch (Throwable _) {
            return null;
        }
    }

    private @Nullable Attribute resolveRegistry(String... keys) {
        try {
            Class<?> registryClass = reflectionResolver.resolveClass("org.bukkit.Registry");
            if (registryClass == null) return null;

            Object attributeRegistry = registryClass.getField("ATTRIBUTE").get(null);
            MethodHandle getMethod = reflectionResolver.unreflectMethod(attributeRegistry.getClass(), "get", NamespacedKey.class);
            if (getMethod == null) return null;

            for (String key : keys) {
                Object value = getMethod.invoke(attributeRegistry, NamespacedKey.minecraft(key));
                if (value instanceof Attribute attribute) {
                    return attribute;
                }
            }
        } catch (Throwable _) {
        }

        return null;
    }

    @Override
    public double getArmorValue(Player player) {
        if (armorAttribute == null) return 0.0;

        try {
            AttributeInstance instance = player.getAttribute(armorAttribute);
            return instance != null ? round(instance.getValue()) : 0.0;
        } catch (Exception _) {
            return 0.0;
        }
    }

    @Override
    public double getAttackDamage(Player player) {
        if (attackDamageAttribute == null) return 1.0;

        try {
            AttributeInstance instance = player.getAttribute(attackDamageAttribute);
            return instance != null ? round(instance.getValue()) : 1.0;
        } catch (Exception _) {
            return 1.0;
        }
    }

    private double round(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

}
