package net.flectone.pulse.module.message.vanilla.extractor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.hypixel.hytale.protocol.BoolParamValue;
import com.hypixel.hytale.protocol.DoubleParamValue;
import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.protocol.IntParamValue;
import com.hypixel.hytale.protocol.LongParamValue;
import com.hypixel.hytale.protocol.ParamValue;
import com.hypixel.hytale.protocol.StringParamValue;
import java.util.LinkedHashMap;
import java.util.Map;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.service.FPlayerService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("HytaleComponentExtractor")
class HytaleComponentExtractorTest {

    @Test
    @DisplayName("should extract translation keys by precedence and resolve typed params and known players")
    void shouldExtractKeysAndTypedParamsResolvingKnownPlayers() {
        // given
        FPlayerService fPlayerService = mock(FPlayerService.class);
        FPlayer alice = mock(FPlayer.class);
        given(alice.isUnknown()).willReturn(false);
        given(fPlayerService.getFPlayer("Alice")).willReturn(alice);
        given(fPlayerService.getFPlayer("UnknownMob")).willReturn(FPlayer.UNKNOWN);

        HytaleComponentExtractor extractor = new HytaleComponentExtractor(mock(FileFacade.class), fPlayerService);

        FormattedMessage childWithKey = new FormattedMessage();
        childWithKey.messageId = "death.attack.fall";
        FormattedMessage wrapper = new FormattedMessage();
        wrapper.children = new FormattedMessage[]{new FormattedMessage(), childWithKey};

        FormattedMessage root = new FormattedMessage();
        root.messageId = "server.death";

        FormattedMessage childText = new FormattedMessage();
        childText.rawText = "Sword";
        root.children = new FormattedMessage[]{childText};

        FormattedMessage paramMsg = new FormattedMessage();
        paramMsg.messageId = "item.blade";
        root.messageParams = new LinkedHashMap<>();
        root.messageParams.put("weapon", paramMsg);

        Map<String, ParamValue> params = new LinkedHashMap<>();
        params.put("killer", new StringParamValue("Alice"));
        params.put("mob", new StringParamValue("UnknownMob"));
        params.put("empty", new StringParamValue(""));
        params.put("dmg", new IntParamValue(12));
        params.put("ts", new LongParamValue(9999999999L));
        params.put("dist", new DoubleParamValue(4.5));
        params.put("crit", new BoolParamValue(true));
        root.params = params;

        // when
        String nullKey = extractor.extractTranslationKey(null);
        String nestedKey = extractor.extractTranslationKey(wrapper);
        Map<Integer, Object> extracted = extractor.extractArguments(root);

        // then
        assertNull(nullKey);
        assertEquals("death.attack.fall", nestedKey);
        assertEquals("Sword", extracted.get(0));
        assertEquals("item.blade", extracted.get(1));
        assertEquals(alice, extracted.get(2));
        assertEquals("UnknownMob", extracted.get(3));
        assertEquals("", extracted.get(4));
        assertEquals(12, extracted.get(5));
        assertEquals(9999999999L, extracted.get(6));
        assertEquals(4.5, extracted.get(7));
        assertEquals(true, extracted.get(8));
    }
}
