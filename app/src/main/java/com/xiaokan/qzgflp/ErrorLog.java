package com.xiaokan.qzgflp;

import android.util.Log;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;

/**
 * Persistent on-device error log for hook-path errors. HookEntry runs inside
 * target processes (system_server etc.) where there is no Android Context, so
 * this writes to a fixed system path /data/local/tmp/forinxy-errors.log that
 * is writable by the hook process and can be saved with root. Also mirrors
 * to logcat. Never blocks the hook path; all writes are best-effort.
 */
final class ErrorLog {
    private static final String TAG = "ForinxyCapture";
    static final File FILE = new File("/data/local/tmp/forinxy-errors.log");
    private static volatile boolean ready;

    private static void ensure() {
        if (ready) return;
        try {
            File dir = FILE.getParentFile();
            if (dir != null && !dir.isDirectory()) dir.mkdirs();
            if (!FILE.exists()) FILE.createNewFile();
            ready = true;
        } catch (Throwable ignored) {
        }
    }

    static void write(String stage, String message, Throwable error) {
        StringBuilder line = new StringBuilder();
        line.append(System.currentTimeMillis()).append(' ')
            .append(stage).append(' ')
            .append(message);
        if (error != null) {
            line.append(' ').append(error.getClass().getSimpleName());
            if (error.getMessage() != null) line.append(':').append(error.getMessage());
        }
        String text = line.toString();
        try { Log.e(TAG, text); } catch (Throwable ignored) { }
        CaptureTrace.event("ERRORLOG " + text);
        try {
            ensure();
            try (FileWriter out = new FileWriter(FILE, true)) {
                out.write(text + "\n");
            }
        } catch (Throwable ignored) {
        }
    }
}
