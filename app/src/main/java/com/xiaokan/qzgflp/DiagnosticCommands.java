package com.xiaokan.qzgflp;

/** Only internally generated session identifiers are accepted in root shell commands. */
final class DiagnosticCommands {
    static void validateTag(String tag) {
        if (tag == null || !tag.matches("FXD_[0-9]{10,24}")) throw new IllegalArgumentException("Invalid diagnostic session tag");
    }
    static String logger(String tag) {
        validateTag(tag);
        return "logcat -b main -b system -b crash -v threadtime -T 1 ForinxyCapture:V ForinxyDiag:V ForceCapture:V ForceCaptureLab:V SurfaceFlinger:W WindowManager:W ScreenCapture:V Screenshot:V " + tag + ":V '*:S'";
    }
    static String rootLogger(String tag) {
        String body = logger(tag).replace("'", "'\\''") + " & p=$!; echo FORINXY_LOGCAT_PID=$p; wait $p";
        return "exec /system/bin/toybox timeout 600 /system/bin/sh -c '" + body + "'";
    }
    static String stopLogger(long pid, String tag) {
        validateTag(tag);
        if (pid <= 1 || pid >= Integer.MAX_VALUE) throw new IllegalArgumentException("Invalid PID");
        return "if [ \"$(cat /proc/" + pid + "/comm 2>/dev/null)\" = logcat ] && tr '\\000' ' ' < /proc/" + pid
                + "/cmdline | grep -Fq " + tag + "; then kill -TERM " + pid + "; fi";
    }
}
