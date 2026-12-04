package com.xiaokan.qzgflp;

import android.content.Context;
import android.os.Build;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class DiagnosticStore {
    static File root(Context c) { return new File(c.getFilesDir(), "diagnostics"); }
    static File latest(Context c) {
        File[] list = root(c).listFiles(File::isDirectory);
        if (list == null || list.length == 0) return null;
        Arrays.sort(list, Comparator.comparing(File::getName));
        return list[list.length - 1];
    }
    static File create(Context c) throws IOException {
        File root = root(c);
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("诊断目录创建失败");
        File[] previous = root.listFiles(File::isDirectory);
        if (previous != null) {
            Arrays.sort(previous, Comparator.comparing(File::getName));
            for (int i = 0; i < previous.length - 2; i++) delete(previous[i]);
        }
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date());
        File session = new File(root, stamp);
        if (!session.mkdir()) throw new IOException("会话创建失败");
        return session;
    }
    static void write(File dir, String name, byte[] data) throws IOException {
        try (FileOutputStream out = new FileOutputStream(new File(dir, name))) { out.write(data); }
    }
    static void text(File dir, String name, String text) throws IOException {
        write(dir, name, text.getBytes(StandardCharsets.UTF_8));
    }
    static void json(File dir, String name, JSONObject data) throws IOException {
        try { text(dir, name, data.toString(2)); }
        catch (org.json.JSONException e) { throw new IOException(e); }
    }
    static long size(File dir) {
        if (dir == null) return 0;
        File[] files = dir.listFiles(); long result = 0;
        if (files != null) for (File f : files) if (f.isFile()) result += f.length();
        return result;
    }
    static void delete(File file) {
        File[] list = file.listFiles();
        if (list != null) for (File f : list) delete(f);
        file.delete();
    }
    static JSONObject device() throws org.json.JSONException {
        return new JSONObject().put("module", "1.9.0-wildcard-lsposed-only")
                .put("applicationId", "Forinxy.unblock.screenshort")
                .put("sdk", Build.VERSION.SDK_INT).put("release", Build.VERSION.RELEASE)
                .put("manufacturer", Build.MANUFACTURER).put("model", Build.MODEL)
                .put("fingerprint", Build.FINGERPRINT).put("abis", Arrays.toString(Build.SUPPORTED_ABIS))
                .put("serial_or_imei_collected", false).put("automatic_screenshot_collection", false);
    }
    static void export(File session, OutputStream destination) throws IOException {
        String parent = session.getCanonicalPath() + File.separator;
        File[] list = session.listFiles(f -> f.isFile() && !f.getName().startsWith("."));
        if (list == null) throw new IOException("诊断文件不存在");
        Arrays.sort(list, Comparator.comparing(File::getName));
        try (ZipOutputStream zip = new ZipOutputStream(destination)) {
            byte[] bytes = new byte[16384];
            for (File f : list) {
                if (!f.getCanonicalPath().startsWith(parent)) throw new IOException("拒绝外部文件路径");
                zip.putNextEntry(new ZipEntry(f.getName()));
                try (InputStream in = new FileInputStream(f)) {
                    int n; while ((n = in.read(bytes)) != -1) zip.write(bytes, 0, n);
                }
                zip.closeEntry();
            }
        }
    }
}
