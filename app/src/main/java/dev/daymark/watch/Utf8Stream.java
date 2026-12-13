package dev.daymark.watch;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** Holds an incomplete UTF-8 sequence across token boundaries. */
final class Utf8Stream {
    private final CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE);
    private final StringBuilder text = new StringBuilder();
    private ByteBuffer pending = ByteBuffer.allocate(128);

    boolean add(byte[] bytes) {
        if (pending.remaining() < bytes.length) {
            pending.flip();
            pending = ByteBuffer.allocate(pending.remaining() + bytes.length).put(pending);
        }
        pending.put(bytes);
        return decode(false);
    }

    private boolean decode(boolean end) {
        pending.flip();
        CharBuffer chars = CharBuffer.allocate(pending.remaining() + 1);
        CoderResult result = decoder.decode(pending, chars, end);
        if (!result.isUnderflow()) {
            throw new IllegalStateException("UTF-8 decoding failed");
        }
        pending.compact();
        chars.flip();
        text.append(chars);
        return chars.hasRemaining();
    }

    String text() {
        return text.toString();
    }

    String finish(boolean limited) {
        // A token limit can cut through a character. Only publish complete characters then.
        if (!limited) {
            decode(true);
        }
        return text.toString().trim();
    }
}
