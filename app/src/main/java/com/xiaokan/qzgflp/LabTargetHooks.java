package com.xiaokan.qzgflp;

import android.app.Activity;
import android.os.Build;
import android.util.Log;
import android.view.SurfaceView;
import android.view.Window;
import android.view.WindowManager;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import io.github.libxposed.api.XposedInterface;

/**
 * Optional, version-sensitive port of the previously tested LabCapture-v2.
 * Only called in the course target process after the user scoped that package.
 * The no-scope global approach remains independent and not verified by this code.
 */
final class LabTargetHooks {
    private static final String TAG = "ForceCaptureLab";
    private static final int SECURE = 0x2000;
    private static final String SECURE_SURFACE = "yyds.ᲇᲇᛷ";
    private static final String MAIN_ACTIVITY = "com.ss.android.ugc.awemes.MainActivity";
    private final XposedInterface module;
    private interface Action { void run() throws Throwable; }

    LabTargetHooks(XposedInterface module) { this.module = module; }
    private void log(String text) { module.log(Log.INFO, TAG, text); }
    private void attempt(String name, Action action) {
        try { action.run(); log("installed " + name); }
        catch (Throwable e) {
            module.log(Log.ERROR, TAG, "FAILED " + name, e);
            ErrorLog.write("LAB_TARGET", "FAILED " + name, e);
        }
    }
    private void hook(Executable method, XposedInterface.Hooker cb) {
        method.setAccessible(true);
        module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(cb);
    }
    private void clear(WindowManager.LayoutParams lp, String where) {
        if ((lp.flags & SECURE) != 0) {
            lp.flags &= ~SECURE;
            log(where + " removed FLAG_SECURE");
        }
    }

    private void hookNative(ClassLoader loader) {
        attempt("target native SurfacePackage helper", () -> {
            Class<?> owner = loader.loadClass("yyds.ᲀᛲᛳᛷ");
            Class<?> pkg = Class.forName("android.view.SurfaceControlViewHost$SurfacePackage");
            Method nativeMethod = owner.getDeclaredMethod("ᲁᛴᛵ", pkg);
            hook(nativeMethod, chain -> {
                log("target SurfacePackage native helper intercepted; returning false");
                return false;
            });
        });
    }

    void install(ClassLoader loader) {
        attempt("Window.setFlags", () -> hook(Window.class.getDeclaredMethod("setFlags", int.class, int.class), chain -> {
            int flags = (Integer) chain.getArg(0);
            if ((flags & SECURE) == 0) return chain.proceed();
            Object[] args = chain.getArgs().toArray();
            args[0] = flags & ~SECURE;
            log("Window.setFlags removed FLAG_SECURE");
            return chain.proceed(args);
        }));
        attempt("Window.setAttributes", () -> hook(Window.class.getDeclaredMethod("setAttributes", WindowManager.LayoutParams.class), chain -> {
            Object a = chain.getArg(0);
            if (a instanceof WindowManager.LayoutParams) clear((WindowManager.LayoutParams) a, "Window.setAttributes");
            return chain.proceed();
        }));
        attempt("WindowManagerGlobal", () -> {
            Class<?> global = Class.forName("android.view.WindowManagerGlobal");
            int count = 0;
            for (Method method : global.getDeclaredMethods()) {
                if (!method.getName().equals("addView") && !method.getName().equals("updateViewLayout")) continue;
                hook(method, chain -> {
                    for (Object a : chain.getArgs())
                        if (a instanceof WindowManager.LayoutParams) clear((WindowManager.LayoutParams) a, "WindowManagerGlobal");
                    return chain.proceed();
                });
                count++;
            }
            if (count == 0) throw new NoSuchMethodException("WindowManagerGlobal methods not found");
        });
        attempt("SurfaceControl.Builder.setSecure", () -> {
            Class<?> builder = Class.forName("android.view.SurfaceControl$Builder");
            hook(builder.getDeclaredMethod("setSecure", boolean.class), chain -> {
                if (!Boolean.TRUE.equals(chain.getArg(0))) return chain.proceed();
                Object[] args = chain.getArgs().toArray(); args[0] = false;
                log("SurfaceControl.Builder.setSecure(true) -> false");
                return chain.proceed(args);
            });
        });
        attempt("SurfaceControl.Transaction.setSecure", () -> {
            Class<?> transaction = Class.forName("android.view.SurfaceControl$Transaction");
            Class<?> control = Class.forName("android.view.SurfaceControl");
            hook(transaction.getDeclaredMethod("setSecure", control, boolean.class), chain -> {
                if (!Boolean.TRUE.equals(chain.getArg(1))) return chain.proceed();
                Object[] args = chain.getArgs().toArray(); args[1] = false;
                log("SurfaceControl.Transaction.setSecure(true) -> false");
                return chain.proceed(args);
            });
        });
        attempt("MainApp constructor for native hook", () -> {
            Constructor<?> ctor = loader.loadClass("com.ss.android.ugc.awemes.MainApp").getDeclaredConstructor();
            hook(ctor, chain -> {
                Object result = chain.proceed();
                hookNative(loader);
                return result;
            });
        });
        attempt("target SurfaceView.setSecure", () -> hook(SurfaceView.class.getDeclaredMethod("setSecure", boolean.class), chain -> {
            Object self = chain.getThisObject();
            if (self == null || !SECURE_SURFACE.equals(self.getClass().getName()) || !Boolean.TRUE.equals(chain.getArg(0)))
                return chain.proceed();
            Object[] args = chain.getArgs().toArray(); args[0] = false;
            log("target SurfaceView.setSecure(true) -> false");
            return chain.proceed(args);
        }));
        if (Build.VERSION.SDK_INT >= 33) attempt("Activity.setRecentsScreenshotEnabled", () ->
            hook(Activity.class.getDeclaredMethod("setRecentsScreenshotEnabled", boolean.class), chain -> {
                Object self = chain.getThisObject();
                if (self == null || !MAIN_ACTIVITY.equals(self.getClass().getName()) || !Boolean.FALSE.equals(chain.getArg(0)))
                    return chain.proceed();
                Object[] args = chain.getArgs().toArray(); args[0] = true;
                log("MainActivity recents screenshot enabled");
                return chain.proceed(args);
            }));
    }
}
