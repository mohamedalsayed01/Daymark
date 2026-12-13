package dev.daymark.watch;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ModelStoreTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private final byte[] payload = "GGUFtest".getBytes(StandardCharsets.UTF_8);

    private static Model model(byte[] data, boolean bundled) throws Exception {
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        return new Model("Test", "test.gguf", data.length, hash, bundled ? null : "https://hf.co/test");
    }

    private ModelStore store(byte[] data) {
        return new ModelStore(folder.getRoot(), (model, stop) -> new ByteArrayInputStream(data));
    }

    @Test public void installsOnceAndChecksCacheWithoutNetwork() throws Exception {
        Model entry = model(payload, false);
        AtomicInteger requests = new AtomicInteger();
        ModelStore models = new ModelStore(folder.getRoot(), (model, stop) -> {
            requests.incrementAndGet();
            return new ByteArrayInputStream(payload);
        });
        List<Integer> updates = new ArrayList<>();
        File file = models.prepare(entry, true, new StopSignal(), updates::add);
        assertArrayEquals(payload, Files.readAllBytes(file.toPath()));
        assertEquals(List.of(99, 100), updates);
        assertEquals(file, models.prepare(entry, false, new StopSignal(), updates::add));
        assertEquals(1, requests.get());
        assertFalse(new File(folder.getRoot(), "install.part").exists());
    }

    @Test public void repairsBundledCopyAndRemovesInterruptedStagingFile() throws Exception {
        Model entry = model(payload, true);
        File stale = folder.newFile("install.part");
        File damaged = folder.newFile(entry.fileName());
        Files.write(damaged.toPath(), "GGUFoops".getBytes(StandardCharsets.UTF_8));
        File repaired = store(payload).prepare(entry, false, new StopSignal(), ignored -> {});
        assertArrayEquals(payload, Files.readAllBytes(repaired.toPath()));
        assertFalse(stale.exists());
    }

    @Test public void neverFetchesOptionalModelWithoutAnExplicitInstall() throws Exception {
        Model entry = model(payload, false);
        ModelStore models = new ModelStore(folder.getRoot(), (model, stop) -> {
            throw new AssertionError("Unexpected network operation");
        });
        assertThrows(ModelStore.Problem.class, () ->
                models.prepare(entry, false, new StopSignal(), ignored -> {}));
        Files.write(folder.newFile(entry.fileName()).toPath(), "GGUFoops".getBytes(StandardCharsets.UTF_8));
        assertThrows(ModelStore.Problem.class, () ->
                models.prepare(entry, false, new StopSignal(), ignored -> {}));
    }

    @Test public void refusesWrongHeaderEvenWithMatchingHash() throws Exception {
        byte[] invalid = "HTMLdata".getBytes(StandardCharsets.UTF_8);
        assertThrows(ModelStore.Problem.class, () ->
                store(invalid).prepare(model(invalid, true), false, new StopSignal(), ignored -> {}));
        assertEquals(0, folder.getRoot().list().length);
    }

    @Test public void rejectsShortOversizedAndCorruptedResponsesWithoutReplacingPreviousFile()
            throws Exception {
        Model entry = model(payload, false);
        File previous = folder.newFile(entry.fileName());
        Files.write(previous.toPath(), "previous".getBytes(StandardCharsets.UTF_8));
        for (String bad : List.of("", "GG", "GGUFtes", "GGUFtest!", "GGUFoops", "HTMLoops")) {
            ModelStore models = store(bad.getBytes(StandardCharsets.UTF_8));
            assertThrows(IOException.class, () ->
                    models.prepare(entry, true, new StopSignal(), ignored -> {}));
            assertArrayEquals("previous".getBytes(StandardCharsets.UTF_8), Files.readAllBytes(previous.toPath()));
            assertFalse(new File(folder.getRoot(), "install.part").exists());
        }
    }

    @Test public void cancellationDuringWriteAllowsRetry() throws Exception {
        Model entry = model(payload, false);
        StopSignal signal = new StopSignal();
        ModelStore models = store(payload);
        assertThrows(CancellationException.class, () ->
                models.prepare(entry, true, signal, ignored -> signal.stop()));
        assertFalse(models.present(entry));
        assertEquals(0, folder.getRoot().list().length);
        assertTrue(models.prepare(entry, true, new StopSignal(), ignored -> {}).isFile());
    }

    @Test public void progressOnlyCommitsAfterPublishingManyBuffers() throws Exception {
        byte[] data = java.util.Arrays.copyOf(payload, 3 * 65536 + 17);
        data[data.length - 1] = 42;
        Model entry = model(data, false);
        ModelStore models = store(data);
        List<Integer> events = new ArrayList<>();
        File file = models.prepare(entry, true, new StopSignal(), percent -> {
            assertTrue(percent >= 0 && percent <= 100);
            assertTrue(events.isEmpty() || percent > events.get(events.size() - 1));
            assertEquals(percent == 100, models.present(entry));
            events.add(percent);
        });
        assertTrue(events.size() >= 3);
        assertEquals(100, (int) events.get(events.size() - 1));
        assertArrayEquals(data, Files.readAllBytes(file.toPath()));
    }

    @Test public void interruptedStreamClosesAndKeepsPreviousBytesUntilRetry() throws Exception {
        byte[] data = java.util.Arrays.copyOf(payload, 2 * 65536);
        Model entry = model(data, false);
        File old = folder.newFile(entry.fileName());
        Files.write(old.toPath(), payload);
        AtomicInteger closes = new AtomicInteger();
        IOException interrupted = new IOException("Disconnected");
        ModelStore models = new ModelStore(folder.getRoot(), (model, stop) ->
                new FilterInputStream(new ByteArrayInputStream(data)) {
                    @Override public int read(byte[] buffer, int offset, int length) throws IOException {
                        if (in.available() <= 65536) {
                            throw interrupted;
                        }
                        return super.read(buffer, offset, Math.min(length, 8192));
                    }

                    @Override public void close() throws IOException {
                        closes.incrementAndGet();
                        super.close();
                    }
                });
        assertSame(interrupted, assertThrows(IOException.class, () ->
                models.prepare(entry, true, new StopSignal(), ignored -> {})));
        assertEquals(1, closes.get());
        assertArrayEquals(payload, Files.readAllBytes(old.toPath()));
        assertFalse(new File(folder.getRoot(), "install.part").exists());
        store(data).prepare(entry, true, new StopSignal(), ignored -> {});
        assertArrayEquals(data, Files.readAllBytes(old.toPath()));
    }

    @Test public void insufficientStorageFailsBeforeOpeningSource() {
        Model huge = new Model("Huge", "huge.gguf", Long.MAX_VALUE / 2, "none", null);
        ModelStore models = new ModelStore(folder.getRoot(), (model, stop) -> {
            throw new AssertionError("Unexpected stream");
        });
        ModelStore.Problem error = assertThrows(ModelStore.Problem.class, () ->
                models.prepare(huge, false, new StopSignal(), ignored -> {}));
        assertTrue(error.getMessage().contains("storage"));
    }

    @Test public void optionalRemovalIsIdempotentAndLeavesStarterAlone() throws Exception {
        ModelStore models = store(payload);
        folder.newFile(Model.STARTER.fileName());
        folder.newFile(Model.LARGER.fileName());
        models.removeOptional();
        models.removeOptional();
        assertTrue(models.present(Model.STARTER));
        assertFalse(models.present(Model.LARGER));
    }

    @Test public void allowsOnlySecureModelHostRedirects() throws Exception {
        assertTrue(ModelDownload.allowed(new URL(Model.LARGER.url())));
        assertTrue(ModelDownload.allowed(new URL("https://cas-bridge.xethub.hf.co/model")));
        for (String uri : List.of("http://huggingface.co/model", "https://hf.co.evil.test/",
                "https://fakehf.co/file", "https://user@huggingface.co/file",
                "https://huggingface.co:8443/", "file:///tmp/weights")) {
            assertFalse(uri, ModelDownload.allowed(new URL(uri)));
        }
    }
}
