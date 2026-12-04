package com.xiaokan.qzgflp;

import android.app.Activity;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.util.Log;
import android.view.SurfaceControl;
import android.view.SurfaceView;
import android.view.Window;
import android.view.WindowManager;

import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import io.github.libxposed.api.XposedInterface;

/** System/capture-process candidate hooks. Not a guarantee of app-independent capture. */
final class SecureCaptureHooks {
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

    private final XposedInterface module;
    private final HookSession session;

    SecureCaptureHooks(XposedInterface module, HookSession session) {
        this.module = module;
        this.session = session;
    }

    private void hook(Executable method, XposedInterface.Hooker callback) {
        session.install(method, callback);
        module.log(Log.INFO, TAG, "installed " + method.toGenericString());
    }

    private void logError(String msg, Throwable t) {
        module.log(Log.ERROR, TAG, msg, t);
        CaptureTrace.event("INSTALL_OR_CAPTURE_ERROR " + msg + " " + t.getClass().getSimpleName());
        ErrorLog.write("SECURE_CAPTURE_HOOK", msg, t);
    }

    void deoptimizeSystemServer(ClassLoader cl) {
        try {
            deoptimizeMethods(cl.loadClass("com.android.server.wm.WindowStateAnimator"), "createSurfaceLocked");
            deoptimizeMethods(cl.loadClass("com.android.server.wm.WindowManagerService"), "relayoutWindow");
        } catch (Throwable t) {
            logError("deoptimize system server failed", t);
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

    void hookSystemServer(ClassLoader cl) {
        if (Build.VERSION.SDK_INT >= 35) {
            try {
                hookWindowManagerService(cl);
            } catch (Throwable t) {
                logError("hook WindowManagerService failed", t);
            }
        }

        if (Build.VERSION.SDK_INT >= 34) {
            try {
                hookActivityTaskManagerService(cl);
            } catch (Throwable t) {
                logError("hook ActivityTaskManagerService failed", t);
            }
            try {
                hookHyperOS(cl);
            } catch (ClassNotFoundException ignored) {
            } catch (Throwable t) {
                logError("hook HyperOS failed", t);
            }
        }

        try {
            hookScreenCapture(cl);
        } catch (Throwable t) {
            logError("hook ScreenCapture failed", t);
        }

        if (Build.VERSION.SDK_INT < 34) {
            try {
                hookActivityManagerService(cl);
            } catch (Throwable t) {
                logError("hook ActivityManagerService failed", t);
            }
        }

        try {
            hookDisplayControl(cl);
        } catch (Throwable t) {
            logError("hook DisplayControl failed", t);
        }

        try {
            hookVirtualDisplayAdapter(cl);
        } catch (Throwable t) {
            logError("hook VirtualDisplayAdapter failed", t);
        }

        try {
            hookScreenshotHardwareBuffer(cl);
        } catch (Throwable t) {
            if (!(t instanceof ClassNotFoundException)) {
                logError("hook ScreenshotHardwareBuffer failed", t);
            }
        }

        try {
            hookOneUI(cl);
        } catch (Throwable t) {
            if (!(t instanceof ClassNotFoundException)) {
                logError("hook OneUI failed", t);
            }
        }

        try {
            hookWindowState(cl);
        } catch (Throwable t) {
            logError("hook WindowState failed", t);
        }

        try {
            hookOplusLongshot(cl);
        } catch (Throwable t) {
            if (!(t instanceof ClassNotFoundException)) {
                logError("hook Oplus failed", t);
            }
        }

        // Global framework hooks: these classes are loaded by the boot class loader
        // and shared across all processes. Hooking them in system_server makes the
        // secure-flag removal effective for ALL apps (including dyyds) without
        // needing to scope the target package.
        try {
            hookGlobalSecureFlags(cl);
        } catch (Throwable t) {
            logError("hookGlobalSecureFlags failed", t);
        }
    }

    /**
     * Hook framework secure-flag methods globally. SurfaceControl, Window,
     * WindowManagerGlobal, SurfaceView, and Activity are boot-class-loader types
     * shared by every process, so hooks installed here affect all apps.
     */
    private void hookGlobalSecureFlags(ClassLoader cl) throws Exception {
        int installed = 0;
        final int SECURE = 0x2000;

        // Window.setFlags: strip FLAG_SECURE from the flags argument.
        try {
            Method setFlags = Window.class.getDeclaredMethod("setFlags", int.class, int.class);
            hook(setFlags, chain -> {
                int flags = (Integer) chain.getArg(0);
                if ((flags & SECURE) == 0) return chain.proceed();
                Object[] args = chain.getArgs().toArray();
                args[0] = flags & ~SECURE;
                module.log(Log.INFO, TAG, "global Window.setFlags removed FLAG_SECURE", null);
                return chain.proceed(args);
            });
            installed++;
        } catch (Throwable t) { logError("global Window.setFlags failed", t); }

        // Window.setAttributes: strip FLAG_SECURE from LayoutParams.
        try {
            Method setAttrs = Window.class.getDeclaredMethod("setAttributes", WindowManager.LayoutParams.class);
            hook(setAttrs, chain -> {
                Object a = chain.getArg(0);
                if (a instanceof WindowManager.LayoutParams && (((WindowManager.LayoutParams) a).flags & SECURE) != 0) {
                    ((WindowManager.LayoutParams) a).flags &= ~SECURE;
                    module.log(Log.INFO, TAG, "global Window.setAttributes removed FLAG_SECURE", null);
                }
                return chain.proceed();
            });
            installed++;
        } catch (Throwable t) { logError("global Window.setAttributes failed", t); }

        // WindowManagerGlobal.addView/updateViewLayout: strip FLAG_SECURE from LayoutParams.
        try {
            Class<?> wmg = Class.forName("android.view.WindowManagerGlobal");
            for (Method method : wmg.getDeclaredMethods()) {
                if (!method.getName().equals("addView") && !method.getName().equals("updateViewLayout")) continue;
                hook(method, chain -> {
                    for (Object a : chain.getArgs())
                        if (a instanceof WindowManager.LayoutParams && (((WindowManager.LayoutParams) a).flags & SECURE) != 0) {
                            ((WindowManager.LayoutParams) a).flags &= ~SECURE;
                        }
                    return chain.proceed();
                });
                installed++;
            }
        } catch (Throwable t) { logError("global WindowManagerGlobal failed", t); }

        // SurfaceControl.Builder.setSecure: force false.
        try {
            Class<?> builder = Class.forName("android.view.SurfaceControl$Builder");
            Method setSecure = builder.getDeclaredMethod("setSecure", boolean.class);
            hook(setSecure, chain -> {
                if (!Boolean.TRUE.equals(chain.getArg(0))) return chain.proceed();
                Object[] args = chain.getArgs().toArray(); args[0] = false;
                module.log(Log.INFO, TAG, "global SurfaceControl.Builder.setSecure(true) -> false", null);
                return chain.proceed(args);
            });
            installed++;
        } catch (Throwable t) { logError("global SurfaceControl.Builder.setSecure failed", t); }

        // SurfaceControl.Transaction.setSecure: force false.
        try {
            Class<?> transaction = Class.forName("android.view.SurfaceControl$Transaction");
            Class<?> control = Class.forName("android.view.SurfaceControl");
            Method setSecure = transaction.getDeclaredMethod("setSecure", control, boolean.class);
            hook(setSecure, chain -> {
                if (!Boolean.TRUE.equals(chain.getArg(1))) return chain.proceed();
                Object[] args = chain.getArgs().toArray(); args[1] = false;
                module.log(Log.INFO, TAG, "global SurfaceControl.Transaction.setSecure(true) -> false", null);
                return chain.proceed(args);
            });
            installed++;
        } catch (Throwable t) { logError("global SurfaceControl.Transaction.setSecure failed", t); }

        // SurfaceView.setSecure: force false (framework class, affects all SurfaceViews).
        try {
            Method svSetSecure = SurfaceView.class.getDeclaredMethod("setSecure", boolean.class);
            hook(svSetSecure, chain -> {
                if (!Boolean.TRUE.equals(chain.getArg(0))) return chain.proceed();
                Object[] args = chain.getArgs().toArray(); args[0] = false;
                module.log(Log.INFO, TAG, "global SurfaceView.setSecure(true) -> false", null);
                return chain.proceed(args);
            });
            installed++;
        } catch (Throwable t) { logError("global SurfaceView.setSecure failed", t); }

        // Activity.setRecentsScreenshotEnabled: force true for all activities.
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                Method setRecents = Activity.class.getDeclaredMethod("setRecentsScreenshotEnabled", boolean.class);
                hook(setRecents, chain -> {
                    if (!Boolean.FALSE.equals(chain.getArg(0))) return chain.proceed();
                    Object[] args = chain.getArgs().toArray(); args[0] = true;
                    module.log(Log.INFO, TAG, "global Activity.setRecentsScreenshotEnabled -> true", null);
                    return chain.proceed(args);
                });
                installed++;
            } catch (Throwable t) { logError("global Activity.setRecentsScreenshotEnabled failed", t); }
        }

        module.log(Log.INFO, TAG, "global secure-flag hooks installed: " + installed, null);
    }

    void hookPackage(String packageName, ClassLoader cl) {
        boolean screenshotProcess = SYSTEMUI.equals(packageName) || OPLUS_SCREENSHOT.equals(packageName)
                || OPLUS_APPPLATFORM.equals(packageName) || FLYME_SYSTEMUIEX.equals(packageName)
                || MIUI_SCREENSHOT.equals(packageName);
        if (!screenshotProcess) return;
        module.log(Log.INFO, TAG, "capture-component scope: " + packageName, null);
        if (OPLUS_SCREENSHOT.equals(packageName) && Build.VERSION.SDK_INT >= 35) {
            try { hookOplusScreenCapture(cl); }
            catch (ClassNotFoundException ignored) { }
            catch (Throwable t) { logError("hook OplusScreenCapture failed", t); }
        }
        try { hookScreenshotHardwareBuffer(cl); }
        catch (ClassNotFoundException ignored) { }
        catch (Throwable t) { logError("hook ScreenshotHardwareBuffer failed", t); }
        // Capture methods run in the caller process; on Android 14+ SystemUI can call
        // ScreenCapture directly. system_server hooks alone do not instrument this process.
        try { hookScreenCapture(cl); }
        catch (Throwable t) { logError("hook ScreenCapture in " + packageName + " failed", t); }
    }

    private void hookWindowState(ClassLoader cl) throws ClassNotFoundException, NoSuchMethodException {
        Class<?> windowStateClazz = cl.loadClass("com.android.server.wm.WindowState");
        ClassLoader systemServerCl = windowStateClazz.getClassLoader();
        Method isSecureLocked = windowStateClazz.getDeclaredMethod("isSecureLocked");
        final java.util.concurrent.atomic.AtomicBoolean seen = new java.util.concurrent.atomic.AtomicBoolean();
        hook(isSecureLocked, chain -> {
            if (seen.compareAndSet(false, true)) module.log(Log.INFO, TAG, "first WindowState.isSecureLocked hit");
            if (Build.VERSION.SDK_INT >= 34) {
                java.lang.StackWalker walker = WalkerHolder.WALKER;
                boolean match = walker.walk(frames -> frames.anyMatch(frame ->
                        frame.getDeclaringClass() != null
                                && frame.getDeclaringClass().getClassLoader() == systemServerCl
                                && ("setInitialSurfaceControlProperties".equals(frame.getMethodName())
                                || "createSurfaceLocked".equals(frame.getMethodName()))));
                if (match) return chain.proceed();
            } else {
                for (StackTraceElement frame : new Throwable().getStackTrace()) {
                    String name = frame.getMethodName();
                    try {
                        if (("setInitialSurfaceControlProperties".equals(name) || "createSurfaceLocked".equals(name))
                                && cl.loadClass(frame.getClassName()).getClassLoader() == systemServerCl) {
                            return chain.proceed();
                        }
                    } catch (ClassNotFoundException ignored) {
                    }
                }
            }
            return false;
        });
    }

    private void hookScreenCapture(ClassLoader cl) throws ClassNotFoundException {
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
                    hook(method, chain -> {
                        Object arg = chain.getArg(0);
                        try {
                            if (arg != null && argsClass.isInstance(arg)) {
                                String previous = CaptureTrace.policy(arg);
                                if (asInt) secureField.setInt(arg, 1);
                                else secureField.setBoolean(arg, true);
                                CaptureTrace.sampled("args:" + variant[0], "CAPTURE_ARGS before={" + previous + "} after={" + CaptureTrace.policy(arg) + "}");
                                if (logged.compareAndSet(false, true))
                                    module.log(Log.INFO, TAG, "capture args updated in " + variant[0], null);
                            }
                        } catch (Throwable t) { logError("capture args update failed", t); }
                        return chain.proceed();
                    });
                    installed++;
                }
            } catch (ClassNotFoundException | NoSuchFieldException ignored) {
                // This ROM does not provide this candidate layout.
            } catch (Throwable t) {
                logError("capture variant failed: " + variant[0], t);
            }
        }
        module.log(Log.INFO, TAG, "ScreenCapture methods hooked: " + installed, null);
        if (installed == 0) throw new ClassNotFoundException("no compatible ScreenCapture method");
    }

    private void hookDisplayControl(ClassLoader cl) throws ClassNotFoundException, NoSuchMethodException {
        Class<?> displayControlClazz;
        if (Build.VERSION.SDK_INT >= 34) {
            displayControlClazz = cl.loadClass("com.android.server.display.DisplayControl");
        } else {
            displayControlClazz = SurfaceControl.class;
        }
        ClassLoader systemServerCl = displayControlClazz.getClassLoader();
        String methodName = Build.VERSION.SDK_INT >= 35 ? "createVirtualDisplay" : "createDisplay";
        Method method = displayControlClazz.getDeclaredMethod(methodName, String.class, boolean.class);
        hook(method, chain -> {
            if (Build.VERSION.SDK_INT < 34) {
                boolean target = false;
                for (StackTraceElement frame : new Throwable().getStackTrace()) {
                    try {
                        if ("createVirtualDisplayLocked".equals(frame.getMethodName())
                                && cl.loadClass(frame.getClassName()).getClassLoader() == systemServerCl) {
                            target = true;
                            break;
                        }
                    } catch (ClassNotFoundException ignored) {
                    }
                }
                if (!target) return chain.proceed();
            }
            Object[] args = chain.getArgs().toArray();
            args[1] = Boolean.TRUE;
            return chain.proceed(args);
        });
    }

    private void hookVirtualDisplayAdapter(ClassLoader cl) throws ClassNotFoundException {
        Class<?> adapter = cl.loadClass("com.android.server.display.VirtualDisplayAdapter");
        int installed = 0;
        for (Method method : adapter.getDeclaredMethods()) {
            Class<?>[] types = method.getParameterTypes();
            if (!method.getName().equals("createVirtualDisplayLocked")) continue;
            // Known AOSP 14/15 shape ends (..., Surface, int flags, VirtualDisplayConfig).
            // Skip unknown OEM signatures rather than changing an unrelated integer.
            int n = types.length;
            if (n < 7 || types[2] != int.class || types[n - 2] != int.class
                    || !"android.view.Surface".equals(types[n - 3].getName())
                    || !"android.hardware.display.VirtualDisplayConfig".equals(types[n - 1].getName())) {
                module.log(Log.WARN, TAG, "skipped unknown virtual display signature: " + method, null);
                continue;
            }
            final int flagIndex = n - 2;
            hook(method, chain -> {
                Object owner = chain.getArg(2);
                if (!(owner instanceof Integer) || (Integer) owner >= 10000 && chain.getArg(1) == null)
                    return chain.proceed();
                Object[] args = chain.getArgs().toArray();
                if (!(args[flagIndex] instanceof Integer)) return chain.proceed();
                args[flagIndex] = (Integer) args[flagIndex] | DisplayManager.VIRTUAL_DISPLAY_FLAG_SECURE;
                return chain.proceed(args);
            });
            installed++;
        }
        module.log(Log.INFO, TAG, "VirtualDisplayAdapter methods hooked: " + installed, null);
    }

    private void hookActivityTaskManagerService(ClassLoader cl) throws ClassNotFoundException, NoSuchMethodException {
        Class<?> atmsClazz = cl.loadClass("com.android.server.wm.ActivityTaskManagerService");
        Class<?> iBinderClazz = cl.loadClass("android.os.IBinder");
        Class<?> iScreenCaptureObserverClazz = cl.loadClass("android.app.IScreenCaptureObserver");
        Method method = atmsClazz.getDeclaredMethod("registerScreenCaptureObserver", iBinderClazz, iScreenCaptureObserverClazz);
        hook(method, chain -> null);
    }

    private void hookWindowManagerService(ClassLoader cl) throws ClassNotFoundException, NoSuchMethodException {
        Class<?> wmsClazz = cl.loadClass("com.android.server.wm.WindowManagerService");
        Class<?> iScreenRecordingCallbackClazz = cl.loadClass("android.window.IScreenRecordingCallback");
        Method method = wmsClazz.getDeclaredMethod("registerScreenRecordingCallback", iScreenRecordingCallbackClazz);
        hook(method, chain -> false);
    }

    private void hookActivityManagerService(ClassLoader cl) throws ClassNotFoundException, NoSuchMethodException {
        Class<?> amsClazz = cl.loadClass("com.android.server.am.ActivityManagerService");
        Method method = amsClazz.getDeclaredMethod("checkPermission", String.class, int.class, int.class);
        hook(method, chain -> {
            String permission = (String) chain.getArg(0);
            if ("android.permission.CAPTURE_BLACKOUT_CONTENT".equals(permission)) {
                Object[] args = chain.getArgs().toArray();
                args[0] = "android.permission.READ_FRAME_BUFFER";
                return chain.proceed(args);
            }
            return chain.proceed();
        });
    }

    private void hookHyperOS(ClassLoader cl) throws ClassNotFoundException {
        Class<?> wmsImplClazz = cl.loadClass("com.android.server.wm.WindowManagerServiceImpl");
        hookMethods(wmsImplClazz, chain -> false, "notAllowCaptureDisplay");
    }

    private void hookScreenshotHardwareBuffer(ClassLoader cl) throws ClassNotFoundException, NoSuchMethodException {
        String className;
        if (Build.VERSION.SDK_INT >= 34) {
            className = "android.window.ScreenCapture$ScreenshotHardwareBuffer";
        } else {
            className = "android.view.SurfaceControl$ScreenshotHardwareBuffer";
        }
        Class<?> bufferClazz = cl.loadClass(className);
        Method method = bufferClazz.getDeclaredMethod("containsSecureLayers");
        hook(method, chain -> false);
    }

    private void hookOplusScreenCapture(ClassLoader cl) throws ClassNotFoundException, NoSuchMethodException {
        Class<?> builderClazz = cl.loadClass("com.oplus.screenshot.OplusScreenCapture$CaptureArgs$Builder");
        Method method = builderClazz.getDeclaredMethod("setUid", long.class);
        hook(method, chain -> {
            Object[] args = chain.getArgs().toArray();
            args[0] = -1L;
            return chain.proceed(args);
        });
    }

    private void hookOplusLongshot(ClassLoader cl) throws ClassNotFoundException {
        Class<?> longshotClazz = cl.loadClass("com.android.server.wm.OplusLongshotMainWindow");
        hookMethods(longshotClazz, chain -> false, "hasSecure");
    }

    private void hookOneUI(ClassLoader cl) throws ClassNotFoundException {
        Class<?> controllerClazz = cl.loadClass("com.android.server.wm.WmScreenshotController");
        hookMethods(controllerClazz, chain -> true, "canBeScreenshotTarget");
    }

    private void deoptimizeMethods(Class<?> clazz, String... names) {
        List<String> list = Arrays.asList(names);
        for (Method method : clazz.getDeclaredMethods()) {
            if (list.contains(method.getName())) {
                module.deoptimize(method);
            }
        }
    }

    private void hookMethods(Class<?> clazz, XposedInterface.Hooker hooker, String... names) {
        List<String> list = Arrays.asList(names);
        for (Method method : clazz.getDeclaredMethods()) {
            if (list.contains(method.getName())) {
                hook(method, hooker);
            }
        }
    }
}
