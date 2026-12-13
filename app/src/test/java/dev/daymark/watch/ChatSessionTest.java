package dev.daymark.watch;

import static org.junit.Assert.*;

import java.io.File;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import org.junit.Test;

public class ChatSessionTest {
    private static final class Queue implements Executor {
        private final ArrayDeque<Runnable> tasks = new ArrayDeque<>();

        @Override public void execute(Runnable task) {
            tasks.add(task);
        }

        void drain() {
            while (!tasks.isEmpty()) {
                tasks.remove().run();
            }
        }
    }

    private static final class TestModels implements ChatSession.Models {
        boolean installed;
        boolean fail;
        boolean failDelete;
        int opens;

        @Override public boolean present(Model model) {
            return installed;
        }

        @Override public void cleanPartial() {
            // In-memory fixture has no partial files.
        }

        @Override public void removeOptional() throws IOException {
            if (failDelete) {
                throw new IOException("test storage failure");
            }
            installed = false;
        }

        @Override public File prepare(Model model, boolean download, StopSignal stop,
                                      IntConsumer progress) throws IOException {
            opens++;
            stop.check();
            progress.accept(50);
            if (fail) {
                throw new ModelStore.Problem(Issue.VERIFY_FAILED, "Verification failed.");
            }
            if (download) {
                installed = true;
            }
            return new File(model.fileName());
        }
    }

    private static final class TestEngine implements Engine {
        List<Exchange> history;
        Issue problem = Issue.NONE;
        boolean fail;
        boolean empty;
        boolean loaded;
        int calls;
        int closed;
        Runnable afterFirst;

        @Override public Reply generate(File file, List<Exchange> previous, String question,
                                        StopSignal stop, Consumer<String> partial) throws IOException {
            calls++;
            if (problem != Issue.NONE) {
                throw new Problem(problem, null);
            }
            loaded = true;
            history = previous;
            partial.accept("First");
            if (afterFirst != null) {
                afterFirst.run();
            }
            stop.check();
            if (fail) {
                throw new IOException("Private system error");
            }
            return new Reply(empty ? "  " : "First " + question, 2, 24, 0, false);
        }

        @Override public void close() {
            loaded = false;
            closed++;
        }
    }

    private final Queue worker = new Queue();
    private final Queue main = new Queue();
    private final TestEngine engine = new TestEngine();
    private final TestModels models = new TestModels();
    private final List<Model> preferences = new ArrayList<>();
    private final ChatSession session = new ChatSession(worker, main, models, engine,
            Model.STARTER, preferences::add);

    private void drain() {
        worker.drain();
        main.drain();
    }

    private boolean ask(String input) {
        return session.ask(input, Clock.systemUTC(), 80, true);
    }

    @Test public void streamsThenCommitsExactlyOneTurn() {
        assertFalse(ask("too early"));
        drain();
        List<String> updates = new ArrayList<>();
        session.listen(() -> updates.add(session.state().partial()));
        assertTrue(ask("  Hello  "));
        assertFalse(ask("double tap"));
        assertEquals(ChatSession.Phase.PREPARING, session.state().phase());
        drain();
        assertTrue(updates.contains("First"));
        assertEquals(1, session.state().turns().size());
        ChatSession.Turn turn = session.state().turns().get(0);
        assertEquals("Hello", turn.question());
        assertEquals("First Hello", turn.text());
        assertEquals(2, turn.reply().generated());
        assertEquals(1, engine.calls);
        assertFalse(session.state().busy());
    }

    @Test public void emptyAndOverlongTextAreRejected() {
        drain();
        assertFalse(ask("   "));
        assertFalse(ask("x".repeat(241)));
        assertTrue(ask("x".repeat(240)));
        drain();
        assertEquals(1, engine.calls);
    }

    @Test public void invisiblePaddingDoesNotBecomeAPromptOrConsumeTheInputBudget() {
        drain();
        assertFalse(ask("\u00a0\u061c\u200f\u200b\u202f\u3000"));
        assertEquals(0, engine.calls);
        assertTrue(ask("\u200f١٢ ضرب ٨\u200e"));
        assertEquals("٩٦", session.state().turns().get(0).text());
        String question = "👩‍💻" + "س".repeat(235);
        assertEquals(ChatSession.INPUT_LIMIT, question.length());
        assertTrue(ask("\u00a0" + question + "\u202f"));
        drain();
        assertEquals(question, session.state().turns().get(1).question());
        assertFalse(ask(question + "س"));
    }

    @Test public void localToolsBypassModelAndNeverEnterChatPrompt() {
        drain();
        assertTrue(ask("timer 1m"));
        assertEquals(60, session.state().turns().get(0).tool().seconds());
        assertEquals(0, models.opens);
        assertEquals(0, engine.calls);
        ask("First question");
        drain();
        assertTrue(engine.history.isEmpty());
        ask("1/0");
        ask("Second question");
        drain();
        assertEquals(List.of(new Engine.Exchange("First question", "First First question")), engine.history);
        assertEquals(1, models.opens);
    }

    @Test public void unmatchedArabicQuestionsReachTheModelUnchanged() {
        drain();
        assertTrue(ask("٣٢ فهرنهايت إلى مئوي"));
        assertEquals(0, engine.calls);
        String question = "أين أقرب مدينة إلى الأهرامات؟";
        assertTrue(ask(question));
        drain();
        assertTrue(engine.history.isEmpty());
        assertEquals(question, session.state().turns().get(1).question());
        assertEquals("First " + question, session.state().turns().get(1).text());
    }

    @Test public void keepsOnlyFourCompleteTurns() {
        drain();
        for (int i = 0; i < 10; ++i) {
            ask("test " + i);
            drain();
        }
        assertEquals(4, engine.history.size());
        assertEquals("test 5", engine.history.get(0).question());
        assertEquals(4, session.state().turns().size());
        assertEquals("test 6", session.state().turns().get(0).question());
    }

    @Test public void retainedSnapshotsCannotMutateOrObserveLaterTurns() {
        drain();
        ask("2 + 3");
        List<ChatSession.Turn> snapshot = session.state().turns();
        assertThrows(UnsupportedOperationException.class, snapshot::clear);
        ask("4 + 5");
        assertEquals(1, snapshot.size());
        session.reset();
        assertTrue(session.state().turns().isEmpty());
        assertEquals("5", snapshot.get(0).text());
    }

    @Test public void stopBeforeModelLoadingThenRetryImmediately() {
        drain();
        ask("old");
        session.stop();
        assertEquals("old", session.state().question());
        assertEquals(Issue.REPLY_STOPPED, session.state().error());
        assertTrue(ask("new"));
        drain();
        assertEquals(1, engine.calls);
        assertEquals(1, models.opens);
        assertEquals("new", session.state().turns().get(0).question());
    }

    @Test public void stopAfterWorkerFinishesDiscardsAlreadyQueuedResults() {
        drain();
        ask("stale");
        worker.drain();
        session.stop();
        ask("live");
        main.drain();
        assertEquals("", session.state().partial());
        assertEquals("live", session.state().question());
        drain();
        assertEquals(1, session.state().turns().size());
        assertEquals("live", session.state().turns().get(0).question());
        assertTrue(engine.history.isEmpty());
    }

    @Test public void backgroundDuringGenerationPreservesPriorHistoryOnly() {
        drain();
        ask("first");
        drain();
        engine.afterFirst = () -> {
            main.drain();
            session.background();
        };
        ask("unfinished");
        drain();
        assertEquals("First", session.state().partial());
        assertFalse(engine.loaded);
        assertEquals(1, session.state().turns().size());
        engine.afterFirst = null;
        ask("resume");
        drain();
        assertEquals(1, engine.history.size());
        assertEquals("first", engine.history.get(0).question());
    }

    @Test public void resetDuringGenerationIsTerminalForOldCallbacks() {
        drain();
        ask("old");
        worker.drain();
        session.reset();
        drain();
        assertTrue(session.state().turns().isEmpty());
        assertEquals("", session.state().question());
        assertFalse(engine.loaded);
        assertTrue(ask("fresh"));
        drain();
        assertTrue(engine.history.isEmpty());
    }

    @Test public void failureAndEmptyOutputAreRetryableAndPrivate() {
        drain();
        engine.fail = true;
        ask("retry");
        drain();
        assertFalse(engine.loaded);
        assertEquals(Issue.REPLY_FAILED, session.state().error());
        assertFalse(session.state().toString().contains("Private"));
        assertTrue(session.state().turns().isEmpty());
        engine.fail = false;
        engine.empty = true;
        ask("retry");
        drain();
        assertEquals(Issue.EMPTY_REPLY, session.state().error());
        engine.empty = false;
        ask("retry");
        drain();
        assertEquals(1, session.state().turns().size());
        assertEquals(Issue.NONE, session.state().error());
    }

    @Test public void unavailableEngineDoesNotBlockToolsOrCommitAQuestion() {
        drain();
        engine.problem = Issue.ENGINE_UNAVAILABLE;
        assertTrue(ask("Question"));
        drain();
        assertEquals(Issue.ENGINE_UNAVAILABLE, session.state().error());
        assertFalse(session.state().busy());
        assertTrue(session.state().turns().isEmpty());
        assertTrue(ask("8 x 9"));
        assertEquals(1, engine.calls);
        assertEquals(Issue.NONE, session.state().error());
        assertEquals("72", session.state().turns().get(0).text());
    }

    @Test public void failedInstallPreservesSelectionAndChatThenSuccessfulSwitchClearsBoth() {
        drain();
        ask("starter");
        drain();
        models.fail = true;
        assertTrue(session.choose(Model.LARGER, true));
        assertFalse(session.choose(Model.LARGER, true));
        assertFalse(ask("busy"));
        drain();
        assertEquals(Model.STARTER, session.state().selected());
        assertEquals(Issue.VERIFY_FAILED, session.state().modelError());
        assertEquals(1, session.state().turns().size());
        assertTrue(preferences.isEmpty());
        models.fail = false;
        session.choose(Model.LARGER, true);
        drain();
        assertTrue(session.state().optionalPresent());
        assertEquals(Model.LARGER, session.state().selected());
        assertTrue(session.state().turns().isEmpty());
        ask("now using larger");
        drain();
        assertTrue(session.removeOptional());
        drain();
        assertFalse(engine.loaded);
        assertFalse(session.state().optionalPresent());
        assertEquals(Model.STARTER, session.state().selected());
        assertEquals(List.of(Model.LARGER, Model.STARTER), preferences);
    }

    @Test public void stopAfterRenameRechecksFileWithoutSelectingIt() {
        drain();
        session.choose(Model.LARGER, true);
        worker.drain();
        session.stop();
        drain();
        assertEquals(Model.STARTER, session.state().selected());
        assertTrue(session.state().optionalPresent());
        assertTrue(preferences.isEmpty());
    }

    @Test public void queuedQuestionDoesNotLoseACompletedButUnselectedInstall() {
        drain();
        assertTrue(session.choose(Model.LARGER, true));
        worker.drain();
        session.stop();
        assertTrue(ask("Next question"));
        drain();
        assertEquals(Model.STARTER, session.state().selected());
        assertTrue(session.state().optionalPresent());
        assertEquals("Next question", session.state().turns().get(0).question());
        assertTrue(preferences.isEmpty());
    }

    @Test public void cancellingVerificationPreservesExistingChatAndItsModel() {
        drain();
        ask("keep this");
        drain();
        session.choose(Model.LARGER, false);
        session.background();
        drain();
        assertEquals(Model.STARTER, session.state().selected());
        assertEquals("keep this", session.state().turns().get(0).question());
        assertEquals(Issue.INSTALL_STOPPED, session.state().modelError());
        assertFalse(engine.loaded);
        assertTrue(preferences.isEmpty());
    }

    @Test public void missingPreferredModelAtRestartFallsBackToStarter() {
        ChatSession restarted = new ChatSession(worker, main, models, engine,
                Model.LARGER, preferences::add);
        drain();
        assertEquals(Model.STARTER, restarted.state().selected());
        assertEquals(List.of(Model.STARTER), preferences);
    }

    @Test public void failedRemovalRetainsModelAndConversationUntilDeletionSucceeds() {
        drain();
        session.choose(Model.LARGER, true);
        drain();
        ask("keep this until removal succeeds");
        drain();
        models.failDelete = true;
        assertTrue(session.removeOptional());
        assertFalse(ask("busy"));
        drain();
        assertEquals(Issue.REMOVE_FAILED, session.state().modelError());
        assertEquals(Model.LARGER, session.state().selected());
        assertTrue(session.state().optionalPresent());
        assertEquals(1, session.state().turns().size());
        assertEquals(List.of(Model.LARGER), preferences);
        models.failDelete = false;
        assertTrue(session.removeOptional());
        drain();
        assertEquals(Issue.NONE, session.state().modelError());
        assertEquals(Model.STARTER, session.state().selected());
        assertTrue(session.state().turns().isEmpty());
        assertFalse(session.state().optionalPresent());
    }

    @Test public void removalSurvivesCloseAndNextSessionReconcilesThePreference() {
        drain();
        session.choose(Model.LARGER, true);
        drain();
        assertTrue(session.removeOptional());
        session.close();
        ChatSession next = new ChatSession(worker, main, models, engine,
                Model.LARGER, preferences::add);
        drain();
        assertFalse(models.installed);
        assertEquals(Model.STARTER, next.state().selected());
        assertEquals(List.of(Model.LARGER, Model.STARTER), preferences);
    }

    @Test public void closePreventsCallbacksAndFurtherWork() {
        drain();
        AtomicInteger renders = new AtomicInteger();
        session.listen(renders::incrementAndGet);
        ask("secret");
        worker.drain();
        int before = renders.get();
        session.close();
        session.close();
        drain();
        assertFalse(engine.loaded);
        assertEquals(before, renders.get());
        assertFalse(ask("late"));
        assertFalse(session.choose(Model.LARGER, true));
        assertTrue(session.state().turns().isEmpty());
    }

    @Test public void stopHookRunsOnceAndCannotRunAfterDetachment() {
        AtomicInteger writes = new AtomicInteger();
        StopSignal signal = new StopSignal();
        signal.attach(writes::incrementAndGet);
        signal.stop();
        signal.stop();
        signal.detach();
        assertEquals(1, writes.get());
        assertThrows(CancellationException.class, () -> signal.attach(writes::incrementAndGet));
        StopSignal detached = new StopSignal();
        detached.attach(writes::incrementAndGet);
        detached.detach();
        detached.stop();
        assertEquals(1, writes.get());
    }
}
