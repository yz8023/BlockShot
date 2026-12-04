package com.xiaokan.qzgflp;

import android.util.Log;
import android.util.Pair;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/** Modern API102 lifecycle. New scope injection still requires process restart. */
public final class HookEntry extends XposedModule {
    private static final String TAG = "ForceCapture";
    private String scope;
    private ClassLoader loader;
    private HookSession session;

    @Override public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        log(Log.INFO, TAG, "1.9.0 loaded in " + param.getProcessName());
        CaptureTrace.event("MODULE_LOADED 1.9.0 process=" + param.getProcessName());
    }

    private boolean reloadable() {
        return scope != null && loader != null && ScopeCatalog.recommended().contains(scope);
    }

    private void installCapture(boolean coldStart) {
        session = new HookSession(this);
        SecureCaptureHooks hooks = new SecureCaptureHooks(this, session);
        if ("system".equals(scope)) {
            if (coldStart) hooks.deoptimizeSystemServer(loader);
            hooks.hookSystemServer(loader);
        } else {
            hooks.hookPackage(scope, loader);
        }
        log(Log.INFO, TAG, "1.9.0 installed capture hooks=" + session.size() + " scope=" + scope);
    }

    @Override public void onSystemServerStarting(XposedModuleInterface.SystemServerStartingParam param) {
        scope = "system";
        loader = param.getClassLoader();
        // Run the SurfaceFlinger native patcher (fingerprint-gated) before hooks.
        runSfPatcher();
        installCapture(true);
    }

    private void runSfPatcher() {
        try {
            String fp = getProp("ro.build.fingerprint");
            log(Log.INFO, TAG, "SF patcher fingerprint=" + fp);
            boolean matched = fp != null
                    && fp.contains("PLG110") && fp.contains("BP2A.250605.015");
            if (!matched) {
                log(Log.WARN, TAG, "SF patcher: fingerprint mismatch, skipping native patch");
                ErrorLog.write("SF_PATCHER", "fingerprint mismatch, skipping native patch: " + fp, null);
                return;
            }
            SfPatcher patcher = new SfPatcher();
            String status = patcher.onBoot();
            log(Log.INFO, TAG, "SF patcher onBoot status=" + status);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "SF patcher failed", t);
            ErrorLog.write("SF_PATCHER", "runSfPatcher threw", t);
        }
    }

    private String getProp(String name) {
        try {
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

    @Override public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (!param.isFirstPackage()) return;
        scope = param.getPackageName();
        loader = param.getClassLoader();
        if ("com.ss.android.ugc.aweme.yyds".equals(scope)) {
            log(Log.INFO, TAG, "installing opt-in target fallback; this process requires restart on update");
            new LabTargetHooks(this).install(loader);
        } else {
            installCapture(true);
        }
    }

    @Override public boolean onHotReloading(XposedModuleInterface.HotReloadingParam param) {
        // The target's native callback is installed only after Application construction.
        // Replaying its constructor hook into a live app would silently miss that event.
        if (!reloadable()) {
            log(Log.WARN, TAG, "hot reload declined; restart this process to update target/init hooks");
            return false;
        }
        // Framework-owned types only: avoid casts to classes from the old module ClassLoader.
        param.setSavedInstanceState(Pair.create(scope, loader));
        log(Log.INFO, TAG, "hot reload prepared scope=" + scope);
        return true;
    }

    @Override public void onHotReloaded(XposedModuleInterface.HotReloadedParam param) {
        Object state = param.getSavedInstanceState();
        if (!(state instanceof Pair)) {
            log(Log.ERROR, TAG, "hot reload missing saved state; old hooks retained; restart required");
            ErrorLog.write("HOT_RELOAD", "hot reload missing saved state; old hooks retained; restart required", null);
            return;
        }
        Pair<?, ?> saved = (Pair<?, ?>) state;
        if (!(saved.first instanceof String) || !(saved.second instanceof ClassLoader)) {
            log(Log.ERROR, TAG, "hot reload incompatible state; old hooks retained; restart required");
            ErrorLog.write("HOT_RELOAD", "hot reload incompatible state; old hooks retained; restart required", null);
            return;
        }
        scope = (String) saved.first;
        loader = (ClassLoader) saved.second;
        if ("system".equals(scope) != param.isSystemServer() || !reloadable()) {
            log(Log.ERROR, TAG, "hot reload scope mismatch; old hooks retained; restart required");
            ErrorLog.write("HOT_RELOAD", "hot reload scope mismatch; old hooks retained; restart required", null);
            return;
        }
        try {
            installCapture(false);
            if (session.size() == 0 && !param.getOldHookHandles().isEmpty()) {
                log(Log.ERROR, TAG, "hot reload installed zero hooks; old hooks retained; restart required");
                ErrorLog.write("HOT_RELOAD", "hot reload installed zero hooks; old hooks retained; restart required", null);
                return;
            }
            CaptureTrace.event("HOT_RELOAD new_hook_count=" + session.size() + " scope=" + scope);
            int retired = session.retireRemoved(param.getOldHookHandles());
            log(Log.INFO, TAG, "hot reload finished; hooks=" + session.size() + " retired=" + retired
                    + "; verify failures above and perform screenshot test");
        } catch (Throwable error) {
            log(Log.ERROR, TAG, "hot reload incomplete; unreplaced old hooks retained; restart required", error);
            ErrorLog.write("HOT_RELOAD", "hot reload incomplete; unreplaced old hooks retained; restart required", error);
        }
    }
}
