package net.flectone.pulse.platform.provider;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PaperItemNameProviderTest {

    private final PaperItemNameProvider provider = new PaperItemNameProvider();

    private ItemStack itemWithName(Component displayName) {
        ItemStack itemStack = mock(ItemStack.class);
        ItemMeta itemMeta = mock(ItemMeta.class);
        when(itemMeta.hasDisplayName()).thenReturn(true);
        when(itemMeta.displayName()).thenReturn(displayName);
        when(itemStack.getItemMeta()).thenReturn(itemMeta);
        return itemStack;
    }

    @Test
    void marksUnsetItalicAsFalse() {
        Component displayName = Component.text("Plain Named Sword", NamedTextColor.AQUA)
                .append(Component.text(" of Testing"));

        String json = provider.get(itemWithName(displayName));
        assertNotNull(json);

        Component parsed = GsonComponentSerializer.gson().deserialize(json);
        assertEquals(TextDecoration.State.FALSE, parsed.style().decoration(TextDecoration.ITALIC));
        assertEquals(TextDecoration.State.FALSE, parsed.children().get(0).style().decoration(TextDecoration.ITALIC));
    }

    @Test
    void keepsExplicitItalic() {
        Component displayName = Component.text("Italic Name").decorate(TextDecoration.ITALIC);

        Component parsed = GsonComponentSerializer.gson().deserialize(provider.get(itemWithName(displayName)));
        assertEquals(TextDecoration.State.TRUE, parsed.style().decoration(TextDecoration.ITALIC));
    }

    @Test
    void keepsItalicInheritedByChildren() {
        Component displayName = Component.text("Italic", NamedTextColor.RED)
                .decorate(TextDecoration.ITALIC)
                .append(Component.text(" child"));

        Component parsed = GsonComponentSerializer.gson().deserialize(provider.get(itemWithName(displayName)));
        assertEquals(TextDecoration.State.TRUE, parsed.style().decoration(TextDecoration.ITALIC));
        assertEquals(TextDecoration.State.NOT_SET, parsed.children().get(0).style().decoration(TextDecoration.ITALIC));
    }

}
