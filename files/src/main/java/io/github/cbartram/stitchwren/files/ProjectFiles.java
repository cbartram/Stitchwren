// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import io.github.cbartram.stitchwren.engine.document.Document;
import io.github.cbartram.stitchwren.formats.DesignFormatException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Project files, which hold a {@link Document} so that it can be worked on again. Nothing else writes a project to
 * disk. The format is in {@code docs/project-format.md}.
 *
 * <p>Reading ends in a result or a {@link DesignFormatException} whose message is for a person.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ProjectFiles {
    public static final String EXTENSION = "stitchwren";
    public static final int SCHEMA_VERSION = 1;
    /** Of the file on disk. */
    public static final long MAX_FILE_SIZE = DesignFiles.MAX_FILE_SIZE;

    public static boolean isProject(String fileName) {
        return fileName.toLowerCase(Locale.ROOT).endsWith("." + EXTENSION);
    }

    /**
     * The bytes of a project file. They are read back and compared with the document before they are returned.
     *
     * @param preview the picture of the design as a PNG, or nothing
     * @throws IOException if the document can't be kept in a project, in plain words
     */
    public static byte[] encode(Document document, byte[] preview) throws IOException {
        Map<String, byte[]> sources = new LinkedHashMap<>();
        byte[] json = ProjectJson.write(document, sources);
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put(ProjectZip.DOCUMENT, json);
        if (preview.length > 0) {
            entries.put(ProjectZip.PREVIEW, preview);
        }
        entries.putAll(sources);
        byte[] content = ProjectZip.write(entries);
        try {
            Document back = decode(content);
            if (!back.equals(document) || back.lastId() != document.lastId()) {
                throw new IOException("Stitchwren ran into a fault: the project wouldn't come back as it is.");
            }
        } catch (DesignFormatException e) {
            throw new IOException("This is more than a project can hold. " + e.getMessage(), e);
        }
        return content;
    }

    /** @throws NewerProjectException if a later version wrote it */
    public static Document decode(byte[] content) throws DesignFormatException {
        try {
            refuseNewer(content);
            Map<String, byte[]> entries = ProjectZip.read(content);
            return ProjectJson.read(ProjectJson.open(entries.get(ProjectZip.DOCUMENT)), entries);
        } catch (RuntimeException | StackOverflowError e) {
            System.getLogger(ProjectFiles.class.getName()).log(System.Logger.Level.WARNING, "A damaged project", e);
            throw JsonFields.damaged();
        } catch (OutOfMemoryError e) {
            throw ProjectZip.broken("The project needs more memory than there is.");
        }
    }

    /**
     * The picture in a project. Nothing else of it is unpacked, apart from the start of the description, which says
     * what made it. The picture is whatever the file says it is.
     */
    public static Optional<byte[]> preview(byte[] content) throws DesignFormatException {
        try {
            if (refuseNewer(content) != ProjectVersion.KNOWN) {
                throw ProjectZip.broken("The file is damaged, or it isn't really a project.");
            }
            ProjectZip.Entry picture = ProjectZip.index(content).get(ProjectZip.PREVIEW);
            return picture == null
                    ? Optional.empty()
                    : Optional.of(ProjectZip.unpack(content, picture, ProjectZip.MAX_PREVIEW));
        } catch (RuntimeException | StackOverflowError e) {
            throw JsonFields.damaged();
        }
    }

    /** The bytes of a file, which may be anything. */
    public static byte[] load(Path file) throws IOException, DesignFormatException {
        try (InputStream in = Files.newInputStream(file)) {
            byte[] content = in.readNBytes((int) MAX_FILE_SIZE + 1);
            if (content.length > MAX_FILE_SIZE) {
                if (versionOf(file) == ProjectVersion.NEWER) {
                    throw new NewerProjectException();
                }
                throw ProjectZip.broken("The file is too large to be a project.");
            }
            return content;
        }
    }

    private static ProjectVersion refuseNewer(byte[] content) throws NewerProjectException {
        ProjectVersion version;
        try {
            version = ProjectVersion.of(new ByteArrayInputStream(content));
        } catch (IOException e) {
            throw new IllegalStateException("Bytes in memory can always be read", e);
        }
        if (version == ProjectVersion.NEWER) {
            throw new NewerProjectException();
        }
        return version;
    }

    private static ProjectVersion versionOf(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return ProjectVersion.of(in);
        }
    }

    /** Tells two states of a file apart. */
    public static String digest(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java has SHA-256", e);
        }
    }

    /** Saves a project, and replaces a file only when it is a project that this version can read. */
    public static SaveResult save(Disk disk, Path file, byte[] content) {
        return save(disk, file, content, false);
    }

    /** As {@link #save(Disk, Path, byte[], boolean, Set)}, whatever the file holds now. */
    public static SaveResult save(Disk disk, Path file, byte[] content, boolean replaceUnreadable) {
        return save(disk, file, content, replaceUnreadable, Set.of());
    }

    /**
     * Saves a project under this name, without ever leaving half a file. A file that is marked read only and a project
     * of a newer version stay as they are. The file is looked at once more right before it is replaced.
     *
     * @param content           from {@link #encode}
     * @param replaceUnreadable whether the person said that a file may be replaced although its version can't be told
     * @param expected          the {@link #digest digests} that the file may have, or none when it may hold anything
     * @return {@link SaveResult.Exists} for an unreadable file when nobody said so, and {@link SaveResult.Changed}
     *         when the file has none of the expected digests or is gone
     */
    public static SaveResult save(Disk disk, Path file, byte[] content, boolean replaceUnreadable,
                                  Set<String> expected) {
        return save(disk, file, content, replaceUnreadable, expected, null);
    }

    /**
     * As above, after a save to this file that couldn't be read back.
     *
     * @param lastWritten the {@link #digest digest} of what that save wrote, or null
     */
    public static SaveResult save(Disk disk, Path file, byte[] content, boolean replaceUnreadable,
                                  Set<String> expected, String lastWritten) {
        Path target = file.toAbsolutePath();
        String name = String.valueOf(target.getFileName());
        boolean wasThere;
        try {
            wasThere = disk.kind(target) == Disk.Kind.FILE;
            if (wasThere && !disk.writable(target)) {
                return new SaveResult.Failed("Nothing was saved. " + name
                        + " can only be read. Save under another name.");
            }
        } catch (IOException e) {
            return new SaveResult.Failed("Nothing was saved, because " + name + " couldn't be looked at. "
                    + "The drive may be gone, or another program is using the file.");
        }
        return SafeWrite.toExactly(disk, target.getParent(), name, content,
                there -> {
                    // A file that turns up after the first look was never agreed to.
                    return !wasThere && there != null
                            ? Optional.of(new SaveResult.Changed(target))
                            : refusal(target, there, replaceUnreadable, expected);
                }, lastWritten);
    }

    private static Optional<SaveResult> refusal(Path target, byte[] there, boolean replaceUnreadable,
                                                Set<String> expected) throws IOException {
        if (there == null) {
            return expected.isEmpty() ? Optional.empty() : Optional.of(new SaveResult.Changed(target));
        }
        ProjectVersion version = ProjectVersion.of(new ByteArrayInputStream(there));
        if (version == ProjectVersion.NEWER) {
            return Optional.of(new SaveResult.Failed("Nothing was saved. " + target.getFileName()
                    + " was made by a newer version of Stitchwren, and it was left as it is. Save under another name."));
        }
        if (!expected.isEmpty() && !expected.contains(digest(there))) {
            return Optional.of(new SaveResult.Changed(target));
        }
        if (version == ProjectVersion.UNKNOWN && !replaceUnreadable) {
            return Optional.of(new SaveResult.Exists(target));
        }
        return Optional.empty();
    }

    /** Whether the bytes are a whole project. */
    static boolean isWhole(byte[] content) {
        try {
            decode(content);
            return true;
        } catch (NewerProjectException e) {
            return true;
        } catch (DesignFormatException e) {
            return false;
        }
    }
}
