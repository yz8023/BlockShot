package com.xiaokan.qzgflp;

import android.app.*;
import android.content.Intent;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** UI only; recording continues in a non-exported foreground service. */
final class DiagnosticPanel {
    private static final int IMAGE = 1701, ZIP = 1702, SYSTEM_FILES = 1704, LOGS = 1705;
    private final Activity activity;
    private final Supplier<String> scopeReport;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final TextView state;
    private final Button start, stop, attach, export, delete, systemFiles, exportLogs;
    private boolean visible, working;
    private File exportSession;
    private final Runnable refresh = new Runnable() {
        @Override public void run() { update(); if (visible) main.postDelayed(this, 1000); }
    };
    DiagnosticPanel(Activity activity, LinearLayout parent, Supplier<String> scopeReport) {
        this.activity = activity; this.scopeReport = scopeReport;
        TextView heading = new TextView(activity); heading.setText("截图诊断与日志导出"); heading.setTextSize(18); parent.addView(heading);
        TextView help = new TextView(activity);
        help.setText("开始诊断 → 去目标页面截图 → 截图后立即返回停止 → 可选附加该截图 → 导出 ZIP。采集期间保持模块运行；最多约10分钟。所有文件只保存在本机，保留最近3次。通配定位时不要额外勾选 dyyds。\nRoot增强会收集设备版本、窗口/图层状态及筛选日志，可能含应用名、窗口标题或页面文字；不会自动扫描相册、截图或上传。");
        parent.addView(help);
        state = new TextView(activity); state.setTextSize(14); parent.addView(state);
        start = button(parent, "开始诊断", () -> new AlertDialog.Builder(activity).setTitle("开始本地诊断")
                .setMessage("Root增强只读取诊断信息，不修改系统或自动截屏。请在Root管理器允许并保留本模块授权，否则后续采集可能再次询问。窗口/日志可能含敏感文字。附加截图也可能含个人内容，请只在授权靶场页面复现。导出前可取消；不自动上传。")
                .setPositiveButton("Root增强采集", (d,w) -> begin(true))
                .setNeutralButton("基础采集（无Root）", (d,w) -> begin(false)).setNegativeButton("取消", null).show());
        stop = button(parent, "停止并保存", () -> {
            activity.startService(new Intent(activity, DiagnosticService.class).setAction(DiagnosticService.STOP)); update();
        });
        attach = button(parent, "附加截图（可选）", () -> new AlertDialog.Builder(activity).setTitle("仅附加你选择的图片")
                .setMessage("选择的原图及尺寸/像素统计会加入导出ZIP，可能包含页面上的敏感信息。不会读取其他相册图片。")
                .setPositiveButton("选择该次截图", (d,w) -> {
                    try { activity.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), IMAGE); }
                    catch (Exception e) { message("打开图片选择器失败：" + e.getMessage()); }
                }).setNegativeButton("取消", null).show());
        export = button(parent, "导出诊断 ZIP", () -> {
            exportSession = DiagnosticStore.latest(activity);
            if (exportSession == null) { message("还没有诊断会话"); return; }
            try { activity.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "Forinxy-diagnostic-" + exportSession.getName() + ".zip"), ZIP); }
            catch (Exception e) { message("打开文件保存器失败：" + e.getMessage()); }
        });
        systemFiles = button(parent, "导出本机系统适配文件", () -> new AlertDialog.Builder(activity).setTitle("导出系统组件用于适配？")
                .setMessage("只读方式使用Root提取SurfaceFlinger可执行文件、其相关图形库和Oplus截图组件APK（若可读取），以及系统图形进程加载的系统库路径清单、设备型号与系统版本。不会修改系统，也不采集照片、截图、聊天或应用私有数据。压缩包可能较大且包含厂商专有系统文件，请仅分享给信任的人。不会自动上传。")
                .setPositiveButton("选择位置并导出", (d,w) -> {
                    try { activity.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip")
                            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "Forinxy-system-adaptation.zip"), SYSTEM_FILES); }
                    catch (Exception e) { message("打开文件保存器失败：" + e.getMessage()); }
                }).setNegativeButton("取消", null).show());
        delete = button(parent, "删除本机诊断记录", () -> new AlertDialog.Builder(activity).setTitle("删除本机诊断记录？")
                .setMessage("将删除本模块内的诊断文件及附加图片，不会删除相册原图或已导出的ZIP。")
                .setPositiveButton("删除", (d,w) -> run(() -> { DiagnosticStore.delete(DiagnosticStore.root(activity)); return "本机诊断已删除"; }))
                .setNegativeButton("取消", null).show());
        exportLogs = button(parent, "导出日志到目录", () -> new AlertDialog.Builder(activity).setTitle("导出日志")
                .setMessage("将模块的错误日志（forinxy-errors.log）导出到你选择的目录。日志保存在应用内部存储，不会自动上传。")
                .setPositiveButton("选择目录并导出", (d,w) -> {
                    try { activity.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("*/*")
                            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "forinxy-errors.log"), LOGS); }
                    catch (Exception e) { message("打开文件保存器失败：" + e.getMessage()); }
                }).setNegativeButton("取消", null).show());
        update();
    }
    private Button button(LinearLayout parent, String text, Runnable action) {
        Button button = new Button(activity); button.setText(text); button.setOnClickListener(v -> action.run()); parent.addView(button); return button;
    }
    private void begin(boolean root) {
        if (Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1703);
        }
        Intent intent = new Intent(activity, DiagnosticService.class).setAction(DiagnosticService.START)
                .putExtra("root", root).putExtra("scope_report", scopeReport.get());
        try { activity.startForegroundService(intent); }
        catch (Exception e) { message("启动诊断失败：" + e); }
        main.postDelayed(this::update, 250);
    }
    void onStart() { visible = true; main.removeCallbacks(refresh); main.post(refresh); }
    void onStop() { visible = false; main.removeCallbacks(refresh); }
    void onDestroy() { onStop(); worker.shutdown(); }
    private void update() {
        File latest = DiagnosticStore.latest(activity);
        String text = DiagnosticService.status;
        if (latest != null) text += "\n最近会话：" + latest.getName() + " · " + String.format(Locale.US, "%.1f MiB", DiagnosticStore.size(latest)/1048576.0);
        state.setText(text);
        boolean busy = DiagnosticService.busy;
        start.setEnabled(!busy && !working); stop.setEnabled(busy); systemFiles.setEnabled(!busy && !working);
        attach.setEnabled(!busy && !working && latest != null);
        export.setEnabled(!busy && !working && latest != null); delete.setEnabled(!busy && !working && latest != null);
        exportLogs.setEnabled(!busy && !working);
    }
    private interface Task { String run() throws Exception; }
    private void run(Task task) {
        working = true; update();
        worker.execute(() -> {
            String result;
            try { result = task.run(); } catch (Throwable e) { result = "操作失败：" + e.getClass().getSimpleName() + " " + e.getMessage(); }
            String text = result;
            main.post(() -> { working = false; if (!activity.isDestroyed()) { update(); message(text); } });
        });
    }
    private void message(String text) {
        if (!activity.isFinishing() && !activity.isDestroyed()) new AlertDialog.Builder(activity).setMessage(text).setPositiveButton("确定", null).show();
    }
    boolean onResult(int request, int result, Intent data) {
        if (request != IMAGE && request != ZIP && request != SYSTEM_FILES && request != LOGS) return false;
        if (result != Activity.RESULT_OK || data == null || data.getData() == null) return true;
        Uri uri = data.getData();
        if (DiagnosticService.busy) { message("正在采集，请先停止"); return true; }
        if (request == LOGS) {
            run(() -> {
                String logText = ErrorLog.read();
                if (logText.isEmpty()) return "暂无错误日志。";
                OutputStream out = activity.getContentResolver().openOutputStream(uri, "w");
                if (out == null) throw new IOException("无法写入选择的位置");
                try { out.write(logText.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
                finally { out.close(); }
                return "日志已导出到你选择的目录（" + ErrorLog.path() + "，" + logText.length() + " 字符）。请检查后把文件发到对话中。";
            });
        } else if (request == SYSTEM_FILES) {
            run(() -> {
                OutputStream out = activity.getContentResolver().openOutputStream(uri, "w");
                if (out == null) throw new IOException("无法写入选择的位置");
                return DeviceBinaryCollector.collect(activity, out);
            });
        } else if (request == IMAGE) {
            final File selected = DiagnosticStore.latest(activity);
            if (selected != null) run(() -> attachScreenshot(selected, uri));
        } else {
            final File selected = exportSession;
            if (selected != null) run(() -> {
                OutputStream out = activity.getContentResolver().openOutputStream(uri, "w");
                if (out == null) throw new IOException("无法写入选择的位置");
                DiagnosticStore.export(selected, out);
                return "ZIP已导出到你选择的位置。请检查后把该ZIP发到对话中；模块没有自动上传。";
            });
        }
        return true;
    }
    private String attachScreenshot(File session, Uri uri) throws Exception {
        File tmp = new File(session, ".pending-screenshot");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long total = 0;
        try {
            try (InputStream in = activity.getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(tmp)) {
                if (in == null) throw new IOException("无法读取选择的图片");
                byte[] bytes = new byte[16384]; int n;
                while ((n = in.read(bytes)) != -1) {
                    total += n; if (total > 12L*1024*1024) throw new IOException("图片超过12 MiB限制");
                    digest.update(bytes,0,n); out.write(bytes,0,n);
                }
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(tmp.getPath(), bounds);
            if (bounds.outWidth < 1 || bounds.outHeight < 1 || (long)bounds.outWidth*bounds.outHeight > 100000000L
                    || bounds.outWidth > 32768 || bounds.outHeight > 32768) throw new IOException("图片格式或尺寸不受支持");
            BitmapFactory.Options options = new BitmapFactory.Options(); options.inSampleSize = 1;
            while (Math.max(bounds.outWidth,bounds.outHeight)/options.inSampleSize > 512) options.inSampleSize *= 2;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bitmap = BitmapFactory.decodeFile(tmp.getPath(),options);
            JSONObject info = new JSONObject().put("attached_at_ms",System.currentTimeMillis()).put("bytes",total)
                    .put("width",bounds.outWidth).put("height",bounds.outHeight).put("mime",bounds.outMimeType)
                    .put("user_selected",true).put("analysis_note","降采样统计不能证明防截屏原因；用户选择的图片不一定是本次截图。");
            StringBuilder hex = new StringBuilder(); for(byte b:digest.digest()) hex.append(String.format(Locale.US,"%02x",b&255));
            info.put("sha256",hex.toString());
            if (bitmap != null) {
                try {
                    int w=bitmap.getWidth(),h=bitmap.getHeight(),white=0,black=0,transparent=0;
                    int[] row=new int[w];
                    for(int y=0;y<h;y++) { bitmap.getPixels(row,0,w,0,y,w,1); for(int p:row) {
                        int a=Color.alpha(p),r=Color.red(p),g=Color.green(p),b=Color.blue(p);
                        if(a<16) transparent++; else if(a>240) { if(r>=247&&g>=247&&b>=247)white++; if(r<=8&&g<=8&&b<=8)black++; }
                    }}
                    info.put("sample_width",w).put("sample_height",h).put("near_white_ratio",white/(double)(w*h))
                            .put("near_black_ratio",black/(double)(w*h)).put("transparent_ratio",transparent/(double)(w*h));
                } finally { bitmap.recycle(); }
            }
            String suffix="image/png".equals(bounds.outMimeType)?"png":"image/jpeg".equals(bounds.outMimeType)?"jpg":"image/webp".equals(bounds.outMimeType)?"webp":"image";
            File[] previous=session.listFiles(f->f.getName().startsWith("screenshot."));
            File destination = new File(session,"screenshot."+suffix);
            // Remove prior attachment only after new image has passed validation.
            if (previous!=null) for(File f:previous) if(!f.delete())throw new IOException("无法替换旧截图");
            if(!tmp.renameTo(destination))throw new IOException("截图保存失败");
            DiagnosticStore.json(session,"screenshot-info.json",info);
            return "选中的原图与像素统计已加入本次诊断，导出ZIP时会一并包含。";
        } finally { if(tmp.exists())tmp.delete(); }
    }
}
