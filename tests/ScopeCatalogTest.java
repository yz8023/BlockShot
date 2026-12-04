package com.xiaokan.qzgflp;
import java.util.*;
public final class ScopeCatalogTest {
 static int count;
 static void check(boolean ok,String message) {
  if(!ok)throw new AssertionError(message);count++;System.out.println("PASS "+message);
 }
 public static void main(String[] args) {
  List<String> all=ScopeCatalog.recommended();
  check(all.size()==6,"read all six recommendations from modern metadata");
  check(!all.contains("com.ss.android.ugc.aweme.yyds"),"no automatic target scope");
  List<String> oplus=ScopeCatalog.applicable(all, x -> Arrays.asList("com.android.systemui","com.oplus.screenshot","com.oplus.appplatform").contains(x));
  check(oplus.size()==4,"Oplus: system plus three installed recommended components");
  check(ScopeCatalog.missing(oplus,Arrays.asList("system","com.android.systemui")).equals(Arrays.asList("com.oplus.screenshot","com.oplus.appplatform")),"already-granted base scopes do not suppress missing OEM requests");
  check(ScopeCatalog.missing(oplus,oplus).isEmpty(),"all granted: no request");
  check(ScopeCatalog.applicable(all,x->false).equals(Collections.singletonList("system")),"virtual system scope needs no PackageManager entry");
  check(ScopeCatalog.applicable(all,x->true).equals(all),"all recommended installed: all included");
  check(ScopeCatalog.label("com.miui.screenshot").equals("MIUI 截屏"),"OEM labels not mislabeled SystemUI");
  check(ScopeCatalog.label("new.component").equals("new.component"),"future component retains readable package ID");
  System.out.println(count+" catalog checks passed; PackageManager integration not tested.");
 }
}
