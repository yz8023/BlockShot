package com.xiaokan.qzgflp;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

/** Read the same metadata the modern framework uses, not a second hardcoded scope list. */
final class ScopeCatalog {
    interface Installed { boolean contains(String packageName); }

    static List<String> recommended() {
        InputStream stream = ScopeCatalog.class.getClassLoader()
                .getResourceAsStream("META-INF/xposed/scope.list");
        if (stream == null) throw new IllegalStateException("推荐作用域文件缺失");
        LinkedHashSet<String> result = new LinkedHashSet<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty() && !line.startsWith("#")) result.add(line);
            }
        } catch (java.io.IOException e) { throw new IllegalStateException("读取推荐作用域失败", e); }
        if (!result.contains("system")) throw new IllegalStateException("推荐列表未包含 system");
        return Collections.unmodifiableList(new ArrayList<>(result));
    }

    static List<String> applicable(List<String> recommended, Installed installed) {
        List<String> result = new ArrayList<>();
        for (String target : recommended)
            if ("system".equals(target) || installed.contains(target)) result.add(target);
        return result;
    }

    static List<String> missing(List<String> applicable, List<String> actual) {
        List<String> result = new ArrayList<>();
        for (String target : applicable) if (!actual.contains(target)) result.add(target);
        return result;
    }

    static String label(String target) {
        switch (target) {
            case "system": return "系统框架";
            case "com.ss.android.ugc.aweme.yyds": return "目标应用(dyyds)";
            case "com.android.systemui": return "系统界面";
            case "com.oplus.screenshot": return "Oplus 截屏";
            case "com.oplus.appplatform": return "Oplus 应用平台";
            case "com.flyme.systemuiex": return "Flyme 系统界面扩展";
            case "com.miui.screenshot": return "MIUI 截屏";
            default: return target;
        }
    }
}
