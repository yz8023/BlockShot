package com.xiaokan.qzgflp;
import java.util.*;
public class CollectorPathsTest {
  static int n=0;
  static void check(boolean value,String label) { if(!value)throw new AssertionError(label);n++;System.out.println("PASS " + label); }
  public static void main(String[] a) {
    check(CollectorPaths.relevantMappedLibrary("/system/lib64/libsurfaceflinger.so"),"system SF library");
    check(CollectorPaths.relevantMappedLibrary("/apex/com.android.graphics/lib64/libcompositionengine.so"),"APEX graphics library");
    check(!CollectorPaths.relevantMappedLibrary("/data/user/0/libsurfaceflinger.so"),"reject app-private path");
    check(!CollectorPaths.relevantMappedLibrary("/system/lib64/libssl.so"),"reject unrelated system library");
    check(!CollectorPaths.safe("/system/lib64/x.so';reboot;'") && !CollectorPaths.safe("/system/../data/x.so"),"reject shell metacharacters and traversal");
    String maps="123-456 r-xp 0 00 0 /system/lib64/libsurfaceflinger.so\n123-456 rw-p 0 00 0 /system/lib64/libsurfaceflinger.so\n123-456 rw-p 0 00 0 /data/user/0/private/libgui.so\n";
    check(CollectorPaths.mapped(maps).equals(Arrays.asList("/system/lib64/libsurfaceflinger.so")),"maps deduplicated and private paths excluded");
    String packages="package:/data/app/~~encoded/com.oplus.screenshot-abc/base.apk\npackage:/data/app/~~encoded/com.oplus.screenshot-abc/split_config.apk\npackage:/data/user/0/private/evil.apk\n";
    check(CollectorPaths.apkPaths(packages).size()==2,"only package manager APK paths within allowed roots");
    check(CollectorPaths.apkPaths("package:/system/a.apk;id\n").isEmpty(),"package path injection rejected");
    System.out.println(n+" collector path tests passed");
  }
}
