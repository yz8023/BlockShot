package com.xiaokan.qzgflp;
import io.github.libxposed.api.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import android.util.Pair;

/** Fake framework exercises real module code; it does not emulate ART hook execution. */
public final class HookLifecycleTest {
 static int count;
 static void check(boolean ok,String m){if(!ok)throw new AssertionError(m);count++;System.out.println("PASS "+m);}
 public static class Args { public boolean mCaptureSecureLayers; }
 public static class Capture { public static void nativeCaptureDisplay(Args a){} public static void nativeCaptureLayers(Args a){} }
 public static class Buffer { public boolean containsSecureLayers(){return true;} }
 static class Handle implements XposedInterface.HookHandle {
  Executable method; String id; boolean removed; XposedInterface.Hooker callback;
  Handle(Executable m,String i,XposedInterface.Hooker cb){method=m;id=i;callback=cb;}
  public Executable getExecutable(){return method;}public String getId(){return id;}
  public void unhook(){removed=true;}
  public XposedInterface.HookHandle replaceHook(XposedInterface.Hooker c){callback=c;return this;}
 }
 static class Fake {
  Map<String,Handle> active=new LinkedHashMap<>();String fail;
  XposedInterface api=(XposedInterface)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{XposedInterface.class},(p,m,a)->{
   if(m.getName().equals("hook")) {
    Executable method=(Executable)a[0];String[] id={null};
    return Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{XposedInterface.HookBuilder.class},(b,bm,ba)->{
     if(bm.getName().equals("setId")){id[0]=(String)ba[0];return b;}
     if(bm.getName().equals("intercept")) {
      if(id[0].equals(fail))throw new IllegalArgumentException("simulated install failure");
      Handle h=new Handle(method,id[0],(XposedInterface.Hooker)ba[0]);active.put(id[0],h);return h;
     }
     return b;
    });
   }
   if(m.getReturnType()==boolean.class)return true;
   if(m.getReturnType()==int.class)return 102;
   if(m.getReturnType()==long.class)return 0L;
   return null;
  });
 }
 static ClassLoader loader=new ClassLoader(HookLifecycleTest.class.getClassLoader()) {
  @Override public Class<?> loadClass(String n)throws ClassNotFoundException {
   if(n.equals("android.window.ScreenCapture"))return Capture.class;
   if(n.equals("android.window.ScreenCapture$CaptureArgs"))return Args.class;
   if(n.equals("android.window.ScreenCapture$ScreenshotHardwareBuffer"))return Buffer.class;
   if(n.startsWith("android.window.ScreenCaptureInternal")||n.startsWith("android.view.SurfaceControl$CaptureArgs"))throw new ClassNotFoundException(n);
   return super.loadClass(n);
  }
 };
 static HookEntry entry(Fake f){HookEntry e=new HookEntry();e.attachFramework(f.api,()->{});return e;}
 static void set(Object o,String name,Object value)throws Exception {Field f=HookEntry.class.getDeclaredField(name);f.setAccessible(true);f.set(o,value);}
 public static void main(String[] argv)throws Throwable {
  Fake f=new Fake();HookEntry old=entry(f);
  old.onPackageReady(new XposedModuleInterface.PackageReadyParam(){
   public boolean isFirstPackage(){return true;} public String getPackageName(){return "com.android.systemui";}
   public ClassLoader getClassLoader(){return loader;} public ClassLoader getDefaultClassLoader(){return loader;}
   public android.content.pm.ApplicationInfo getApplicationInfo(){return null;}
   public android.app.AppComponentFactory getAppComponentFactory(){return null;}
  });
  check(f.active.size()==3,"initial fake SystemUI installs buffer and two capture hooks");
  Handle capture=f.active.values().stream().filter(h->h.method.getName().equals("nativeCaptureDisplay")).findFirst().get();
  Args a=new Args();AtomicInteger proceed=new AtomicInteger();
  XposedInterface.Chain chain=(XposedInterface.Chain)Proxy.newProxyInstance(HookLifecycleTest.class.getClassLoader(),new Class[]{XposedInterface.Chain.class},(p,m,x)->{
   if(m.getName().equals("getArg"))return a;
   if(m.getName().equals("proceed")){proceed.incrementAndGet();return null;}return null;
  });
  capture.callback.intercept(chain);
  check(a.mCaptureSecureLayers&&proceed.get()==1,"capture callback updates fake secure field and calls original once");
  Object[] state={null};
  XposedModuleInterface.HotReloadingParam preparing=new XposedModuleInterface.HotReloadingParam(){
   public android.os.Bundle getExtras(){return null;}public void setSavedInstanceState(Object s){state[0]=s;}
  };
  check(old.onHotReloading(preparing),"existing recommended capture scope accepts reload");
  check(state[0] instanceof Pair,"saved state uses framework Pair not old-generation module class");
  List<XposedInterface.HookHandle> oldHandles=new ArrayList<>(f.active.values());
  Handle obsolete=new Handle(Buffer.class.getMethod("containsSecureLayers"),"Forinxy.capture:removed-from-next-version",c->false);oldHandles.add(obsolete);
  Handle failed=(Handle)oldHandles.get(0);f.fail=failed.id;
  HookEntry next=entry(f);
  next.onHotReloaded(new XposedModuleInterface.HotReloadedParam(){
   public android.os.Bundle getExtras(){return null;}public Object getSavedInstanceState(){return state[0];}
   public List<XposedInterface.HookHandle> getOldHookHandles(){return oldHandles;}
   public boolean isSystemServer(){return false;}public String getProcessName(){return "com.android.systemui";}
  });
  check(f.active.size()==3,"stable IDs prevent duplicate active hooks in fake framework");
  check(f.active.get(failed.id)==failed&&!failed.removed,"failed replacement retains old hook");
  check(obsolete.removed,"obsolete ID retired after new install");
  for(XposedInterface.HookHandle h:oldHandles)if(h!=failed&&h!=obsolete)check(!((Handle)h).removed&&f.active.get(h.getId())!=h,"atomic replacement does not unhook invalid matching old handle");
  set(next,"scope","com.ss.android.ugc.aweme.yyds");
  check(!next.onHotReloading(preparing),"target constructor/native fallback explicitly declines hot reload");
  set(next,"scope","unknown.app");check(!next.onHotReloading(preparing),"unknown scope declines reload");
  check(!entry(f).onHotReloading(preparing),"uninitialized entry declines reload");
  int before=f.active.size();entry(f).onHotReloaded(new XposedModuleInterface.HotReloadedParam(){
   public android.os.Bundle getExtras(){return null;}public Object getSavedInstanceState(){return "invalid";}
   public List<XposedInterface.HookHandle> getOldHookHandles(){throw new AssertionError("must not touch old hooks");}
   public boolean isSystemServer(){return true;}public String getProcessName(){return "system_server";}
  });check(before==f.active.size(),"invalid saved state retains old hooks");
  entry(f).onHotReloaded(new XposedModuleInterface.HotReloadedParam(){
   public android.os.Bundle getExtras(){return null;}public Object getSavedInstanceState(){return state[0];}
   public List<XposedInterface.HookHandle> getOldHookHandles(){throw new AssertionError("must not touch mismatched scope hooks");}
   public boolean isSystemServer(){return true;}public String getProcessName(){return "system_server";}
  });check(before==f.active.size(),"system-server/process mismatch retains old hooks");
  System.out.println(count+" fake-framework checks passed. NOT an Android/framework hot-reload validation.");
 }
}
