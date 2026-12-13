package dev.daymark.watch;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.Test;

public class Utf8StreamTest {
    @Test public void preservesTextAcrossEveryPossibleSplit() {
        String sample = "Daymark · سؤال الساعة 🕒 東京 e\u0301.";
        byte[] bytes = sample.getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i <= bytes.length; ++i) {
            Utf8Stream stream = new Utf8Stream();
            stream.add(Arrays.copyOfRange(bytes, 0, i));
            assertTrue(sample.startsWith(stream.text()));
            stream.add(Arrays.copyOfRange(bytes, i, bytes.length));
            assertEquals(sample, stream.finish(false));
        }
    }

    @Test public void emitsNothingUntilACompleteCharacterArrives() {
        Utf8Stream stream = new Utf8Stream();
        byte[] emoji = "🌤".getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < emoji.length; i++) {
            assertEquals(i == emoji.length - 1, stream.add(new byte[]{emoji[i]}));
        }
        assertEquals("🌤", stream.finish(false));
    }

    @Test public void consecutiveTokenBoundariesKeepOnlyCompleteCharactersAtEveryCut() {
        String sample = "Aسُؤال🕰️東京Z";
        byte[] data = sample.getBytes(StandardCharsets.UTF_8);
        for (int cut = 0; cut <= data.length; ++cut) {
            Utf8Stream stream = new Utf8Stream();
            for (int i = 0; i < cut; ++i) {
                stream.add(new byte[]{data[i]});
            }
            String prefix = new String(data, 0, cut, StandardCharsets.UTF_8);
            if (prefix.endsWith("\uFFFD")) {
                prefix = prefix.substring(0, prefix.length() - 1);
            }
            assertEquals("byte " + cut, prefix, stream.finish(true));
        }
    }

    @Test public void growsWithAPartialSequenceStillBuffered() {
        Utf8Stream stream = new Utf8Stream();
        String expected = "€" + "long piece".repeat(60);
        byte[] bytes = expected.getBytes(StandardCharsets.UTF_8);
        stream.add(new byte[]{bytes[0]});
        stream.add(Arrays.copyOfRange(bytes, 1, bytes.length));
        assertEquals(expected, stream.finish(false));
    }

    @Test public void malformedBytesDoNotSuppressLaterOutput() {
        Utf8Stream stream = new Utf8Stream();
        stream.add(new byte[]{'A', (byte) 0xFF, 'Z', (byte) 0xE2});
        assertEquals("A\uFFFDZ\uFFFD", stream.finish(false));
    }

    @Test public void tokenLimitDropsOnlyTheIncompleteSuffix() {
        Utf8Stream stream = new Utf8Stream();
        stream.add(new byte[]{'A', (byte) 0xE2});
        assertEquals("A", stream.finish(true));
    }
}
