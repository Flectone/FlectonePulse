package net.flectone.pulse.platform.provider;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jspecify.annotations.Nullable;

import java.util.List;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class PaperItemNameProvider {

    @Nullable
    public String get(ItemStack itemStack) {
        ItemMeta itemMeta = itemStack.getItemMeta();
        if (itemMeta == null) return null;
        if (!itemMeta.hasDisplayName()) return null;

        Component displayName = itemMeta.displayName();
        if (displayName == null) return null;

        return GsonComponentSerializer.gson().serialize(disableDefaultItalic(displayName, false));
    }

    /// Marks components as not italic unless the name sets italic itself or inherits it from an
    /// italic parent. Custom item names are rendered in italics by default, so an unset italic
    /// value has to be made explicit before the name is embedded in chat.
    private static Component disableDefaultItalic(Component component, boolean italicInherited) {
        TextDecoration.State state = component.style().decoration(TextDecoration.ITALIC);
        boolean italic = state == TextDecoration.State.TRUE || (state == TextDecoration.State.NOT_SET && italicInherited);

        Component result = state == TextDecoration.State.NOT_SET && !italicInherited
                ? component.decoration(TextDecoration.ITALIC, false)
                : component;

        List<Component> children = result.children().stream()
                .map(child -> disableDefaultItalic(child, italic))
                .toList();

        return result.children(children);
    }

}
