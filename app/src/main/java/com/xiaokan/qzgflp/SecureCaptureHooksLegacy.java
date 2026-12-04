package com.xiaokan.qzgflp;

import android.hardware.display.DisplayManager;
import android.os.Build;
import android.view.SurfaceControl;

import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Legacy XposedBridge port of SecureCaptureHooks (LSPosed DisableFlagSecure).
 * Same targets, same semantics; uses XposedBridge.hookMethod directly.
 */
final class SecureCaptureHooksLegacy {
    private static final String TAG = "ForceCapture";

    // Lazy initialization avoids touching StackWalker on older Android releases.
    private static final class WalkerHolder {
        static final java.lang.StackWalker WALKER = java.lang.StackWalker.getInstance(
                java.lang.StackWalker.Option.RETAIN_CLASS_REFERENCE);
    }

    private static final String SYSTEMUI = "com.android.systemui";
    private static final String OPLUS_APPPLATFORM = "com.oplus.appplatform";
    private static final String OPLUS_SCREENSHOT = "com.oplus.screenshot";
    private static final String FLYME_SYSTEMUIEX = "com.flyme.systemuiex";
    private static final String MIUI_SCREENSHOT = "com.miui.screenshot";

    private SecureCaptureHooksLegacy() {
    }

    private static void log(String msg, Throwable t) {
        XposedBridge.log(TAG + ": " + msg);
        if (t != null) {
            XposedBridge.log(t);
        }
    }

    private static void deoptimize(Method method) {
        try {
            XposedBridge.class.getMethod("deoptimizeMethod", Member.class).invoke(null, method);
        } catch (Throwable ignored) {
        }
    }

    private static void deoptimizeMethods(Class<?> clazz, String... names) {
        for (Method method : clazz.getDeclaredMethods()) {
            for (String name : names) {
                if (method.getName().equals(name)) {
                    deoptimize(method);
                }
            }
        }
    }

    static void deoptimizeSystemServer(ClassLoader cl) {
        try {
            deoptimizeMethods(cl.loadClass("com.android.server.wm.WindowStateAnimator"), "createSurfaceLocked");
            deoptimizeMethods(cl.loadClass("com.android.server.wm.WindowManagerService"), "relayoutWindow");
        } catch (Throwable t) {
            log("deoptimize system server failed", t);
        }
        for (int i = 0; i < 20; i++) {
            try {
                Class<?> lambda = cl.loadClass("com.android.server.wm.RootWindowContainer$$ExternalSyntheticLambda" + i);
                if (java.util.function.BiConsumer.class.isAssignableFrom(lambda)) {
                    deoptimizeMethods(lambda, "accept");
                }
            } catch (ClassNotFoundException ignored) {
            }
            try {
                Class<?> inner = cl.loadClass("com.android.server.wm.DisplayContent$" + i);
                if (java.util.function.BiPredicate.class.isAssignableFrom(inner)) {
                    deoptimizeMethods(inner, "test");
                }
            } catch (ClassNotFoundException ignored) {
            }
        }
    }

    static void hookSystemServer(ClassLoader cl) {
        if (Build.VERSION.SDK_INT >= 35) {
            try {
                hookWindowManagerService(cl);
            } catch (Throwable t) {
                log("hook WindowManagerService failed", t);
            }
        }

        if (Build.VERSION.SDK_INT >= 34) {
            try {
                hookActivityTaskManagerService(cl);
            } catch (Throwable t) {
                log("hook ActivityTaskManagerService failed", t);
            }
            try {
                hookHyperOS(cl);
            } catch (ClassNotFoundException ignored) {
            } catch (Throwable t) {
                log("hook HyperOS failed", t);
            }
        }

        try {
            hookScreenCapture(cl);
        } catch (Throwable t) {
            log("hook ScreenCapture failed", t);
        }

        if (Build.VERSION.SDK_INT < 34) {
            try {
                hookActivityManagerService(cl);
            } catch (Throwable t) {
                log("hook ActivityManagerService failed", t);
            }
        }

        try {
            hookDisplayControl(cl);
        } catch (Throwable t) {
            log("hook DisplayControl failed", t);
        }

        try {
            hookVirtualDisplayAdapter(cl);
        } catch (Throwable t) {
            log("hook VirtualDisplayAdapter failed", t);
        }

        try {
            hookScreenshotHardwareBuffer(cl);
        } catch (Throwable t) {
            if (!(t instanceof ClassNotFoundException)) {
                log("hook ScreenshotHardwareBuffer failed", t);
            }
        }

        try {
            hookOneUI(cl);
        } catch (Throwable t) {
            if (!(t instanceof ClassNotFoundException)) {
                log("hook OneUI failed", t);
            }
        }

        try {
            hookWindowState(cl);
        } catch (Throwable t) {
            log("hook WindowState failed", t);
        }

        try {
            hookOplusLongshot(cl);
        } catch (Throwable t) {
            if (!(t instanceof ClassNotFoundException)) {
                log("hook Oplus failed", t);
            }
        }
    }

    static void hookPackage(String packageName, ClassLoader cl) {
        boolean screenshotProcess = SYSTEMUI.equals(packageName) || OPLUS_SCREENSHOT.equals(packageName)
                || OPLUS_APPPLATFORM.equals(packageName) || FLYME_SYSTEMUIEX.equals(packageName)
                || MIUI_SCREENSHOT.equals(packageName);
        if (!screenshotProcess) return;
        log("capture-component scope: " + packageName, null);
        if (OPLUS_SCREENSHOT.equals(packageName) && Build.VERSION.SDK_INT >= 35) {
            try { hookOplusScreenCapture(cl); }
            catch (ClassNotFoundException ignored) { }
            catch (Throwable t) { log("hook OplusScreenCapture failed", t); }
        }
        try { hookScreenshotHardwareBuffer(cl); }
        catch (ClassNotFoundException ignored) { }
        catch (Throwable t) { log("hook ScreenshotHardwareBuffer failed", t); }
        try { hookScreenCapture(cl); }
        catch (Throwable t) { log("hook ScreenCapture in " + packageName + " failed", t); }
    }

    private static void hookWindowState(ClassLoader cl) throws ClassNotFoundException, NoSuchMethodException {
        Class<?> windowStateClazz = cl.loadClass("com.android.server.wm.WindowState");
        ClassLoader systemServerCl = windowStateClazz.getClassLoader();
        Method isSecureLocked = windowStateClazz.getDeclaredMethod("isSecureLocked");
        XposedBridge.hookMethod(isSecureLocked, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                if (Build.VERSION.SDK_INT >= 34) {
                    java.lang.StackWalker walker = WalkerHolder.WALKER;
                    boolean match = walker.walk(frames -> frames.anyMatch(frame ->
                            frame.getDeclaringClass() != null
                                    && frame.getDeclaringClass().getClassLoader() == systemServerCl
                                    && ("setInitialSurfaceControlProperties".equals(frame.getMethodName())
                                    || "createSurfaceLocked".equals(frame.getMethodName()))));
                    if (match) return;
                } else {
                    for (StackTraceElement frame : new Throwable().getStackTrace()) {
                        String name = frame.getMethodName();
                        try {
                            if (("setInitialSurfaceControlProperties".equals(name)
                                    || "createSurfaceLocked".equals(name))
                                    && cl.loadClass(frame.getClassName()).getClassLoader() == systemServerCl) {
                                return;
                            }
                        } catch (ClassNotFoundException ignored) {
                        }
                    }
                }
                param.setResult(Boolean.FALSE);
            }
        });
    }

    private static void hookScreenCapture(ClassLoader cl) throws ClassNotFoundException {
        String[][] variants = {
            {"android.window.ScreenCaptureInternal", "android.window.ScreenCaptureInternal$CaptureArgs"},
            {"android.window.ScreenCapture", "android.window.ScreenCapture$CaptureArgs"},
            {"android.view.SurfaceControl", "android.view.SurfaceControl$CaptureArgs"}
        };
        int installed = 0;
        for (String[] variant : variants) {
            try {
                Class<?> captureClass = cl.loadClass(variant[0]);
                Class<?> argsClass = cl.loadClass(variant[1]);
                Field field;
                boolean intMode;
                try { field = argsClass.getDeclaredField("mSecureContentPolicy"); intMode = true; }
                catch (NoSuchFieldException e) {
                    field = argsClass.getDeclaredField("mCaptureSecureLayers"); intMode = false;
                }
                field.setAccessible(true);
                final Field secureField = field;
                final boolean asInt = intMode;
                final java.util.concurrent.atomic.AtomicBoolean logged = new java.util.concurrent.atomic.AtomicBoolean();
                for (Method method : captureClass.getDeclaredMethods()) {
                    String name = method.getName();
                    Class<?>[] types = method.getParameterTypes();
                    if (!(name.equals("nativeCaptureDisplay") || name.equals("nativeCaptureLayers"))
                            || types.length == 0 || !argsClass.isAssignableFrom(types[0])) continue;
                    XposedBridge.hookMethod(method, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Object arg = param.args[0];
                                if (arg != null && argsClass.isInstance(arg)) {
                                    String previous = CaptureTrace.policy(arg);
                                    if (asInt) secureField.setInt(arg, 1);
                                    else secureField.setBoolean(arg, true);
                                    CaptureTrace.sampled("legacy:" + variant[0], "LEGACY_CAPTURE_ARGS before={" + previous + "} after={" + CaptureTrace.policy(arg) + "}");
                                    if (logged.compareAndSet(false, true))
                                        log("capture args updated in " + variant[0], null);
                                }
                            } catch (Throwable t) { log("capture args update failed", t); }
                        }
                    });
                    installed++;
                }
            } catch (ClassNotFoundException | NoSuchFieldException ignored) {
            } catch (Throwable t) { log("capture variant failed: " + variant[0], t); }
        }
        log("ScreenCapture methods hooked: " + installed, null);
        if (installed == 0) throw new ClassNotFoundException("no compatible ScreenCapture method");
    }

    private static void hookDisplayControl(ClassLoader cl) throws ClassNotFoundException, NoSuchMethodException {
        Class<?> displayControlClazz;
        if (Build.VERSION.SDK_INT >= 34) {
            displayControlClazz = cl.loadClass("com.android.server.display.DisplayControl");
        } else {
            displayControlClazz = SurfaceControl.class;
        }
        String methodName = Build.VERSION.SDK_INT >= 35 ? "createVirtualDisplay" : "createDisplay";
        Method method = displayControlClazz.getDeclaredMethod(methodName, String.class, boolean.class);
        XposedBridge.hookMethod(method, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                if (Build.VERSION.SDK_INT < 34) {
                    boolean target = false;
                    for (StackTraceElement frame : new Throwable().getStackTrace()) {
                        try {
                            if ("createVirtualDisplayLocked".equals(frame.getMethodName())
                                    && cl.loadClass(frame.getClassName()).getClassLoader()
                                            == displayControlClazz.getClassLoader()) {
                                target = true;
                                break;
                            }
                        } catch (ClassNotFoundException ignored) {
                        }
                    }
                    if (!target) return;
                }
                param.args[1] = Boolean.TRUE;
            }
        });
    }

    private static void hookVirtualDisplayAdapter(ClassLoader cl) throws ClassNotFoundException {
        Class<?> adapter = cl.loadClass("com.android.server.display.VirtualDisplayAdapter");
        int installed = 0;
        for (Method method : adapter.getDeclaredMethods()) {
            Class<?>[] types = method.getParameterTypes();
            if (!method.getName().equals("createVirtualDisplayLocked")) continue;
            int n = types.length;
            if (n < 7 || types[2] != int.class || types[n - 2] != int.class
                    || !"android.view.Surface".equals(types[n - 3].getName())
                    || !"android.hardware.display.VirtualDisplayConfig".equals(types[n - 1].getName())) {
                log("skipped unknown virtual display signature: " + method, null);
                continue;
            }
            final int flagIndex = n - 2;
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!(param.args[2] instanceof Integer) || ((Integer) param.args[2] >= 10000 && param.args[1] == null)) return;
                    if (param.args[flagIndex] instanceof Integer)
                        param.args[flagIndex] = (Integer) param.args[flagIndex] | DisplayManager.VIRTUAL_DISPLAY_FLAG_SECURE;
                }
            });
            installed++;
        }
        log("VirtualDisplayAdapter methods hooked: " + installed, null);
    }

    private static void hookActivityTaskManagerService(ClassLoader cl) throws ClassNotFoundException, NoSuchMethodException {
        Class<?> atmsClazz = cl.loadClass("com.android.server.wm.ActivityTaskManagerService");
        Class<?> iBinderClazz = cl.loadClass("android.os.IBinder");
        Class<?> iScreenCaptureObserverClazz = cl.loadClass("android.app.IScreenCaptureObserver");
        Method method = atmsClazz.getDeclaredMethod("registerScreenCaptureObserver", iBinderClazz, iScreenCaptureObserverClazz);
        XposedBridge.hookMethod(method, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                param.setResult(null);
            }
        });
    }

    private static void hookWindowManagerService(ClassLoader cl) throws ClassNotFoundException, NoSuchMethodException {
        Class<?> wmsClazz = cl.loadClass("com.android.server.wm.WindowManagerService");
        Class<?> iScreenRecordingCallbackClazz = cl.loadClass("android.window.IScreenRecordingCallback");
        Method method = wmsClazz.getDeclaredMethod("registerScreenRecordingCallback", iScreenRecordingCallbackClazz);
        XposedBridge.hookMethod(method, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                param.setResult(Boolean.FALSE);
            }
        });
    }

    private static void hookActivityManagerService(ClassLoader cl) throws ClassNotFoundException, NoSuchMethodException {
        Class<?> amsClazz = cl.loadClass("com.android.server.am.ActivityManagerService");
        Method method = amsClazz.getDeclaredMethod("checkPermission", String.class, int.class, int.class);
        XposedBridge.hookMethod(method, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if ("android.permission.CAPTURE_BLACKOUT_CONTENT".equals(param.args[0])) {
                    param.args[0] = "android.permission.READ_FRAME_BUFFER";
                }
            }
        });
    }

    private static void hookHyperOS(ClassLoader cl) throws ClassNotFoundException {
        Class<?> wmsImplClazz = cl.loadClass("com.android.server.wm.WindowManagerServiceImpl");
        hookMethods(wmsImplClazz, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                param.setResult(Boolean.FALSE);
            }
        }, "notAllowCaptureDisplay");
    }

    private static void hookScreenshotHardwareBuffer(ClassLoader cl) throws ClassNotFoundException, NoSuchMethodException {
        String className;
        if (Build.VERSION.SDK_INT >= 34) {
            className = "android.window.ScreenCapture$ScreenshotHardwareBuffer";
        } else {
            className = "android.view.SurfaceControl$ScreenshotHardwareBuffer";
        }
        Class<?> bufferClazz = cl.loadClass(className);
        Method method = bufferClazz.getDeclaredMethod("containsSecureLayers");
        XposedBridge.hookMethod(method, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                param.setResult(Boolean.FALSE);
            }
        });
    }

    private static void hookOplusScreenCapture(ClassLoader cl) throws ClassNotFoundException, NoSuchMethodException {
        Class<?> builderClazz = cl.loadClass("com.oplus.screenshot.OplusScreenCapture$CaptureArgs$Builder");
        Method method = builderClazz.getDeclaredMethod("setUid", long.class);
        XposedBridge.hookMethod(method, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                param.args[0] = -1L;
            }
        });
    }

    private static void hookOplusLongshot(ClassLoader cl) throws ClassNotFoundException {
        Class<?> longshotClazz = cl.loadClass("com.android.server.wm.OplusLongshotMainWindow");
        hookMethods(longshotClazz, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                param.setResult(Boolean.FALSE);
            }
        }, "hasSecure");
    }

    private static void hookOneUI(ClassLoader cl) throws ClassNotFoundException {
        Class<?> controllerClazz = cl.loadClass("com.android.server.wm.WmScreenshotController");
        hookMethods(controllerClazz, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                param.setResult(Boolean.TRUE);
            }
        }, "canBeScreenshotTarget");
    }

    private static void hookMethods(Class<?> clazz, XC_MethodHook hooker, String... names) {
        for (Method method : clazz.getDeclaredMethods()) {
            for (String name : names) {
                if (method.getName().equals(name)) {
                    XposedBridge.hookMethod(method, hooker);
                }
            }
        }
    }
}
