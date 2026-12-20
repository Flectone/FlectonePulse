package net.flectone.pulse.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.hypixel.hytale.protocol.Color;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("HytaleMessageUtil")
class HytaleMessageUtilTest {

    @Test
    @DisplayName("should find nested colors, default to white, and convert hex strings to signed bytes")
    void shouldFindNestedColorDefaultToWhiteAndConvertHexToSignedBytes() {
        // given
        HytaleMessageUtil util = new HytaleMessageUtil();
        Component plain = Component.text("plain");
        Component nested = Component.text("outer")
                .append(Component.text("inner").append(Component.text("deep", TextColor.color(0x12, 0xAB, 0xFF))));

        // when
        String plainHex = util.findFirstColor(plain);
        String nestedHex = util.findFirstColor(nested);
        Color nestedColor = util.toColor(nested);
        Color withoutHash = util.toColor("FF8000");

        // then
        assertEquals("#FFFFFF", plainHex);
        assertEquals("#12ABFF", nestedHex);
        assertEquals((byte) 0x12, nestedColor.red);
        assertEquals((byte) 0xAB, nestedColor.green);
        assertEquals((byte) 0xFF, nestedColor.blue);
        assertEquals((byte) 0xFF, withoutHash.red);
        assertEquals((byte) 0x80, withoutHash.green);
        assertEquals((byte) 0x00, withoutHash.blue);
    }
}
