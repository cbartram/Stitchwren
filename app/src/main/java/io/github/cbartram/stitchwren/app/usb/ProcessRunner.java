// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs real programs. A call ends within its timeout, also when the program hangs or has started another program that
 * keeps its output open. Both get stopped.
 */
final class ProcessRunner implements ProgramRunner {
    private static final int LIMIT = 4 << 20;
    private static final long STEP_MILLIS = 100;

    @Override
    public Result run(List<String> command, Duration timeout) throws IOException {
        String program = command.getFirst();
        long deadline = System.nanoTime() + timeout.toNanos();
        Process process = new ProcessBuilder(command).start();
        Set<ProcessHandle> children = new HashSet<>();
        boolean finished = false;
        try {
            process.getOutputStream().close();
            FutureTask<byte[]> output = read(process.getInputStream());
            FutureTask<byte[]> error = read(process.getErrorStream());
            while (!process.waitFor(STEP_MILLIS, TimeUnit.MILLISECONDS)) {
                // A child can't be found any more once its parent has ended, so note them while the parent runs.
                process.descendants().forEach(children::add);
                if (System.nanoTime() > deadline) {
                    throw new ProgramTimeoutException(program);
                }
            }
            Result result = new Result(process.exitValue(), await(output, deadline, program),
                    await(error, deadline, program));
            finished = true;
            return result;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted while " + program + " ran");
        } finally {
            if (!finished) {
                process.descendants().forEach(children::add);
                children.forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
        }
    }

    /** Reads on a thread of its own, which is left behind if the stream never ends. */
    private static FutureTask<byte[]> read(InputStream stream) {
        FutureTask<byte[]> task = new FutureTask<>(() -> {
            try (stream) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int n = stream.read(buffer); n >= 0; n = stream.read(buffer)) {
                    if (bytes.size() + n > LIMIT) {
                        throw new IOException("Too much output");
                    }
                    bytes.write(buffer, 0, n);
                }
                return bytes.toByteArray();
            }
        });
        Thread.ofPlatform().daemon().name("program-output").start(task);
        return task;
    }

    private static byte[] await(FutureTask<byte[]> task, long deadline, String program)
            throws IOException, InterruptedException {
        try {
            return task.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            throw new ProgramTimeoutException(program);
        } catch (ExecutionException e) {
            throw new IOException("Couldn't read the output of " + program, e.getCause());
        }
    }
}
