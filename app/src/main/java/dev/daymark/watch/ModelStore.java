package dev.daymark.watch;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.IntConsumer;

/** All access is serialized with inference. The UI can only choose catalog entries. */
final class ModelStore implements ChatSession.Models {
    interface Source {
        InputStream open(Model model, StopSignal stop) throws IOException;
    }

    static final class Problem extends IOException {
        private static final long serialVersionUID = 1L;

        final Issue issue;

        Problem(Issue issue, String message) {
            super(message);
            this.issue = issue;
        }
    }

    private static final int GGUF = 0x47475546;
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final long SPACE_RESERVE = 16L * 1024 * 1024;

    private final File directory;
    private final Source source;

    ModelStore(File directory, Source source) {
        this.directory = directory;
        this.source = source;
    }

    private File file(Model model) {
        return new File(directory, model.fileName());
    }

    @Override
    public boolean present(Model model) {
        return file(model).isFile();
    }

    @Override
    public void cleanPartial() throws IOException {
        Files.deleteIfExists(partial().toPath());
    }

    private File partial() {
        return new File(directory, "install.part");
    }

    @Override
    public void removeOptional() throws IOException {
        Files.deleteIfExists(file(Model.LARGER).toPath());
    }

    @Override
    public File prepare(Model model, boolean allowDownload, StopSignal stop, IntConsumer progress)
            throws IOException {
        stop.check();
        Files.createDirectories(directory.toPath());
        cleanPartial();
        File target = file(model);
        if (target.isFile() && target.length() == model.bytes()) {
            try (InputStream stored = new FileInputStream(target)) {
                if (validate(stored, null, model, stop, ignored -> {})) {
                    return target;
                }
            }
        }
        if (!model.bundled() && !allowDownload) {
            throw new Problem(Issue.MODEL_MISSING, "Missing or damaged model");
        }
        // Deliberately leave other apps' caches alone when this watch is short on space.
        @SuppressWarnings("UsableSpace")
        long usable = directory.getUsableSpace();
        if (usable < model.bytes() + SPACE_RESERVE) {
            throw new Problem(Issue.NO_SPACE, "Insufficient storage");
        }
        stop.check();
        File stage = partial();
        try {
            try (InputStream input = source.open(model, stop);
                 FileOutputStream output = new FileOutputStream(stage)) {
                if (!validate(input, output, model, stop, progress)) {
                    throw new Problem(Issue.VERIFY_FAILED, "Model verification failed");
                }
                output.getFD().sync();
            }
            stop.check();
            Files.move(stage.toPath(), target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            progress.accept(100);
            return target;
        } finally {
            cleanPartial();
        }
    }

    private static boolean validate(InputStream input, FileOutputStream output, Model model,
                                    StopSignal stop, IntConsumer progress) throws IOException {
        MessageDigest hash;
        try {
            hash = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 unavailable", unavailable);
        }
        // Let the caller close the underlying stream, including HTTP connections.
        BufferedInputStream buffered = new BufferedInputStream(input);
        buffered.mark(4);
        if (new DataInputStream(buffered).readInt() != GGUF) {
            return false;
        }
        buffered.reset();
        byte[] buffer = new byte[BUFFER_SIZE];
        long total = 0;
        int last = -1;
        while (true) {
            stop.check();
            int count = buffered.read(buffer);
            if (count == -1) {
                break;
            }
            if (count == 0 || count > model.bytes() - total) {
                return false;
            }
            hash.update(buffer, 0, count);
            total += count;
            if (output != null) {
                output.write(buffer, 0, count);
                int percent = (int) (total * 99L / model.bytes());
                if (percent != last) {
                    progress.accept(percent);
                    last = percent;
                }
            }
        }
        stop.check();
        if (total != model.bytes()) {
            return false;
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte value : hash.digest()) {
            hex.append(Character.forDigit((value >>> 4) & 15, 16));
            hex.append(Character.forDigit(value & 15, 16));
        }
        return model.sha256().contentEquals(hex);
    }
}
