// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/** A drive in a temporary folder that fails at one step. */
class FaultyDisk implements Disk {
    enum Step {
        NONE, LIST, CREATE, WRITE, FLUSH, FLUSH_FOLDER, READ_TEMPORARY, RENAME, READ_SAVED, DELETE, READ_COMPANION
    }

    enum Trouble {
        FULL, PULLED, DENIED
    }

    private final Disk real = Disk.system();
    private final Step step;
    private final Trouble trouble;
    private boolean pulled;
    /** Runs before the rename, to change the drive under the program's feet. */
    Consumer<Path> beforeRename = _ -> {
    };
    /** Gives back other bytes than are on the drive for a file that was saved. */
    boolean damagesSaved;
    /** Gives back other bytes than are on the drive for the temporary file. */
    boolean damagesTemporary;
    /** The rename takes the old file away and then fails. */
    boolean losesTargetOnRename;

    FaultyDisk(Step step, Trouble trouble) {
        this.step = step;
        this.trouble = trouble;
    }

    static FaultyDisk working() {
        return new FaultyDisk(Step.NONE, Trouble.DENIED);
    }

    private void at(Step here, Path path) throws IOException {
        if (here == step) {
            pulled |= trouble == Trouble.PULLED;
            if (!pulled) {
                throw switch (trouble) {
                    case FULL -> new FileSystemException(path.toString(), null, "No space left on device");
                    case DENIED -> new AccessDeniedException(path.toString());
                    case PULLED -> throw new IllegalStateException();
                };
            }
        }
        if (pulled) {
            throw new FileSystemException(path.toString(), null, "Input/output error");
        }
    }

    @Override
    public Kind kind(Path path) throws IOException {
        return pulled ? Kind.MISSING : real.kind(path);
    }

    @Override
    public boolean isFolder(Path path) throws IOException {
        return !pulled && real.isFolder(path);
    }

    /** The rename puts other bytes under the name and then fails. */
    boolean damagesTargetOnRename;

    @Override
    public List<String> list(Path folder) throws IOException {
        at(Step.LIST, folder);
        return real.list(folder);
    }

    @Override
    public void create(Path file) throws IOException {
        at(Step.CREATE, file);
        real.create(file);
    }

    @Override
    public void write(Path file, byte[] content) throws IOException {
        if (step == Step.WRITE) {
            real.write(file, Arrays.copyOf(content, content.length / 2));
        }
        at(Step.WRITE, file);
        real.write(file, content);
    }

    @Override
    public void flush(Path file) throws IOException {
        at(Step.FLUSH, file);
        real.flush(file);
    }

    @Override
    public void flushFolder(Path folder) throws IOException {
        at(Step.FLUSH_FOLDER, folder);
    }

    @Override
    public byte[] read(Path file, int limit) throws IOException {
        String name = file.getFileName().toString();
        boolean temporary = name.endsWith(".tmp") && !name.startsWith("._");
        at(name.startsWith("._") ? Step.READ_COMPANION : temporary ? Step.READ_TEMPORARY : Step.READ_SAVED, file);
        byte[] bytes = real.read(file, limit);
        if (temporary ? damagesTemporary : damagesSaved && !name.startsWith("._")) {
            bytes[bytes.length / 2]++;
        }
        return bytes;
    }

    @Override
    public void rename(Path from, Path to) throws IOException {
        beforeRename.accept(to);
        if (damagesTargetOnRename && !to.toString().endsWith(".tmp")) {
            damagesTargetOnRename = false;
            real.write(to, new byte[] {9, 9});
            throw new FileSystemException(to.toString(), null, "Rename failed halfway");
        }
        if (losesTargetOnRename && !to.toString().endsWith(".tmp")) {
            losesTargetOnRename = false;
            real.delete(to);
            throw new FileSystemException(to.toString(), null, "Rename refused");
        }
        at(Step.RENAME, to);
        real.rename(from, to);
    }

    @Override
    public void delete(Path file) throws IOException {
        at(Step.DELETE, file);
        real.delete(file);
    }
}
