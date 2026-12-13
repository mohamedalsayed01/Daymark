package dev.daymark.watch;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;

final class ModelDownload {
    private static final int TIMEOUT_MS = 15_000;
    private static final long BUDGET_NS = TimeUnit.MINUTES.toNanos(10);

    private ModelDownload() {}

    static InputStream open(Model model, StopSignal stop) throws IOException {
        URL location = new URL(model.url());
        long started = System.nanoTime();
        for (int hop = 0; hop <= 5; hop++) {
            checkBudget(stop, started);
            if (!allowed(location)) {
                throw new IOException("Unexpected model address");
            }
            HttpsURLConnection connection = (HttpsURLConnection) location.openConnection();
            boolean handedOff = false;
            try {
                connection.setConnectTimeout(TIMEOUT_MS);
                connection.setReadTimeout(TIMEOUT_MS);
                connection.setRequestProperty("Accept-Encoding", "identity");
                connection.setRequestProperty("User-Agent", "Daymark-Wear/1.0");
                connection.setUseCaches(false);
                connection.setInstanceFollowRedirects(false);
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String next = connection.getHeaderField("Location");
                    if (next == null) {
                        throw new IOException("Incomplete model redirect");
                    }
                    location = new URL(location, next);
                    continue;
                }
                if (status != 200) {
                    throw new IOException("Model host returned " + status);
                }
                long size = connection.getContentLengthLong();
                if (size != -1 && size != model.bytes()) {
                    throw new ModelStore.Problem(Issue.VERIFY_FAILED, "Unexpected model size");
                }
                InputStream stream = new FilterInputStream(connection.getInputStream()) {
                    @Override
                    public int read(byte[] buffer, int offset, int length) throws IOException {
                        checkBudget(stop, started);
                        int count = super.read(buffer, offset, length);
                        checkBudget(stop, started);
                        return count;
                    }

                    @Override
                    public int read() throws IOException {
                        checkBudget(stop, started);
                        int value = super.read();
                        checkBudget(stop, started);
                        return value;
                    }

                    @Override
                    public void close() throws IOException {
                        try {
                            super.close();
                        } finally {
                            connection.disconnect();
                        }
                    }
                };
                handedOff = true;
                return stream;
            } finally {
                if (!handedOff) {
                    connection.disconnect();
                }
            }
        }
        throw new IOException("Too many redirects");
    }

    static boolean allowed(URL location) {
        String host = location.getHost().toLowerCase(Locale.ROOT);
        return "https".equals(location.getProtocol()) && location.getUserInfo() == null
                && (location.getPort() == -1 || location.getPort() == 443)
                && (host.equals("huggingface.co") || host.endsWith(".huggingface.co")
                    || host.endsWith(".hf.co"));
    }

    private static void checkBudget(StopSignal stop, long started) throws IOException {
        stop.check();
        if (System.nanoTime() - started >= BUDGET_NS) {
            throw new IOException("Download timed out");
        }
    }
}
