package dev.daymark.watch;

import java.util.concurrent.CancellationException;

/** A single operation. Removing a hook waits for any in-flight atomic native write. */
final class StopSignal {
    private volatile boolean stopped;
    private Runnable hook;

    synchronized void stop() {
        if (stopped) {
            return;
        }
        stopped = true;
        if (hook != null) {
            hook.run();
        }
    }

    synchronized void attach(Runnable callback) {
        check();
        if (hook != null) {
            throw new IllegalStateException("Stop hook already attached");
        }
        hook = callback;
    }

    synchronized void detach() {
        hook = null;
    }

    void check() {
        if (stopped) {
            throw new CancellationException("Stopped");
        }
    }
}
