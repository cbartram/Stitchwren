// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * Keeps the certificates in a properties file. A lock file beside it keeps two programs from writing over each other.
 * A file that is there but doesn't hold fingerprints is damaged, and never counts as remembering nothing.
 */
public record FileCertificateMemory(Path file) implements CertificateMemory {
    private static final Pattern FINGERPRINT = Pattern.compile("[0-9a-fA-F]{64}");
    /** One program may only lock a file once at a time. */
    private static final Object THIS_PROGRAM = new Object();

    @Override
    public Optional<String> recall(String machine) {
        return locked(() -> Optional.ofNullable(load().getProperty(machine)));
    }

    @Override
    public void remember(String machine, String fingerprint) {
        if (!FINGERPRINT.matcher(fingerprint).matches()) {
            throw new IllegalArgumentException("Not a SHA-256 fingerprint: " + fingerprint);
        }
        locked(() -> {
            Properties all = load();
            all.setProperty(machine, fingerprint);
            save(all);
            return null;
        });
    }

    private interface Work<T> {
        T run() throws IOException;
    }

    private <T> T locked(Work<T> work) {
        synchronized (THIS_PROGRAM) {
            try {
                Files.createDirectories(file.toAbsolutePath().getParent());
                Path lock = file.resolveSibling(file.getFileName() + ".lock");
                try (FileChannel channel =
                             FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
                    // Closing the channel lets the lock go.
                    channel.lock();
                    return work.run();
                }
            } catch (DamagedFileException e) {
                throw new UncheckedIOException(e);
            } catch (IOException e) {
                throw new UncheckedIOException(new IOException(file + " can't be used: " + e, e));
            }
        }
    }

    private static final class DamagedFileException extends IOException {
        private DamagedFileException(Path file, Throwable cause) {
            super(file + " is damaged, so a changed certificate couldn't be noticed. Delete that file to start over. "
                    + "Each machine is then remembered again at the next contact.", cause);
        }
    }

    private Properties load() throws IOException {
        Properties all = new Properties();
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            all.load(in);
        } catch (NoSuchFileException e) {
            return all;
        } catch (CharacterCodingException | IllegalArgumentException e) {
            throw new DamagedFileException(file, e);
        }
        if (all.isEmpty() || !all.stringPropertyNames().stream()
                .allMatch(machine -> FINGERPRINT.matcher(all.getProperty(machine)).matches())) {
            throw new DamagedFileException(file, null);
        }
        return all;
    }

    private void save(Properties all) throws IOException {
        Path temporary = Files.createTempFile(file.toAbsolutePath().getParent(), "certificates", ".tmp");
        try {
            try (Writer out = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                all.store(out, "Certificates of the machines that Stitchwren talked to");
            }
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
