package dev.daymark.watch;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

final class NativeEngine implements Engine {
    // Created by JNI when even the current question would crowd out the reply.
    private static final class QuestionTooLong extends IOException {
        private static final long serialVersionUID = 1L;

        QuestionTooLong(String message) {
            super(message);
        }
    }

    private final boolean x86Device;
    private long handle;
    private File loaded;

    NativeEngine(String preferredAbi) {
        x86Device = preferredAbi.startsWith("x86");
    }

    @Override
    public Reply generate(File file, List<Exchange> history, String question, StopSignal stop,
                          Consumer<String> partial) throws IOException {
        stop.check();
        if (!file.equals(loaded)) {
            close();
            System.loadLibrary("daymark");
            handle = create(x86Device);
            if (handle == 0) {
                throw new Problem(Issue.ENGINE_UNAVAILABLE, null);
            }
            loaded = file;
        }
        byte[][] messages = new byte[history.size() * 2 + 1][];
        int index = 0;
        for (Exchange exchange : history) {
            messages[index++] = exchange.question().getBytes(StandardCharsets.UTF_8);
            messages[index++] = exchange.answer().getBytes(StandardCharsets.UTF_8);
        }
        messages[index] = question.getBytes(StandardCharsets.UTF_8);
        Sink sink = new Sink(partial, stop);
        begin(handle);
        long active = handle;
        stop.attach(() -> cancel(active));
        try {
            int[] stats = run(handle, file.getAbsolutePath().getBytes(StandardCharsets.UTF_8),
                    messages, sink);
            stop.check();
            boolean limited = stats[3] != 0;
            String answer = sink.stream.finish(limited);
            if (answer.isEmpty()) {
                throw new Problem(Issue.EMPTY_REPLY, null);
            }
            return new Reply(answer, stats[0], stats[1], stats[2], limited);
        } catch (InterruptedIOException timeout) {
            stop.check();
            throw new Problem(Issue.TIMEOUT, timeout);
        } catch (QuestionTooLong oversized) {
            stop.check();
            throw new Problem(Issue.INPUT_TOO_LONG, oversized);
        } catch (IOException failure) {
            stop.check();
            throw failure;
        } finally {
            stop.detach();
        }
    }

    @Override
    public void close() {
        if (handle != 0) {
            destroy(handle);
            handle = 0;
            loaded = null;
        }
    }

    private static final class Sink {
        final Utf8Stream stream = new Utf8Stream();
        private final Consumer<String> partial;
        private final StopSignal stop;

        Sink(Consumer<String> partial, StopSignal stop) {
            this.partial = partial;
            this.stop = stop;
        }

        // Called synchronously by the native worker for each non-empty token piece.
        private void onBytes(byte[] bytes) {
            stop.check();
            if (stream.add(bytes)) {
                partial.accept(stream.text());
            }
        }
    }

    private static native long create(boolean x86Device) throws IOException;
    private static native void begin(long handle);
    private static native void cancel(long handle);
    private static native int[] run(long handle, byte[] path, byte[][] messages, Sink sink)
            throws IOException;
    private static native void destroy(long handle);
}
