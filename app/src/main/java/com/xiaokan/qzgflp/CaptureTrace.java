package com.xiaokan.qzgflp;

import android.util.Log;
import java.lang.reflect.Field;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Logcat bridge: method names and capture policy fields only, never window titles or pixels. */
final class CaptureTrace {
    private static final ConcurrentHashMap<String, AtomicLong> deadlines = new ConcurrentHashMap<>();
    static void event(String text) {
        try { Log.i("ForinxyCapture", text); } catch (Throwable ignored) { }
    }
    static void sampled(String key, String text) {
        AtomicLong gate = deadlines.get(key);
        if (gate == null) {
            if (deadlines.size() > 256) return;
            AtomicLong candidate = new AtomicLong();
            AtomicLong previous = deadlines.putIfAbsent(key, candidate);
            gate = previous == null ? candidate : previous;
        }
        long now = System.nanoTime(), next = gate.get();
        if (now >= next && gate.compareAndSet(next, now + 1000000000L)) event(text);
    }
    static String policy(Object args) {
        if (args == null) return "null_args";
        StringBuilder out = new StringBuilder(args.getClass().getName());
        for (String name : new String[]{"mCaptureSecureLayers", "mSecureContentPolicy", "mAllowProtected", "mUid"}) {
            try {
                Class<?> c = args.getClass(); Field f = null;
                while (c != null && f == null) { try { f = c.getDeclaredField(name); } catch (NoSuchFieldException e) { c = c.getSuperclass(); } }
                if (f != null) { f.setAccessible(true); Object value=f.get(args); if(value instanceof Number || value instanceof Boolean)out.append(' ').append(name).append('=').append(value); }
            } catch (Throwable ignored) { }
        }
        return out.toString();
    }
}
