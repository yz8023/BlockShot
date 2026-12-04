package com.xiaokan.qzgflp;

import android.app.*;
import android.content.Intent;
import android.os.*;
import android.util.Log;
import java.lang.Process;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Explicit, user-started local diagnostic session. Never starts at boot. */
public final class DiagnosticService extends Service {
    static final String START = "Forinxy.diag.START", STOP = "Forinxy.diag.STOP";
    static volatile boolean busy;
    static volatile String status = "尚未开始诊断";
    private final ScheduledExecutorService work = Executors.newSingleThreadScheduledExecutor();
    private volatile boolean stopping;
    private File session;
    private boolean rootGranted;
    private long startTime;
    private int slot;
    private volatile Process logProcess;
    private volatile long logcatPid;
    private volatile boolean logStop;
    private String sessionTag;
    private Thread logReader;
    private final java.util.concurrent.atomic.AtomicLong logBytes = new java.util.concurrent.atomic.AtomicLong();
    private volatile String logOutcome = "not_started";

    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("diagnostics", "截图诊断", NotificationManager.IMPORTANCE_LOW));
    }
    private Notification notification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent content = PendingIntent.getActivity(this, 40, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 41, new Intent(this, DiagnosticService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "diagnostics")
                .setSmallIcon(android.R.drawable.ic_menu_info_details).setContentTitle("Forinxy 截图诊断")
                .setContentText(text).setOngoing(true).setContentIntent(content)
                .addAction(new Notification.Action.Builder(null, "停止采集", stop).build()).build();
    }
    private void status(String text) {
        status = text;
        if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            getSystemService(NotificationManager.class).notify(170, notification(text));
        }
    }
    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && STOP.equals(intent.getAction())) { requestStop("user"); return START_NOT_STICKY; }
        if (busy) return START_NOT_STICKY;
        if (intent == null || !START.equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        busy = true; stopping = false;
        try { startForeground(170, notification("正在准备诊断")); }
        catch (RuntimeException e) {
            busy = false; status = "前台诊断服务启动失败：" + e.getClass().getSimpleName() + " " + e.getMessage();
            Log.e("ForinxyDiag", "foreground_start_failed", e); stopSelf(); return START_NOT_STICKY;
        }
        boolean wantRoot = intent.getBooleanExtra("root", false);
        String scopeReport = intent.getStringExtra("scope_report");
        work.execute(() -> begin(wantRoot, scopeReport));
        return START_NOT_STICKY;
    }
    private void begin(boolean wantRoot, String scopeReport) {
        try {
            session = DiagnosticStore.create(this);
            sessionTag = "FXD_" + session.getName().replace("-", "");
            startTime = System.currentTimeMillis();
            DiagnosticStore.json(session, "device.json", DiagnosticStore.device());
            DiagnosticStore.text(session, "scope-at-start.txt", scopeReport == null ? "unavailable" : scopeReport);
            DiagnosticStore.text(session, "PRIVACY.txt", "用户主动发起的本地诊断。可能包含应用名、窗口标题、设备版本和系统日志；不收集序列号/IMEI，不自动扫描相册，不自动上传。screenshot.* 只来自用户在选择器主动选择的图片。命令失败/超时/截断见各 .status.json。日志缺失不等于Hook未加载。最多10分钟，保留最近3个会话。\n");
            // Include the persistent hook-path error log so errors are visible without root logcat.
            copyErrorLog(session);
            saveState(false, "preparing");
            if (wantRoot && !stopping) {
                status("请在 Root 管理器确认授权，最多等待45秒…");
                CommandCapture.Result identity = CommandCapture.run(Arrays.asList("su", "-c", "id"), 32768, 45);
                saveCommand("root-check", identity);
                rootGranted = identity.exit == 0 && new String(identity.data, StandardCharsets.UTF_8).matches("(?s).*\\buid=0\\b.*");
                if (!rootGranted) DiagnosticStore.text(session, "ROOT-NOT-GRANTED.txt", "Root未确认，自动降级基础诊断；系统日志及dumpsys可能权限不足。\n");
            }
            if (stopping) { finish("stopped_during_preparation"); return; }
            startLogs();
            status("正在采集（" + (rootGranted ? "Root增强" : "基础") + "）；现在去目标页面截图");
            saveState(false, "recording");
            capture("recent-hooks", "logcat -b main -b system -d -t 2000 -v threadtime ForinxyCapture:V ForceCapture:V ForceCaptureLab:V '*:S'", 512*1024, 12);
            capture("graphics-build", "sh -c 'getprop ro.build.fingerprint; getprop ro.build.version.sdk; getprop ro.product.cpu.abilist; for f in /system/bin/surfaceflinger /system/lib64/libsurfaceflinger.so /system/lib64/libgui.so; do [ ! -r \"$f\" ] || sha256sum \"$f\"; done'", 65536, 12);
            capture("target-package", "dumpsys -t 6 package com.ss.android.ugc.aweme.yyds", 256*1024, 9);
            sample("before");
            work.schedule(() -> requestStop("time_limit"), 10, TimeUnit.MINUTES);
            scheduleSample();
        } catch (Throwable e) {
            note("begin", e); finish("preparation_error");
        }
    }
    private void scheduleSample() {
        if (stopping) return;
        work.schedule(() -> {
            if (stopping) return;
            if (System.currentTimeMillis() - startTime >= 600000) { requestStop("time_limit"); return; }
            sample("ring-" + (slot++ % 4));
            scheduleSample();
        }, 6, TimeUnit.SECONDS);
    }
    private void sample(String name) {
        try {
            DiagnosticStore.json(session, name + "-time.json", new JSONObject().put("wall_ms", System.currentTimeMillis()).put("elapsed_ms", SystemClock.elapsedRealtime()));
            capture(name + "-window", "dumpsys -t 6 window windows", 384*1024, 9);
            capture(name + "-surfaceflinger", "dumpsys -t 6 SurfaceFlinger", 1024*1024, 9);
            capture(name + "-surfaceflinger.pb", "dumpsys -t 6 SurfaceFlinger --proto", 2*1024*1024, 9);
            capture(name + "-layers", "dumpsys -t 6 SurfaceFlinger --list", 128*1024, 9);
        } catch (Throwable e) { note("sample_" + name, e); }
    }
    private void capture(String name, String fixedCommand, int max, int seconds) {
        if (session == null) return;
        List<String> argv = rootGranted ? Arrays.asList("su", "-c", "exec " + fixedCommand)
                : Arrays.asList("/system/bin/sh", "-c", "exec " + fixedCommand);
        saveCommand(name, CommandCapture.run(argv, max, seconds));
    }
    private void saveCommand(String name, CommandCapture.Result result) {
        try {
            DiagnosticStore.write(session, name.endsWith(".pb") ? name : name + ".txt", result.data);
            DiagnosticStore.json(session, name + ".status.json", new JSONObject()
                    .put("captured_at_ms", System.currentTimeMillis()).put("exit", result.exit)
                    .put("timeout", result.timeout).put("elapsed_ms", result.elapsedMs)
                    .put("retained_bytes", result.data.length).put("observed_bytes", result.total)
                    .put("truncated", result.total > result.data.length).put("reader_incomplete", result.readerIncomplete)
                    .put("launch_error", result.error));
        } catch (Throwable e) { note("save_" + name, e); }
    }
    private void startLogs() throws IOException {
        // Root command bounded independently even if app is killed. All strings are internal constants.
        String logger = DiagnosticCommands.logger(sessionTag);
        if (rootGranted) {
            logProcess = new ProcessBuilder("su", "-c", DiagnosticCommands.rootLogger(sessionTag)).redirectErrorStream(true).start();
        } else {
            logProcess = new ProcessBuilder("/system/bin/toybox", "timeout", "600", "/system/bin/sh", "-c", "exec " + logger).redirectErrorStream(true).start();
        }
        final Process p = logProcess;
        logOutcome = "running";
        logReader = new Thread(() -> {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
                 OutputStream out = new FileOutputStream(new File(session, "live-logcat.txt"))) {
                String line;
                while ((line = in.readLine()) != null) {
                    if (logStop) break;
                    if (line.matches("FORINXY_LOGCAT_PID=[0-9]{1,10}")) {
                        logcatPid = Long.parseLong(line.substring(line.indexOf('=') + 1)); continue;
                    }
                    byte[] bytes = (line + "\n").getBytes(StandardCharsets.UTF_8);
                    if (logBytes.get() + bytes.length > 4L*1024*1024) { logOutcome = "size_limit"; break; }
                    out.write(bytes); logBytes.addAndGet(bytes.length);
                }
                if ("running".equals(logOutcome)) logOutcome = stopping ? "stopped" : "stream_ended";
            } catch (Throwable e) { logOutcome = e.getClass().getSimpleName(); }
        }, "diagnostic-logcat");
        logReader.setDaemon(true); logReader.start();
        Log.i("ForinxyDiag", "SESSION_START " + session.getName() + " root=" + rootGranted);
    }
    private void stopLogs() {
        Log.i("ForinxyDiag", "SESSION_STOP " + (session == null ? "none" : session.getName()));
        logStop = true;
        // Kill only the PID we started, verified by comm and the unique filter token; no global logcat kill.
        long pid = logcatPid;
        if (rootGranted && pid > 1 && pid < Integer.MAX_VALUE && sessionTag != null) {
            String command = DiagnosticCommands.stopLogger(pid, sessionTag);
            saveCommand("logcat-stop", CommandCapture.run(Arrays.asList("su", "-c", command), 8192, 4));
        }
        Process p = logProcess;
        if (p != null) { p.destroy(); try { if (!p.waitFor(500, TimeUnit.MILLISECONDS)) p.destroyForcibly(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
        if (logReader != null) {
            try { logReader.join(1500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            if (logReader.isAlive()) logOutcome = "reader_not_stopped_output_disabled";
        }
    }
    private void requestStop(String reason) {
        if (!busy) { stopSelf(); return; }
        if (stopping) return;
        stopping = true;
        status("正在结束并保存诊断，请稍等…");
        work.execute(() -> {
            if (session != null) sample("after");
            finish(reason);
        });
    }
    private void finish(String reason) {
        stopping = true;
        try { stopLogs(); copyErrorLog(session); saveState(true, reason); }
        catch (Throwable e) { note("finish", e); }
        status = "诊断已结束，可选附加截图，然后导出 ZIP";
        busy = false;
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf();
    }
    private void saveState(boolean complete, String reason) throws Exception {
        if (session == null) return;
        DiagnosticStore.json(session, "session.json", new JSONObject().put("started_at_ms", startTime)
                .put("updated_at_ms", System.currentTimeMillis()).put("complete", complete).put("reason", reason)
                .put("root_confirmed", rootGranted).put("live_log_status", logOutcome).put("live_log_bytes", logBytes.get())
                .put("snapshot_ring_slots", 4).put("images_automatically_collected", false)
                .put("note", "如果complete=false，可能被系统中断；空日志/缺失调用不能证明没有Hook或排除机制。"));
    }
    private void note(String stage, Throwable e) {
        Log.e("ForinxyDiag", stage, e);
        if (session != null) try (FileWriter out = new FileWriter(new File(session, "collection-errors.txt"), true)) {
            out.write(System.currentTimeMillis() + " " + stage + " " + e + "\n");
        } catch (Exception ignored) { }
    }

    // Copy the persistent hook-path error log into the diagnostic session so it is exported.
    private void copyErrorLog(File session) {
        File source = ErrorLog.FILE;
        if (source == null || !source.isFile()) return;
        try {
            java.nio.file.Files.copy(source.toPath(), new File(session, "hook-errors.log").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Throwable ignored) {
        }
    }
    @Override public void onDestroy() {
        stopping = true;
        logStop = true;
        Process p = logProcess; if (p != null) p.destroy();
        work.shutdownNow();
        if (busy) { busy = false; status = "采集中断；可导出现有文件，session.json可能标记未完成"; }
        super.onDestroy();
    }
}
