package com.xiaokan.qzgflp;

import android.content.Context;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Explicit user-initiated read-only, capped collection; does not write to system. */
final class DeviceBinaryCollector {
    private static final long TOTAL_LIMIT = 100L * 1024 * 1024;
    private static final int LIB_LIMIT = 20 * 1024 * 1024, APK_LIMIT = 50 * 1024 * 1024;
    private static CommandCapture.Result root(String cmd, int max, int timeout) {
        return CommandCapture.run(Arrays.asList("su", "-c", cmd), max, timeout);
    }
    private static boolean ok(CommandCapture.Result r) {
        return r.exit == 0 && !r.timeout && !r.readerIncomplete && r.error.isEmpty() && r.total == r.data.length;
    }
    private static String txt(CommandCapture.Result r) { return new String(r.data, StandardCharsets.UTF_8); }
    private static boolean magic(byte[] b, boolean apk) {
        return b.length >= 4 && (apk ? b[0]=='P' && b[1]=='K' && b[2]==3 && b[3]==4
                                     : b[0]==0x7f && b[1]=='E' && b[2]=='L' && b[3]=='F');
    }
    private static String hash(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder out = new StringBuilder(); for(byte b:digest) out.append(String.format(Locale.US,"%02x", b & 255));
        return out.toString();
    }
    static String collect(Context context, OutputStream destination) throws Exception {
        CommandCapture.Result id = root("id -u", 1024, 20);
        if (!ok(id) || !txt(id).trim().equals("0")) {
            destination.close(); throw new IOException("未获得Root授权，请在Root管理器允许模块后重试");
        }
        CommandCapture.Result maps = root("p=$(pidof surfaceflinger); set -- $p; test -n \"$1\" && cat /proc/$1/maps", 2*1024*1024, 20);
        CommandCapture.Result pkg = root("pm path com.oplus.screenshot", 32768, 20);
        List<String> paths = new ArrayList<>();
        paths.add("/system/bin/surfaceflinger");
        if (ok(maps)) paths.addAll(CollectorPaths.mapped(txt(maps)));
        if (ok(pkg)) paths.addAll(CollectorPaths.apkPaths(txt(pkg)));
        paths = new ArrayList<>(new LinkedHashSet<>(paths));
        JSONObject meta = new JSONObject().put("module", "1.9.0-wildcard-lsposed-only")
                .put("fingerprint", Build.FINGERPRINT).put("sdk", Build.VERSION.SDK_INT)
                .put("manufacturer", Build.MANUFACTURER).put("model", Build.MODEL)
                .put("maps_read_ok",ok(maps)).put("oplus_screenshot_package_query_ok",ok(pkg))
                .put("system_library_inventory",new JSONArray(ok(maps) ? CollectorPaths.systemLibraryInventory(txt(maps)) : Collections.emptyList()))
                .put("maps_raw_included",false).put("app_private_data_included",false)
                .put("note","Only listed executable/library/APK copies, no logs, screenshots, or user data. No modifications.");
        JSONArray items = new JSONArray(); int saved=0, libSaved=0; long used=0;
        try (ZipOutputStream zip = new ZipOutputStream(destination)) {
            for (String path : paths) {
                boolean apk=path.endsWith(".apk");
                if (!CollectorPaths.safe(path)) continue;
                JSONObject item = new JSONObject().put("source",path);
                items.put(item);
                int limit = apk ? APK_LIMIT : LIB_LIMIT;
                if (TOTAL_LIMIT-used < limit) { item.put("status","skipped_total_limit"); continue; }
                CommandCapture.Result r = root("cat '" + path + "'", limit, 45);
                item.put("bytes_seen",r.total).put("exit",r.exit).put("timeout",r.timeout)
                    .put("truncated",r.total > r.data.length).put("reader_incomplete",r.readerIncomplete);
                if (!ok(r) || !magic(r.data,apk)) { item.put("status","read_failed_or_invalid_format"); continue; }
                String file = String.format(Locale.US,"binary-%02d-%s", saved+1, path.substring(path.lastIndexOf('/')+1));
                zip.putNextEntry(new ZipEntry(file)); zip.write(r.data); zip.closeEntry();
                item.put("status","saved").put("file",file).put("bytes",r.data.length).put("sha256",hash(r.data));
                used += r.data.length; saved++; if(!apk)libSaved++;
            }
            meta.put("items",items).put("saved_files",saved).put("bytes_total",used);
            zip.putNextEntry(new ZipEntry("manifest.json"));
            zip.write(meta.toString(2).getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
        }
        return "采集完成：保存 " + saved + " 个文件，其中系统原生文件 " + libSaved + " 个。请把刚导出的ZIP发回；如数量为0请告知我。";
    }
}
