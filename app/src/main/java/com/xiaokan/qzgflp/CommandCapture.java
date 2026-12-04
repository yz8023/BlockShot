package com.xiaokan.qzgflp;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** Bounded subprocess reader. No Android dependency; no commands from external input. */
final class CommandCapture {
    static final class Result {
        byte[] data = new byte[0];
        long total, elapsedMs;
        int exit = -1;
        boolean timeout, readerIncomplete;
        String error = "";
    }
    static Result run(List<String> command, int maxBytes, int timeoutSeconds) {
        if (maxBytes < 0 || timeoutSeconds < 1) throw new IllegalArgumentException();
        Result result = new Result();
        long started = System.nanoTime();
        Process process = null;
        ByteArrayOutputStream kept = new ByteArrayOutputStream();
        AtomicLong total = new AtomicLong();
        Thread reader = null;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
            final Process child = process;
            reader = new Thread(() -> {
                try (InputStream in = child.getInputStream()) {
                    byte[] bytes = new byte[8192];
                    int n;
                    while ((n = in.read(bytes)) != -1) {
                        total.addAndGet(n);
                        synchronized (kept) {
                            int amount = Math.min(n, Math.max(0, maxBytes - kept.size()));
                            if (amount > 0) kept.write(bytes, 0, amount);
                        }
                    }
                } catch (Exception ignored) { /* reflected by exit/timeout/incomplete status */ }
            }, "diagnostic-command-reader");
            reader.setDaemon(true);
            reader.start();
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                result.timeout = true;
                process.destroy();
                if (!process.waitFor(500, TimeUnit.MILLISECONDS)) process.destroyForcibly();
            }
            try { result.exit = process.exitValue(); } catch (IllegalThreadStateException ignored) { }
            reader.join(1200);
            result.readerIncomplete = reader.isAlive();
        } catch (Exception e) {
            result.error = e.getClass().getSimpleName() + ": " + e.getMessage();
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            synchronized (kept) { result.data = kept.toByteArray(); }
            result.total = total.get();
            result.elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        }
        return result;
    }
}
