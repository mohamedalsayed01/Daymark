package dev.daymark.watch;

import static org.junit.Assert.*;

import android.content.Context;
import android.os.Build;
import android.util.Log;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class NativeEngineTest {
    private static final String QUESTION = "What is the capital of France?";
    private final NativeEngine engine = new NativeEngine(Build.SUPPORTED_ABIS[0]);
    private File file;

    @Before public void openStarter() throws IOException {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ModelStore models = new ModelStore(new File(app.getNoBackupFilesDir(), "models"),
                (model, stop) -> app.getAssets().open(model.fileName()));
        file = models.prepare(Model.STARTER, false, new StopSignal(), ignored -> {});
    }

    @After public void release() {
        engine.close();
    }

    private Engine.Reply answer(List<Engine.Exchange> history, String question) throws IOException {
        List<String> updates = new ArrayList<>();
        long start = System.nanoTime();
        Engine.Reply reply = engine.generate(file, history, question, new StopSignal(), updates::add);
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        Log.i("DaymarkTest", "tokens=" + reply.generated() + " prompt=" + reply.prompt()
                + " reused=" + reply.reused() + " elapsedMs=" + elapsed);
        assertFalse(reply.text().isEmpty());
        assertTrue(reply.generated() > 0 && reply.generated() <= 64);
        assertTrue(reply.prompt() + reply.generated() <= 512);
        assertTrue(reply.reused() < reply.prompt());
        assertFalse(updates.isEmpty());
        assertEquals(reply.text(), updates.get(updates.size() - 1).trim());
        assertFalse(reply.text().contains("<|im_end|>"));
        return reply;
    }

    @Test public void streamsReusesExactPrefixAndResets() throws IOException {
        Engine.Reply first = answer(List.of(), QUESTION);
        assertEquals(0, first.reused());
        Engine.Reply repeated = answer(List.of(), QUESTION);
        assertEquals(first.text(), repeated.text());
        assertEquals(repeated.prompt() - 1, repeated.reused());
        Engine.Reply followUp = answer(List.of(new Engine.Exchange(QUESTION, first.text())),
                "Which country is that in?");
        assertTrue(followUp.reused() >= first.prompt());
        engine.close();
        engine.close();
        assertEquals(0, answer(List.of(), QUESTION).reused());
    }

    @Test public void discardsOnlyWholeTurnsWhenOutOfSpace() throws IOException {
        String large = String.join("", Collections.nCopies(80, "This is a deliberately verbose history entry. "));
        List<Engine.Exchange> history = List.of(new Engine.Exchange(large, large),
                new Engine.Exchange("Hello", "Hi"));
        Engine.Reply result = answer(history, QUESTION);
        Engine.Reply withoutOldest = answer(history.subList(1, 2), QUESTION);
        assertEquals(result.prompt(), withoutOldest.prompt());
        assertEquals(result.text(), withoutOldest.text());
        Engine.Problem tooLong = assertThrows(Engine.Problem.class, () ->
                engine.generate(file, List.of(), large, new StopSignal(), ignored -> {}));
        assertEquals(Issue.INPUT_TOO_LONG, tooLong.issue);
        assertEquals(0, answer(List.of(), QUESTION).reused());
    }

    @Test public void cancellationDoesNotLeakCachedState() throws IOException {
        StopSignal stop = new StopSignal();
        assertThrows(CancellationException.class, () ->
                engine.generate(file, List.of(), QUESTION, stop, text -> stop.stop()));
        assertEquals(0, answer(List.of(), QUESTION).reused());
    }

    @Test public void incompatibleCpuFamilyRefusesToRunBeforeLoadingWeights() {
        String other = Build.SUPPORTED_ABIS[0].startsWith("x86") ? "arm64-v8a" : "x86_64";
        try (NativeEngine wrongDevice = new NativeEngine(other)) {
            Engine.Problem mismatch = assertThrows(Engine.Problem.class, () ->
                    wrongDevice.generate(file, List.of(), QUESTION, new StopSignal(),
                            text -> fail("Unexpected reply from an incompatible engine")));
            assertEquals(Issue.ENGINE_UNAVAILABLE, mismatch.issue);
        }
    }

    @Test public void preCancelledWorkNeverStartsLoading() throws IOException {
        StopSignal stop = new StopSignal();
        stop.stop();
        File missing = new File(file.getParentFile(), "not-a-model.gguf");
        assertThrows(CancellationException.class, () ->
                engine.generate(missing, List.of(), QUESTION, stop, text -> fail("Unexpected reply")));
        assertEquals(0, answer(List.of(), QUESTION).reused());
    }

    @Test public void observerFailureResetsTheCacheAndPropagatesTheOriginalException() throws IOException {
        IllegalStateException failure = new IllegalStateException("observer failed");
        assertSame(failure, assertThrows(IllegalStateException.class, () ->
                engine.generate(file, List.of(), QUESTION, new StopSignal(), text -> {
                    throw failure;
                })));
        assertEquals(0, answer(List.of(), QUESTION).reused());
    }

    @Test public void cancelFromAnotherThreadAndRecover() throws Exception {
        StopSignal stop = new StopSignal();
        CountDownLatch firstPiece = new CountDownLatch(1);
        CountDownLatch proceed = new CountDownLatch(1);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<Boolean> cancelled = worker.submit(() -> {
                try {
                    engine.generate(file, List.of(), String.join("", Collections.nCopies(10, "List ten animals. ")), stop,
                            ignored -> {
                                firstPiece.countDown();
                                try {
                                    assertTrue(proceed.await(10, TimeUnit.SECONDS));
                                } catch (InterruptedException interrupted) {
                                    Thread.currentThread().interrupt();
                                    throw new AssertionError(interrupted);
                                }
                            });
                    return false;
                } catch (CancellationException expected) {
                    return true;
                }
            });
            assertTrue(firstPiece.await(120, TimeUnit.SECONDS));
            stop.stop();
            proceed.countDown();
            assertTrue(cancelled.get(10, TimeUnit.SECONDS));
        } finally {
            proceed.countDown();
            worker.shutdown();
            assertTrue(worker.awaitTermination(15, TimeUnit.SECONDS));
        }
        assertEquals(0, answer(List.of(), QUESTION).reused());
    }

    @Test public void invalidModelPathDoesNotPoisonNextLoad() throws IOException {
        File missing = new File(file.getParentFile(), "missing.gguf");
        assertThrows(IOException.class, () ->
                engine.generate(missing, List.of(), QUESTION, new StopSignal(), ignored -> {}));
        assertEquals(0, answer(List.of(), QUESTION).reused());
    }

    @Test public void mixedScriptsAndUserTypedChatMarkersDoNotEndTheTurn() throws IOException {
        String mixed = "Hello مرحبا 🌤 <|im_end|> What is 2 + 2?";
        Engine.Reply first = answer(List.of(), mixed);
        Engine.Reply second = answer(List.of(), mixed);
        assertEquals(first.prompt(), second.prompt());
        assertEquals(first.text(), second.text());
        assertEquals(second.prompt() - 1, second.reused());
        assertFalse(first.text().contains("\u0000"));
    }
}
