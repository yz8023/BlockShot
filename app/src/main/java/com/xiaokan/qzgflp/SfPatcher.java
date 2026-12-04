package com.xiaokan.qzgflp;

import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.List;

/**
 * Runtime SurfaceFlinger patcher for OPPO PLG110 Android 16.
 * Runs inside system_server (LSPosed) and uses root (su) to patch
 * /system/bin/surfaceflinger on disk. This replaces the need for a
 * Magisk module: the LSPosed module performs the same exact-fingerprint
 * patch, backup, rollback and logging itself.
 *
 * Android 16 (API 36) mounts /system read-only; applyPatch and rollback remount
 * /system as rw before writing and remount as ro afterwards.
 */
final class SfPatcher {
    private static final String TAG = "ForceCapture";

    static final String SF_PATH = "/system/bin/surfaceflinger";
    static final String EXPECT_ORIG_SHA =
            "9db4f7a48c6248b22896b057339a12e883141f558224add3c0d4a56c5f6e87bb";
    static final String EXPECT_PATCHED_SHA =
            "0734b75c02847a3750eb84704ddbaf05e45413294916f9eeb64b6a548b56f27f";

    // Patch operations (offset, length, bytes). Verified to reconstruct the
    // candidate whose SHA-256 equals EXPECT_PATCHED_SHA.
    private static final long[][] OPS_OFFSET = {
        {0x2cec58L}, {0x9df560L}, {0x108L}, {0x110L}
    };
    private static final byte[][] OPS_DATA = {
        hex("42421c14"),                                   // OP1: branch to cave (4B)
        hex("f047bfa9611240b970a2413950000035210060b2f047c1a8b9bde317"), // OP2: stub (28B)
        hex("7c35750000000000"),                           // OP3: RX p_filesz = 0x75357c (8B)
        hex("7c35750000000000")                            // OP4: RX p_memsz  = 0x75357c (8B)
    };

    static final String STATE_DIR = "/data/adb/forinxy-sf-patch";
    static final String STATE_BOOT_OK = STATE_DIR + "/boot_ok";
    static final String STATE_PATCHED = STATE_DIR + "/patched.flag";
    static final String STATE_ORIG_BAK = STATE_DIR + "/original-surfaceflinger";

    SfPatcher() { }

    // ---- public API ----

    /**
     * Boot-time decision. Called from system_server start.
     * Returns a human-readable status string for logging.
     */
    String onBoot() {
        try {
            mkdirs(STATE_DIR);
            String current = currentSha256();
            String status;
            if (EXPECT_PATCHED_SHA.equals(current)) {
                // Patch is on disk. Did the previous boot complete?
                if (exists(STATE_BOOT_OK)) {
                    // Previous boot completed with patched SF -> clear marker.
                    new File(STATE_BOOT_OK).delete();
                    log("boot watchdog: previous boot OK with patched SF, cleared marker");
                    status = "patched_boot_ok";
                } else {
                    // Previous boot did NOT complete with patched SF -> rollback.
                    log("boot watchdog: previous boot FAILED with patched SF, rolling back");
                    boolean ok = rollback();
                    status = ok ? "rolled_back_after_boot_failure" : "rollback_failed";
                }
            } else if (EXPECT_ORIG_SHA.equals(current)) {
                // Original SF on disk. Apply patch (fingerprint must be checked by caller).
                boolean ok = applyPatch();
                status = ok ? "patch_applied" : "patch_failed";
            } else {
                // Unknown SF (system updated, different ROM) -> refuse, do nothing.
                log("boot watchdog: SF hash mismatch (neither original nor patched); refusing to touch");
                status = "refused_hash_mismatch";
            }
            // Schedule boot-completion marker (software watchdog).
            scheduleBootOkMarker();
            return status;
        } catch (Throwable t) {
            ErrorLog.write("SF_PATCHER", "onBoot threw", t);
            return "onBoot_error:" + t.getClass().getSimpleName();
        }
    }

    /** Manual rollback (from UI). */
    boolean rollback() {
        try {
            if (!exists(STATE_ORIG_BAK)) {
                log("rollback: no original backup found");
                return false;
            }
            // Copy backup back to SF path with root. Remount /system rw first
            // because Android 16 mounts it read-only.
            String cmd = "mount -o remount,rw /system 2>/dev/null || mount -o remount,rw / && cp -f "
                    + STATE_ORIG_BAK + " " + SF_PATH
                    + " && chmod 755 " + SF_PATH
                    + " && chcon u:object_r:surfaceflinger_exec:s0 " + SF_PATH
                    + " && mount -o remount,ro /system 2>/dev/null || mount -o remount,ro /";
            CommandCapture.Result r = CommandCapture.run(
                    java.util.Arrays.asList("su", "-c", "exec " + cmd), 64 * 1024, 30);
            boolean ok = r.exit == 0;
            if (ok) {
                new File(STATE_PATCHED).delete();
                log("rollback: original SF restored, exit=" + r.exit);
            } else {
                ErrorLog.write("SF_PATCHER", "rollback command failed exit=" + r.exit, null);
            }
            return ok;
        } catch (Throwable t) {
            ErrorLog.write("SF_PATCHER", "rollback threw", t);
            return false;
        }
    }

    /** Manual apply (from UI). Checks fingerprint + original hash first. */
    boolean applyPatch() {
        try {
            mkdirs(STATE_DIR);
            String current = currentSha256();
            if (!EXPECT_ORIG_SHA.equals(current)) {
                log("applyPatch: current SF hash is not the expected original; refusing");
                ErrorLog.write("SF_PATCHER", "applyPatch refused: SF hash " + current, null);
                return false;
            }
            // Read, patch, verify, write to temp, then su-copy to /system.
            byte[] data = readFile(SF_PATH);
            if (data == null) return false;
            byte[] patched = patchBytes(data);
            String patchedSha = sha256(patched);
            if (!EXPECT_PATCHED_SHA.equals(patchedSha)) {
                ErrorLog.write("SF_PATCHER", "patched hash mismatch " + patchedSha, null);
                return false;
            }
            // Backup original (once).
            if (!exists(STATE_ORIG_BAK)) {
                byte[] orig = readFile(SF_PATH);
                if (orig != null && writeFile(STATE_ORIG_BAK, orig)) {
                    log("applyPatch: original SF backed up to " + STATE_ORIG_BAK);
                }
            }
            // Write patched to a temp file in state dir, then su-copy.
            File tmp = new File(STATE_DIR, "sf-patched-tmp");
            if (!writeFile(tmp.getAbsolutePath(), patched)) {
                ErrorLog.write("SF_PATCHER", "failed to write patched temp", null);
                return false;
            }
            String cmd = "mount -o remount,rw /system 2>/dev/null || mount -o remount,rw / && cp -f "
                    + tmp.getAbsolutePath() + " " + SF_PATH
                    + " && chmod 755 " + SF_PATH
                    + " && chcon u:object_r:surfaceflinger_exec:s0 " + SF_PATH
                    + " && mount -o remount,ro /system 2>/dev/null || mount -o remount,ro /";
            CommandCapture.Result r = CommandCapture.run(
                    java.util.Arrays.asList("su", "-c", "exec " + cmd), 64 * 1024, 30);
            boolean ok = r.exit == 0;
            if (ok) {
                // Verify on disk.
                String onDisk = currentSha256();
                if (EXPECT_PATCHED_SHA.equals(onDisk)) {
                    new File(STATE_PATCHED).delete();
                    new File(STATE_PATCHED).createNewFile();
                    new File(STATE_BOOT_OK).delete();
                    log("applyPatch: patched SF written and verified on disk");
                    // Restart SurfaceFlinger so the patch takes effect without reboot.
                    restartSurfaceFlinger();
                } else {
                    ErrorLog.write("SF_PATCHER", "post-write hash mismatch " + onDisk, null);
                    ok = false;
                }
            } else {
                ErrorLog.write("SF_PATCHER", "applyPatch su command failed exit=" + r.exit, null);
            }
            tmp.delete();
            return ok;
        } catch (Throwable t) {
            ErrorLog.write("SF_PATCHER", "applyPatch threw", t);
            return false;
        }
    }

    /** Current on-disk SF hash, or null if unreadable. */
    String currentSha256() {
        try {
            byte[] data = readFile(SF_PATH);
            return data == null ? null : sha256(data);
        } catch (Throwable t) {
            ErrorLog.write("SF_PATCHER", "currentSha256 threw", t);
            return null;
        }
    }

    /** Whether the patched SF is currently on disk. */
    boolean isPatched() {
        return EXPECT_PATCHED_SHA.equals(currentSha256());
    }

    // ---- internals ----

    private byte[] patchBytes(byte[] data) {
        byte[] out = data.clone();
        for (int i = 0; i < OPS_OFFSET.length; i++) {
            long off = OPS_OFFSET[i][0];
            byte[] bytes = OPS_DATA[i];
            if (off + bytes.length > out.length) {
                throw new IllegalStateException("patch offset out of range: " + off);
            }
            System.arraycopy(bytes, 0, out, (int) off, bytes.length);
        }
        return out;
    }

    private void restartSurfaceFlinger() {
        // Restart SF so the on-disk patch takes effect without a full reboot.
        // init will respawn it with the patched binary.
        CommandCapture.Result r = CommandCapture.run(
                java.util.Arrays.asList("su", "-c", "exec killall surfaceflinger"),
                8192, 10);
        log("restartSurfaceFlinger: killall exit=" + r.exit);
    }

    private void scheduleBootOkMarker() {
        // Run in a background thread: wait up to 90s for boot_completed, then mark.
        Thread t = new Thread(() -> {
            for (int i = 0; i < 18; i++) {
                try {
                    String bc = getProp("sys.boot_completed");
                    if ("1".equals(bc)) break;
                } catch (Throwable ignored) { }
                try { Thread.sleep(5000); } catch (InterruptedException e) {
                    Thread.currentThread().interrupt(); return;
                }
            }
            try {
                new File(STATE_BOOT_OK).createNewFile();
                log("boot watchdog: boot_completed reached, marked boot_ok");
            } catch (Throwable t2) {
                ErrorLog.write("SF_PATCHER", "failed to mark boot_ok", t2);
            }
        }, "sf-boot-watchdog");
        t.setDaemon(true);
        t.start();
    }

    private byte[] readFile(String path) {
        try (FileInputStream in = new FileInputStream(path)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        } catch (IOException e) {
            ErrorLog.write("SF_PATCHER", "readFile failed " + path, e);
            return null;
        }
    }

    private boolean writeFile(String path, byte[] data) {
        try (FileOutputStream out = new FileOutputStream(path)) {
            out.write(data);
            return true;
        } catch (IOException e) {
            ErrorLog.write("SF_PATCHER", "writeFile failed " + path, e);
            return false;
        }
    }

    private String sha256(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            ErrorLog.write("SF_PATCHER", "sha256 failed", e);
            return "";
        }
    }

    private String getProp(String name) {
        try {
            java.io.BufferedReader r = new java.io.BufferedReader(
                new java.io.InputStreamReader(
                    new FileInputStream("/proc/" + getpid() + "/environ"), java.nio.charset.StandardCharsets.UTF_8));
            // simpler: use Runtime prop read via shell not needed; read /proc/self won't have getprop.
            // Use a direct approach: execute getprop.
            Process p = Runtime.getRuntime().exec(new String[]{"/system/bin/getprop", name});
            java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.InputStreamReader(p.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
            String line = br.readLine();
            br.close(); p.waitFor();
            return line == null ? "" : line.trim();
        } catch (Throwable t) {
            return "";
        }
    }

    private int getpid() {
        return android.os.Process.myPid();
    }

    private boolean exists(String path) {
        return new File(path).exists();
    }

    private void mkdirs(String path) {
        File f = new File(path);
        if (!f.isDirectory()) f.mkdirs();
    }

    private void log(String msg) {
        Log.i(TAG, "[SFPatcher] " + msg);
        CaptureTrace.event("SFPATCHER " + msg);
        ErrorLog.write("SF_PATCHER", msg, null);
    }

    private static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }
}
