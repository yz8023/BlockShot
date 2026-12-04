package org.lab.capture;

import android.app.Activity;
import android.os.Build;
import android.view.SurfaceView;
import android.view.Window;
import android.view.WindowManager;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** Legacy Xposed API; hooks execute only inside the explicitly named lab package. */
public final class HookEntry implements IXposedHookLoadPackage {
    private static final String TARGET = "com.ss.android.ugc.aweme.yyds";
    private static final String SECURE_SURFACE = "yyds.ᲇᲇᛷ";
    private static void log(String s) { XposedBridge.log("[LabCapture] " + s); }
    private interface Installer { void install() throws Throwable; }
    private static void install(String name, Installer installer) {
        try { installer.install(); log("installed " + name); }
        catch (Throwable e) { log("FAILED " + name + ": " + e); }
    }
    private static void strip(WindowManager.LayoutParams lp, String where) {
        if ((lp.flags & Flags.SECURE) != 0) {
            lp.flags = Flags.withoutSecure(lp.flags);
            log(where + " removed FLAG_SECURE");
        }
    }

    // Called only after the target Application constructor has loaded its native library.
    // The target invokes this one native method immediately after attaching its SurfacePackage,
    // and invokes it again during relayout. Its return value is not used for control flow there.
    private static void installTargetNative(ClassLoader loader) {
        install("target SurfacePackage native helper", () -> {
            Class<?> helper = XposedHelpers.findClass("yyds.ᲀᛲᛳᛷ", loader);
            Class<?> pkg = XposedHelpers.findClass(
                "android.view.SurfaceControlViewHost$SurfacePackage", null);
            XposedHelpers.findAndHookMethod(helper, "ᲁᛴᛵ", pkg, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    log("target SurfacePackage native helper intercepted; returning false");
                    param.setResult(false);
                }
            });
        });
    }

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam p) {
        if (!TARGET.equals(p.packageName)) return;
        log("loading in process " + p.processName);

        install("Window.setFlags", () -> XposedHelpers.findAndHookMethod(Window.class,
            "setFlags", int.class, int.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    int flags = (Integer) param.args[0];
                    if ((flags & Flags.SECURE) != 0) {
                        param.args[0] = Flags.withoutSecure(flags);
                        // Keep the caller's mask unchanged: a set SECURE request becomes a clear.
                        log("Window.setFlags removed FLAG_SECURE");
                    }
                }
            }));
        // Covers callers directly replacing attributes (including dialogs).
        install("Window.setAttributes", () -> XposedHelpers.findAndHookMethod(Window.class,
            "setAttributes", WindowManager.LayoutParams.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args[0] instanceof WindowManager.LayoutParams)
                        strip((WindowManager.LayoutParams) param.args[0], "Window.setAttributes");
                }
            }));
        // Direct WindowManager writes are an additional defensive path; this is not evidence that
        // the lab APK itself uses these calls for screen protection.
        install("WindowManagerGlobal.addView/updateViewLayout", () -> {
            Class<?> global = XposedHelpers.findClass("android.view.WindowManagerGlobal", null);
            XC_MethodHook callback = new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    for (Object arg : param.args)
                        if (arg instanceof WindowManager.LayoutParams)
                            strip((WindowManager.LayoutParams) arg, "WindowManagerGlobal");
                }
            };
            XposedBridge.hookAllMethods(global, "addView", callback);
            XposedBridge.hookAllMethods(global, "updateViewLayout", callback);
        });
        // Optional framework paths: scoped to this process, not system_server. They are
        // supplementary; static analysis has not proven the sample calls them directly.
        install("SurfaceControl.Builder.setSecure", () -> {
            Class<?> builder = XposedHelpers.findClass("android.view.SurfaceControl$Builder", null);
            XposedHelpers.findAndHookMethod(builder, "setSecure", boolean.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (Boolean.TRUE.equals(param.args[0])) {
                        param.args[0] = false;
                        log("SurfaceControl.Builder.setSecure(true) -> false");
                    }
                }
            });
        });
        install("SurfaceControl.Transaction.setSecure", () -> {
            Class<?> txn = XposedHelpers.findClass("android.view.SurfaceControl$Transaction", null);
            Class<?> control = XposedHelpers.findClass("android.view.SurfaceControl", null);
            XposedHelpers.findAndHookMethod(txn, "setSecure", control, boolean.class,
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.args[1])) {
                            param.args[1] = false;
                            log("SurfaceControl.Transaction.setSecure(true) -> false");
                        }
                    }
                });
        });
        // Timing matters: MainApp constructor loads the library. Hook afterwards rather than
        // replacing the native method before RegisterNatives has had a chance to run.
        install("MainApp constructor for native hook", () -> XposedHelpers.findAndHookConstructor(
            "com.ss.android.ugc.awemes.MainApp", p.classLoader, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.hasThrowable()) {
                        log("MainApp constructor failed; native hook not installed");
                        return;
                    }
                    installTargetNative(p.classLoader);
                }
            }));
        // Do not alter unrelated SurfaceViews even inside the target process.
        install("target SurfaceView.setSecure", () -> XposedHelpers.findAndHookMethod(
            SurfaceView.class, "setSecure", boolean.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (SECURE_SURFACE.equals(param.thisObject.getClass().getName())
                            && Boolean.TRUE.equals(param.args[0])) {
                        param.args[0] = false;
                        log("target SurfaceView.setSecure(true) -> false");
                    }
                }
            }));
        if (Build.VERSION.SDK_INT >= 33) {
            install("Activity.setRecentsScreenshotEnabled", () -> XposedHelpers.findAndHookMethod(
                Activity.class, "setRecentsScreenshotEnabled", boolean.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if ("com.ss.android.ugc.awemes.MainActivity".equals(
                                param.thisObject.getClass().getName())
                                && Boolean.FALSE.equals(param.args[0])) {
                            param.args[0] = true;
                            log("MainActivity recents screenshot enabled");
                        }
                    }
                }));
        }
    }
}
