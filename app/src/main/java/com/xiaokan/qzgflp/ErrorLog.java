package com.xiaokan.qzgflp;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/**
 * Persistent error log written to the module's own internal storage.
 *
 * The log file lives under /data/user/0/Forinxy.unblock.screenshort/files/
 * so it stays inside the app's private directory — no system paths.
 *
 * When called from hook processes (system_server etc.) that cannot write
 * to the app's filesDir directly, a su fallback appends the line via shell.
 */
public final class ErrorLog {
    private static final Object LOCK = new Object();
    private static final String PKG = "Forinxy.unblock.screenshort";

    /** App internal storage directory — the only log location. */
    static final File DIRECTORY = new File("/data/user/0/" + PKG + "/files");
    static final File FILE = new File(DIRECTORY, "forinxy-errors.log");

    /** True once a direct write has failed and we switched to su fallback. */
    private static volatile boolean suFallback = false;

    private ErrorLog() { }

    /**
     * Append a timestamped error line. Safe to call from any process.
     * Tries direct file write first; falls back to su when the current
     * process lacks permission (e.g. system_server hook context).
     */
    public static void write(String tag, String message, Throwable t) {
        String line = buildLine(tag, message, t);
        if (!suFallback) {
            try {
                synchronized (LOCK) {
                    if (!DIRECTORY.isDirectory()) DIRECTORY.mkdirs();
                    try (FileWriter fw = new FileWriter(FILE, true)) {
                        fw.write(line);
                    }
                }
                return;
            } catch (Throwable e) {
                // Permission denied in hook process — switch to su fallback.
                suFallback = true;
            }
        }
        writeViaSu(line);
    }

    /** Shell-escape and append via su. Used when direct write is not permitted. */
    private static void writeViaSu(String line) {
        try {
            String esc = line.replace("'", "'\\''");
            String cmd = "mkdir -p " + DIRECTORY.getAbsolutePath()
                    + " && printf '%s' '" + esc + "' >> " + FILE.getAbsolutePath();
            CommandCapture.run(Arrays.asList("su", "-c", cmd), 8192, 5);
        } catch (Throwable ignored) {
            // If su also fails, the error is lost — but we never throw.
        }
    }

    private static String buildLine(String tag, String message, Throwable t) {
        StringBuilder sb = new StringBuilder(128);
        sb.append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                .format(new Date()));
        sb.append(" [").append(tag).append("] ").append(message);
        if (t != null) {
            sb.append(" | ").append(t.getClass().getSimpleName())
              .append(": ").append(t.getMessage());
            java.io.StringWriter sw = new java.io.StringWriter();
            t.printStackTrace(new java.io.PrintWriter(sw));
            sb.append("\n").append(sw);
        }
        sb.append("\n");
        return sb.toString();
    }

    /** Absolute path of the log file (for display / export). */
    public static String path() {
        return FILE.getAbsolutePath();
    }

    /** Whether the log file exists and has content. */
    public static boolean hasLog() {
        return FILE.isFile() && FILE.length() > 0;
    }

    /** Current log file size in bytes. */
    public static long size() {
        return FILE.isFile() ? FILE.length() : 0;
    }

    /** Read the full log (capped at 512 KiB). Returns "" if unreadable. */
    public static String read() {
        try (BufferedReader br = new BufferedReader(new FileReader(FILE))) {
            StringBuilder sb = new StringBuilder();
            String l;
            while ((l = br.readLine()) != null) {
                sb.append(l).append("\n");
                if (sb.length() > 512 * 1024) break;
            }
            return sb.toString();
        } catch (Throwable e) {
            return "";
        }
    }
}
