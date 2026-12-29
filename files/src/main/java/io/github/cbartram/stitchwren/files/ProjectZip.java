// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import io.github.cbartram.stitchwren.formats.DesignFormatException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The ZIP around a project. It is read in memory with limits, and nothing in it is ever written anywhere, so a name in
 * it can't reach any file.
 *
 * <p>The central directory at the end says what is in the ZIP, and it has to agree with what stands in front of each
 * entry. The entries follow one another without a gap, so there is nothing in the file that the directory leaves out.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class ProjectZip {
    static final String DOCUMENT = "document.json";
    static final String PREVIEW = "preview.png";
    static final String SOURCES = "sources/";

    static final int MAX_ENTRIES = 600;
    static final int MAX_DOCUMENT = 8 * 1024 * 1024;
    static final int MAX_PREVIEW = 4 * 1024 * 1024;
    /** All entries together, unpacked. */
    static final long MAX_UNPACKED = 128L * 1024 * 1024;

    private static final int LOCAL_MARK = 0x04034b50;
    private static final int LOCAL_SIZE = 30;
    private static final int LISTED_MARK = 0x02014b50;
    private static final int LISTED_SIZE = 46;
    private static final int DESCRIPTOR_MARK = 0x08074b50;
    /** The record at the end of a ZIP, without a comment. */
    private static final int END_MARK = 0x06054b50;
    private static final int END_SIZE = 22;
    private static final int ENCRYPTED = 1;
    /** The sizes and the checksum stand after the data of the entry, not before it. */
    private static final int DESCRIBED_AFTER = 8;
    private static final int STORED = 0;
    private static final int DEFLATED = 8;

    /** One entry: where its packed bytes are, and what they unpack to. */
    record Entry(String name, int method, int start, int packed, long size, long checksum) {
    }

    /** What the central directory lists, in its order, without unpacking anything. */
    static Map<String, Entry> index(byte[] content) throws DesignFormatException {
        if (content.length > ProjectFiles.MAX_FILE_SIZE) {
            throw broken("The file is too large to be a project.");
        }
        ByteBuffer bytes = ByteBuffer.wrap(content).order(ByteOrder.LITTLE_ENDIAN);
        int end = end(bytes);
        int count = u16(bytes, end + 10);
        if (count > MAX_ENTRIES) {
            throw broken("The project holds too many files.");
        }
        long directory = u32(bytes, end + 16);
        if (u16(bytes, end + 4) != 0 || u16(bytes, end + 6) != 0 || u16(bytes, end + 8) != count
                || directory + u32(bytes, end + 12) != end) {
            throw damaged();
        }
        Map<String, Entry> entries = new LinkedHashMap<>();
        Set<String> names = new HashSet<>();
        int listed = (int) directory;
        long local = 0;
        for (int i = 0; i < count; i++) {
            require(listed + (long) LISTED_SIZE <= end && bytes.getInt(listed) == LISTED_MARK);
            int flags = u16(bytes, listed + 8);
            int method = u16(bytes, listed + 10);
            long checksum = u32(bytes, listed + 16);
            long packed = u32(bytes, listed + 20);
            long size = u32(bytes, listed + 24);
            int length = u16(bytes, listed + 28);
            long next = listed + (long) LISTED_SIZE + length + u16(bytes, listed + 30) + u16(bytes, listed + 32);
            require(next <= end);
            unprotected(flags);
            require(method == STORED || method == DEFLATED);
            require(u32(bytes, listed + 42) == local && local + LOCAL_SIZE <= directory);
            int at = (int) local;
            require(bytes.getInt(at) == LOCAL_MARK);
            unprotected(u16(bytes, at + 6));
            require(u16(bytes, at + 6) == flags && u16(bytes, at + 8) == method && u16(bytes, at + 26) == length);
            long start = local + LOCAL_SIZE + length + u16(bytes, at + 28);
            long after = start + packed;
            require(after <= directory && Arrays.equals(content, at + LOCAL_SIZE, at + LOCAL_SIZE + length,
                    content, listed + LISTED_SIZE, listed + LISTED_SIZE + length));
            String name = name(content, listed + LISTED_SIZE, length);
            if (pointsOutside(name)) {
                throw broken("The project names a file outside of itself. It may have been made to do harm.");
            }
            if (!names.add(name.toLowerCase(Locale.ROOT))) {
                throw broken("The project holds two files with the same name.");
            }
            // Where the checksum and the sizes stand a second time.
            int again = at + 14;
            if ((flags & DESCRIBED_AFTER) != 0) {
                require(after + 16 <= directory);
                again = (int) after;
                boolean marked = bytes.getInt(again) == DESCRIPTOR_MARK;
                again += marked ? 4 : 0;
                after += marked ? 16 : 12;
            }
            require(u32(bytes, again) == checksum && u32(bytes, again + 4) == packed
                    && u32(bytes, again + 8) == size);
            entries.put(name, new Entry(name, method, (int) start, (int) packed, size, checksum));
            local = after;
            listed = (int) next;
        }
        require(listed == end && local == directory);
        return entries;
    }

    /** Every entry by name, unpacked. */
    static Map<String, byte[]> read(byte[] content) throws DesignFormatException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        long total = 0;
        for (Entry entry : index(content).values()) {
            byte[] data = unpack(content, entry, limit(entry.name()));
            total += data.length;
            if (total > MAX_UNPACKED) {
                throw tooMuch();
            }
            // The folder of the sources, which some programs add when they pack a ZIP again.
            if (!(entry.name().equals(SOURCES) && data.length == 0)) {
                entries.put(entry.name(), data);
            }
        }
        return entries;
    }

    static byte[] unpack(byte[] content, Entry entry, int limit) throws DesignFormatException {
        if (entry.size() > limit) {
            throw tooMuch();
        }
        byte[] data = entry.method() == STORED
                ? Arrays.copyOfRange(content, entry.start(), entry.start() + entry.packed())
                : inflate(content, entry);
        CRC32 checksum = new CRC32();
        checksum.update(data);
        require(data.length == entry.size() && checksum.getValue() == entry.checksum());
        return data;
    }

    /** At most one byte more than the entry says, whatever its packed bytes would give. */
    private static byte[] inflate(byte[] content, Entry entry) throws DesignFormatException {
        Inflater inflater = new Inflater(true);
        try {
            // One byte beyond the data, which an inflater without a header may ask for.
            inflater.setInput(content, entry.start(), entry.packed() + 1);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            while (!inflater.finished() && out.size() <= entry.size()) {
                int read = inflater.inflate(buffer);
                require(read > 0 || inflater.finished());
                out.write(buffer, 0, read);
            }
            require(inflater.finished() && inflater.getBytesRead() == entry.packed());
            return out.toByteArray();
        } catch (DataFormatException e) {
            throw damaged();
        } finally {
            inflater.end();
        }
    }

    static byte[] write(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, byte[]> file : entries.entrySet()) {
                ZipEntry entry = new ZipEntry(file.getKey());
                // A set time, so that the same project always gives the same bytes.
                entry.setTimeLocal(LocalDateTime.of(1980, 1, 2, 0, 0));
                zip.putNextEntry(entry);
                zip.write(file.getValue());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static int limit(String name) {
        return switch (name) {
            case DOCUMENT -> MAX_DOCUMENT;
            case PREVIEW -> MAX_PREVIEW;
            default -> (int) DesignFiles.MAX_FILE_SIZE;
        };
    }

    private static boolean pointsOutside(String name) {
        return name.startsWith("/") || name.contains("\\") || name.contains(":") || name.contains("\0")
                || ("/" + name + "/").contains("/../");
    }

    private static String name(byte[] content, int from, int length) throws DesignFormatException {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content, from, length)).toString();
        } catch (CharacterCodingException e) {
            throw damaged();
        }
    }

    /** Where the end record is. A file that was cut off has lost it. */
    private static int end(ByteBuffer bytes) throws DesignFormatException {
        for (int at = bytes.limit() - END_SIZE; at >= 0 && at >= bytes.limit() - END_SIZE - 0xFFFF; at--) {
            if (bytes.getInt(at) == END_MARK && at + END_SIZE + u16(bytes, at + 20) == bytes.limit()) {
                return at;
            }
        }
        throw broken("The file is damaged, or it isn't really a project.");
    }

    private static int u16(ByteBuffer bytes, int at) {
        return Short.toUnsignedInt(bytes.getShort(at));
    }

    private static long u32(ByteBuffer bytes, int at) {
        return Integer.toUnsignedLong(bytes.getInt(at));
    }

    private static void unprotected(int flags) throws DesignFormatException {
        if ((flags & ENCRYPTED) != 0) {
            throw broken("The file is protected with a password, or it is damaged.");
        }
    }

    private static void require(boolean holds) throws DesignFormatException {
        if (!holds) {
            throw damaged();
        }
    }

    private static DesignFormatException damaged() {
        return broken("The file is damaged, or it was cut off.");
    }

    private static DesignFormatException tooMuch() {
        return broken("The project unpacks to much more than a project can hold.");
    }

    static DesignFormatException broken(String message) {
        return new DesignFormatException(message, 0);
    }
}
