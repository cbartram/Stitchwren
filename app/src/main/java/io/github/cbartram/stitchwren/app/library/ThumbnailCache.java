// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.library;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Keeps thumbnails on disk, one file each, named after the design's path, size and time and the look of the
 * renderer. It is only a help: whatever goes wrong with it, the picture is drawn again.
 *
 * <p>Only files with its own names are ever removed, and the oldest go first when the folder gets too large.
 */
public final class ThumbnailCache {
    public static final long MAX_BYTES = 200L * 1024 * 1024;

    private static final byte[] MAGIC = "SWTHUMB1".getBytes(StandardCharsets.US_ASCII);
    /** The magic, the width, the height and a checksum of the pixels. */
    private static final int HEADER = 20;
    private static final int MAX_SIDE = 1024;
    private static final String PREFIX = "stitchwren-thumbnail-";
    private static final Pattern ENTRY = Pattern.compile("[0-9a-f]{64}\\.thumb");
    private static final Pattern LEFTOVER = Pattern.compile(PREFIX + "[0-9]+\\.tmp");
    /** A temporary file this old was left behind by an app that stopped while writing. */
    private static final long LEFTOVER_AGE = 60 * 60 * 1000L;

    private final Path folder;
    private final long maxBytes;
    private final String fingerprint;
    private long bytes = -1;

    public ThumbnailCache(Path folder, long maxBytes) {
        this(folder, maxBytes, RendererFingerprint.current());
    }

    ThumbnailCache(Path folder, long maxBytes, String fingerprint) {
        this.folder = folder;
        this.maxBytes = maxBytes;
        this.fingerprint = fingerprint;
    }

    /** Never fails. A missing or damaged entry gives nothing. */
    public Optional<Thumbnail.Picture> load(DesignFile design, int pixels) {
        Path file = entry(design, pixels);
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > HEADER + 8L * pixels * pixels) {
                return Optional.empty();
            }
            return decode(Files.readAllBytes(file), pixels);
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** Never fails. A folder that can't be written just keeps nothing. */
    public void store(DesignFile design, int pixels, Thumbnail.Picture picture) {
        byte[] content = encode(picture);
        Path temporary = null;
        try {
            Files.createDirectories(folder);
            temporary = Files.createTempFile(folder, PREFIX, ".tmp");
            Files.write(temporary, content);
            move(temporary, entry(design, pixels));
            added(content.length);
        } catch (IOException e) {
            System.getLogger(ThumbnailCache.class.getName())
                    .log(System.Logger.Level.DEBUG, "A thumbnail wasn't kept", e);
        } finally {
            if (temporary != null) {
                delete(temporary);
            }
        }
    }

    Path entry(DesignFile design, int pixels) {
        String key = String.join("\0", fingerprint, design.file().toAbsolutePath().toString(),
                Long.toString(design.size()), Long.toString(design.modified()), Integer.toString(pixels));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return folder.resolve(HexFormat.of().formatHex(digest) + ".thumb");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java has SHA-256", e);
        }
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static byte[] encode(Thumbnail.Picture picture) {
        ByteBuffer pixels = ByteBuffer.allocate(4 * picture.argb().length);
        pixels.asIntBuffer().put(picture.argb());
        CRC32 checksum = new CRC32();
        checksum.update(pixels.array());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(ByteBuffer.allocate(HEADER).put(MAGIC).putInt(picture.width()).putInt(picture.height())
                .putInt((int) checksum.getValue()).array());
        try (Deflater deflater = new Deflater(Deflater.BEST_SPEED)) {
            deflater.setInput(pixels.array());
            deflater.finish();
            byte[] buffer = new byte[8192];
            while (!deflater.finished()) {
                out.write(buffer, 0, deflater.deflate(buffer));
            }
        }
        return out.toByteArray();
    }

    private static Optional<Thumbnail.Picture> decode(byte[] content, int pixels) {
        if (content.length < HEADER || !Arrays.equals(content, 0, MAGIC.length, MAGIC, 0, MAGIC.length)) {
            return Optional.empty();
        }
        ByteBuffer header = ByteBuffer.wrap(content, MAGIC.length, HEADER - MAGIC.length);
        int width = header.getInt();
        int height = header.getInt();
        int expected = header.getInt();
        if (width != pixels || height != pixels || pixels > MAX_SIDE) {
            return Optional.empty();
        }
        byte[] plain = new byte[4 * width * height];
        try (Inflater inflater = new Inflater()) {
            inflater.setInput(content, HEADER, content.length - HEADER);
            int length = 0;
            while (length < plain.length) {
                int read = inflater.inflate(plain, length, plain.length - length);
                if (read == 0) {
                    return Optional.empty();
                }
                length += read;
            }
        } catch (DataFormatException e) {
            return Optional.empty();
        }
        CRC32 checksum = new CRC32();
        checksum.update(plain);
        if ((int) checksum.getValue() != expected) {
            return Optional.empty();
        }
        int[] argb = new int[width * height];
        ByteBuffer.wrap(plain).asIntBuffer().get(argb);
        return Optional.of(new Thumbnail.Picture(width, height, argb));
    }

    private synchronized void added(long length) {
        if (bytes >= 0) {
            bytes += length;
            if (bytes <= maxBytes) {
                return;
            }
        }
        trim();
    }

    private record Entry(Path file, long size, long modified) {
    }

    /** Counts what is there, and when it is too much, removes the oldest until a tenth is free. */
    private void trim() {
        List<Entry> entries = new ArrayList<>();
        long total = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
            for (Path file : files) {
                String name = String.valueOf(file.getFileName());
                BasicFileAttributes attributes =
                        Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (!attributes.isRegularFile()) {
                    continue;
                }
                long modified = attributes.lastModifiedTime().toMillis();
                if (LEFTOVER.matcher(name).matches()) {
                    if (System.currentTimeMillis() - modified > LEFTOVER_AGE) {
                        delete(file);
                    }
                } else if (ENTRY.matcher(name).matches() && isOwn(file)) {
                    entries.add(new Entry(file, attributes.size(), modified));
                    total += attributes.size();
                }
            }
        } catch (IOException | DirectoryIteratorException e) {
            return;
        }
        if (total > maxBytes) {
            entries.sort(Comparator.comparingLong(Entry::modified));
            for (int i = 0; i < entries.size() && total > maxBytes * 9 / 10; i++) {
                if (delete(entries.get(i).file())) {
                    total -= entries.get(i).size();
                }
            }
        }
        bytes = total;
    }

    private static boolean isOwn(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            return Arrays.equals(in.readNBytes(MAGIC.length), MAGIC);
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean delete(Path file) {
        try {
            return Files.deleteIfExists(file);
        } catch (IOException e) {
            return false;
        }
    }
}
