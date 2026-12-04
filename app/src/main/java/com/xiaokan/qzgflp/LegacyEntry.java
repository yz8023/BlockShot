package com.xiaokan.qzgflp;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Legacy XposedBridge entry (assets/xposed_init), loaded by Xposed-family
 * frameworks without modern libxposed API support. Mirrors HookEntry.
 */
public final class LegacyEntry implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        XposedBridge.log("ForceCapture: legacy entry loaded in " + lpparam.packageName);
        CaptureTrace.event("LEGACY_MODULE_LOADED 1.9.0 package=" + lpparam.packageName);
        if ("com.ss.android.ugc.aweme.yyds".equals(lpparam.packageName)) {
            XposedBridge.log("ForceCaptureLab: installing opt-in legacy target hooks");
            new org.lab.capture.HookEntry().handleLoadPackage(lpparam);
        } else if ("android".equals(lpparam.packageName)) {
            SecureCaptureHooksLegacy.deoptimizeSystemServer(lpparam.classLoader);
            SecureCaptureHooksLegacy.hookSystemServer(lpparam.classLoader);
        } else {
            SecureCaptureHooksLegacy.hookPackage(lpparam.packageName, lpparam.classLoader);
        }
    }
}
