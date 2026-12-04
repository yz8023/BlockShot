package com.xiaokan.qzgflp;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import java.lang.ref.WeakReference;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/** Owns the single process-wide service listener; never retains an Activity. */
public final class ScopeApp extends Application {
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile XposedService service;
    final ScopeRequestGate autoScopeGate = new ScopeRequestGate();
    private WeakReference<MainActivity> activity = new WeakReference<>(null);

    @Override public void onCreate() {
        super.onCreate();
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override public void onServiceBind(XposedService bound) {
                service = bound;
                main.post(() -> notifyActivity());
            }
            @Override public void onServiceDied(XposedService dead) {
                if (service == dead) service = null;
                main.post(() -> notifyActivity());
            }
        });
    }
    XposedService service() { return service; }
    void attach(MainActivity a) { activity = new WeakReference<>(a); }
    void detach(MainActivity a) { if (activity.get() == a) activity.clear(); }
    private void notifyActivity() {
        MainActivity a = activity.get();
        if (a != null) a.onScopeServiceChanged();
    }
}
