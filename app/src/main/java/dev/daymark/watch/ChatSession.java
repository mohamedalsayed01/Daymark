package dev.daymark.watch;

import java.io.File;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Main-thread state. The single worker exclusively owns the engine and verified file. */
final class ChatSession implements AutoCloseable {
    static final int INPUT_LIMIT = 240;
    static final int HISTORY_LIMIT = 4;

    enum Phase { STARTING, IDLE, PREPARING, GENERATING, VERIFYING, INSTALLING, REMOVING }

    record Turn(String question, String text, QuickTools.Result tool, Engine.Reply reply,
                long firstMillis, long elapsedMillis) {}

    record State(Phase phase, Model selected, boolean optionalPresent, int progress,
                 List<Turn> turns, String question, String partial, Issue error, Issue modelError) {
        boolean asking() {
            return phase == Phase.PREPARING || phase == Phase.GENERATING;
        }

        boolean busy() {
            return phase != Phase.IDLE;
        }

        boolean canStop() {
            return asking() || phase == Phase.INSTALLING || phase == Phase.VERIFYING;
        }
    }

    @FunctionalInterface
    private interface Task {
        void run(StopSignal stop) throws IOException;
    }

    interface Models {
        boolean present(Model model);
        void cleanPartial() throws IOException;
        void removeOptional() throws IOException;
        File prepare(Model model, boolean download, StopSignal stop, IntConsumer progress)
                throws IOException;
    }

    private final Executor worker;
    private final Executor main;
    private final Models store;
    private final Engine engine;
    private final Consumer<Model> remember;
    // Immutable between commits so progress updates can share the previous snapshot.
    private List<Turn> turns = List.of();
    private Runnable listener;
    private StopSignal active;
    private boolean closed;
    private Model selected;
    private boolean optionalPresent;
    private Phase phase = Phase.STARTING;
    private int progress;
    private String question = "";
    private String partial = "";
    private Issue error = Issue.NONE;
    private Issue modelError = Issue.NONE;

    // Only accessed by the serial worker. Never reuse a path across releases or replacements.
    private File verified;

    ChatSession(Executor worker, Executor main, Models store, Engine engine,
                Model preferred, Consumer<Model> remember) {
        this.worker = worker;
        this.main = main;
        this.store = store;
        this.engine = engine;
        this.remember = remember;
        selected = preferred;
        launch(Phase.STARTING, stop -> {
            boolean installed = store.present(Model.LARGER);
            store.cleanPartial();
            post(stop, () -> {
                optionalPresent = installed;
                if (!installed && selected == Model.LARGER) {
                    select(Model.STARTER);
                }
                finish();
            });
        });
    }

    State state() {
        return new State(phase, selected, optionalPresent, progress, turns,
                question, partial, error, modelError);
    }

    void listen(Runnable onChange) {
        listener = onChange;
        notifyChange();
    }

    private void notifyChange() {
        if (listener != null) {
            listener.run();
        }
    }

    // Some keyboards and recognizers wrap Arabic text in invisible direction marks.
    // Keep all characters inside a question intact, including emoji joiners.
    static String trimInput(String input) {
        int begin = 0;
        int end = input.length();
        while (begin < end && padding(input.charAt(begin))) {
            ++begin;
        }
        while (end > begin && padding(input.charAt(end - 1))) {
            --end;
        }
        return input.substring(begin, end);
    }

    private static boolean padding(char value) {
        return value <= ' ' || Character.isSpaceChar(value) || Character.getType(value) == Character.FORMAT;
    }

    boolean ask(String input, Clock clock, int battery, boolean use24Hour) {
        String text = trimInput(input);
        if (closed || active != null || text.isEmpty() || text.length() > INPUT_LIMIT) {
            return false;
        }
        clearPending();
        QuickTools.Result result = QuickTools.match(text, clock, battery, use24Hour);
        if (result != null) {
            complete(new Turn(text, result.text(), result, null, 0, 0));
            return true;
        }
        question = text;
        Model model = selected;
        List<Engine.Exchange> history = new ArrayList<>();
        for (Turn turn : turns) {
            if (turn.reply() != null) {
                history.add(new Engine.Exchange(turn.question(), turn.text()));
            }
        }
        launch(Phase.PREPARING, stop -> generate(stop, model, text, history));
        return true;
    }

    private void generate(StopSignal stop, Model model, String text, List<Engine.Exchange> history)
            throws IOException {
        long started = System.nanoTime();
        if (verified == null || !verified.getName().equals(model.fileName())) {
            verified = store.prepare(model, false, stop, percent -> progress(stop, percent));
        }
        stop.check();
        post(stop, () -> {
            phase = Phase.GENERATING;
            notifyChange();
        });
        long[] first = {-1};
        Engine.Reply answer = engine.generate(verified, history, text, stop, update -> {
            if (first[0] < 0) {
                first[0] = elapsed(started);
            }
            post(stop, () -> {
                partial = update;
                notifyChange();
            });
        });
        stop.check();
        if (trimInput(answer.text()).isEmpty()) {
            throw new Engine.Problem(Issue.EMPTY_REPLY, null);
        }
        Turn turn = new Turn(text, answer.text(), null, answer, first[0], elapsed(started));
        post(stop, () -> complete(turn));
    }

    private static long elapsed(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    private void complete(Turn turn) {
        int begin = turns.size() == HISTORY_LIMIT ? 1 : 0;
        List<Turn> next = new ArrayList<>(HISTORY_LIMIT);
        next.addAll(turns.subList(begin, turns.size()));
        next.add(turn);
        turns = Collections.unmodifiableList(next);
        clearPending();
        finish();
    }

    boolean choose(Model model, boolean download) {
        if (closed || active != null || (model != Model.STARTER && model != Model.LARGER)) {
            return false;
        }
        modelError = Issue.NONE;
        launch(download ? Phase.INSTALLING : Phase.VERIFYING, stop -> {
            File prepared = store.prepare(model, download, stop, percent -> progress(stop, percent));
            stop.check();
            release();
            verified = prepared;
            post(stop, () -> {
                if (model == Model.LARGER) {
                    optionalPresent = true;
                }
                select(model);
                finish();
            });
        });
        return true;
    }

    private void select(Model model) {
        if (selected != model) {
            selected = model;
            turns = List.of();
            clearPending();
            remember.accept(model);
        }
    }

    boolean removeOptional() {
        if (closed || active != null) {
            return false;
        }
        modelError = Issue.NONE;
        launch(Phase.REMOVING, stop -> {
            release();
            store.removeOptional();
            post(stop, () -> {
                optionalPresent = false;
                select(Model.STARTER);
                finish();
            });
        });
        return true;
    }

    private void launch(Phase next, Task task) {
        phase = next;
        progress = 0;
        StopSignal stop = new StopSignal();
        active = stop;
        notifyChange();
        worker.execute(() -> {
            try {
                stop.check();
                task.run(stop);
            } catch (CancellationException cancelled) {
                release();
                post(stop, () -> fail(next == Phase.PREPARING
                        ? Issue.REPLY_STOPPED : Issue.INSTALL_STOPPED));
            } catch (IOException | RuntimeException | LinkageError failure) {
                release();
                Issue issue = classify(next, failure);
                post(stop, () -> fail(issue));
            }
        });
    }

    private static Issue classify(Phase phase, Throwable failure) {
        if (failure instanceof LinkageError) {
            return Issue.ENGINE_UNAVAILABLE;
        }
        if (failure instanceof ModelStore.Problem problem) {
            return problem.issue;
        }
        if (failure instanceof Engine.Problem problem) {
            return problem.issue;
        }
        return switch (phase) {
            case INSTALLING -> Issue.DOWNLOAD_FAILED;
            case REMOVING -> Issue.REMOVE_FAILED;
            case STARTING, VERIFYING -> Issue.STORAGE_FAILED;
            default -> Issue.REPLY_FAILED;
        };
    }

    private void progress(StopSignal stop, int percent) {
        post(stop, () -> {
            progress = percent;
            notifyChange();
        });
    }

    private void post(StopSignal stop, Runnable action) {
        main.execute(() -> {
            if (active == stop && !closed) {
                action.run();
            }
        });
    }

    private void fail(Issue message) {
        if (state().asking()) {
            error = message;
        } else {
            modelError = message;
        }
        finish();
    }

    private void finish() {
        phase = Phase.IDLE;
        active = null;
        progress = 0;
        notifyChange();
    }

    void stop() {
        State current = state();
        if (!current.canStop()) {
            return;
        }
        active.stop();
        worker.execute(() -> {
            release();
            if (!current.asking()) {
                boolean installed = store.present(Model.LARGER);
                main.execute(() -> {
                    // A new question may already be active. Keep the catalog accurate
                    // without replacing its progress UI. File operations are serial.
                    if (!closed && optionalPresent != installed) {
                        optionalPresent = installed;
                        if (active == null) {
                            notifyChange();
                        }
                    }
                });
            }
        });
        fail(current.asking() ? Issue.REPLY_STOPPED : Issue.INSTALL_STOPPED);
    }

    void reset() {
        if (closed || (active != null && !state().asking())) {
            return;
        }
        if (active != null) {
            active.stop();
        }
        turns = List.of();
        clearPending();
        worker.execute(this::release);
        finish();
    }

    private void clearPending() {
        question = "";
        partial = "";
        error = Issue.NONE;
    }

    void background() {
        if (closed) {
            return;
        }
        if (state().canStop()) {
            stop();
        } else {
            worker.execute(this::release);
        }
    }

    private void release() {
        engine.close();
        verified = null;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        listener = null;
        if (active != null && phase != Phase.REMOVING) {
            active.stop();
        }
        turns = List.of();
        clearPending();
        worker.execute(this::release);
        finish();
    }
}
