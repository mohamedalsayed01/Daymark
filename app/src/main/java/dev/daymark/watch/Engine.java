package dev.daymark.watch;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

/** Calls and teardown belong on one worker. StopSignal is the only cross-thread control. */
interface Engine extends AutoCloseable {
    final class Problem extends IOException {
        private static final long serialVersionUID = 1L;

        final Issue issue;

        Problem(Issue issue, Throwable cause) {
            super(issue.name(), cause);
            this.issue = issue;
        }
    }

    record Exchange(String question, String answer) {}
    record Reply(String text, int generated, int prompt, int reused, boolean limited) {}

    Reply generate(File file, List<Exchange> history, String question, StopSignal stop,
                   Consumer<String> partial) throws IOException;

    @Override
    void close();
}
