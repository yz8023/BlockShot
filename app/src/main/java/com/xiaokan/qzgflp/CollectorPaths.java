package com.xiaokan.qzgflp;

import java.util.*;

/** Restrict root reads to system graphics libraries and the fixed Oplus screenshot APK. */
final class CollectorPaths {
    static boolean safe(String p) {
        return p != null && p.matches("/[A-Za-z0-9_+.,=@:/~-]+") && !p.contains("..") && !p.contains("//");
    }
    static boolean systemPath(String p) {
        return safe(p) && (p.startsWith("/system/") || p.startsWith("/system_ext/") ||
            p.startsWith("/product/") || p.startsWith("/vendor/") || p.startsWith("/odm/") ||
            p.startsWith("/apex/") || p.startsWith("/my_product/") || p.startsWith("/my_system/") ||
            p.startsWith("/my_manifest/"));
    }
    static boolean relevantMappedLibrary(String path) {
        if (!systemPath(path) || !path.endsWith(".so")) return false;
        String name = path.substring(path.lastIndexOf('/')+1).toLowerCase(Locale.ROOT);
        return name.contains("surfaceflinger") || name.contains("compositionengine") ||
            name.contains("renderengine") || name.equals("libgui.so") || name.equals("libui.so") ||
            name.contains("screenshot") || name.contains("screencapture") || name.startsWith("libsfext") ||
            name.startsWith("libsf_ext") || name.startsWith("libsfplugin");
    }
    static List<String> mapped(String maps) {
        Set<String> paths = new TreeSet<>();
        for (String line : maps.split("\\n")) {
            int at = line.indexOf('/');
            if (at >= 0) { String path = line.substring(at).trim(); if (relevantMappedLibrary(path)) paths.add(path); }
        }
        List<String> result = new ArrayList<>();
        for (String p : paths) { if (result.size() == 16) break; result.add(p); }
        return result;
    }
    static List<String> systemLibraryInventory(String maps) {
        Set<String> paths = new TreeSet<>();
        for (String line : maps.split("\n")) {
            int at = line.indexOf('/');
            if (at >= 0) { String p = line.substring(at).trim(); if (systemPath(p) && p.endsWith(".so")) paths.add(p); }
        }
        List<String> result = new ArrayList<>();
        for (String p : paths) { if (result.size() == 512) break; result.add(p); }
        return result;
    }
    static List<String> apkPaths(String output) {
        List<String> result = new ArrayList<>();
        for (String line : output.split("\\n")) {
            if (!line.startsWith("package:")) continue;
            String p=line.substring(8).trim();
            if ((systemPath(p) || (safe(p) && p.startsWith("/data/app/"))) && p.endsWith(".apk") && !result.contains(p)) {
                result.add(p); if (result.size()==3) break;
            }
        }
        return result;
    }
}
