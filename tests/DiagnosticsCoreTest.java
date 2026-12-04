package com.xiaokan.qzgflp;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

public final class DiagnosticsCoreTest {
    static int count;
    static void check(boolean ok,String m) { if(!ok)throw new AssertionError(m);count++;System.out.println("PASS "+m); }
    static CommandCapture.Result shell(String cmd,int max,int seconds) {
        return CommandCapture.run(Arrays.asList("/bin/sh","-c",cmd),max,seconds);
    }
    public static void main(String[] args)throws Exception {
        CommandCapture.Result good=shell("printf hello",64,3);
        check(good.exit==0&&!good.timeout&&new String(good.data,StandardCharsets.UTF_8).equals("hello"),"capture ordinary subprocess output");
        CommandCapture.Result capped=shell("head -c 100000 /dev/zero",1024,3);
        check(capped.data.length==1024&&capped.total==100000&&capped.exit==0,"bounded retained output drains remaining subprocess bytes");
        CommandCapture.Result bad=shell("printf denied >&2; exit 7",64,3);
        check(bad.exit==7&&new String(bad.data,StandardCharsets.UTF_8).contains("denied"),"permission-like failure preserved, not reported as success");
        CommandCapture.Result timeout=shell("exec sleep 10",64,1);
        check(timeout.timeout&&timeout.elapsedMs<5000,"timeout terminates bounded command without hanging caller");
        CommandCapture.Result missing=CommandCapture.run(Collections.singletonList("/nonexistent-forinxy-test"),64,2);
        check(!missing.error.isEmpty()&&missing.exit==-1,"launch failure captured explicitly");
        String tag="FXD_20261204123456789";
        String root=DiagnosticCommands.rootLogger(tag);
        check(root.contains("timeout 600")&&!root.contains("logcat -c"),"root logger has independent lifetime cap and does not clear device logs");
        check(DiagnosticCommands.stopLogger(12345,tag).contains("/proc/12345/comm")&&DiagnosticCommands.stopLogger(12345,tag).contains(tag),"stop verifies logcat name and unique session filter");
        boolean rejected=false;
        try { DiagnosticCommands.rootLogger("FXD_1;id"); } catch(IllegalArgumentException e) { rejected=true; }
        check(rejected,"reject shell metacharacters in session identifier");
        rejected=false;try { DiagnosticCommands.stopLogger(1,tag); } catch(IllegalArgumentException e) { rejected=true; }
        check(rejected,"never send stop command to init or invalid PID");
        // Syntax-check the exact root shell command without starting Android or su.
        check(CommandCapture.run(Arrays.asList("/bin/sh","-n","-c",root),4096,3).exit==0,"root command shell quoting parses");
        check(CommandCapture.run(Arrays.asList("/bin/sh","-n","-c",DiagnosticCommands.stopLogger(12345,tag)),4096,3).exit==0,"verified PID cleanup command parses");
        Path tmp=Files.createTempDirectory("forinxy-diag-test");
        try {
            Path session=Files.createDirectory(tmp.resolve("session"));
            Files.writeString(session.resolve("session.json"),"{\"complete\":true}");
            Files.writeString(session.resolve("log.txt"),"local evidence");
            Files.writeString(session.resolve(".pending-screenshot"),"partial image");
            ByteArrayOutputStream out=new ByteArrayOutputStream();DiagnosticStore.export(session.toFile(),out);
            Set<String> entries=new HashSet<>();
            try(ZipInputStream in=new ZipInputStream(new ByteArrayInputStream(out.toByteArray()))) { ZipEntry e;while((e=in.getNextEntry())!=null){entries.add(e.getName());in.readAllBytes();} }
            check(entries.equals(new HashSet<>(Arrays.asList("session.json","log.txt"))),"export contains evidence but excludes unfinished attachment");
            Files.writeString(tmp.resolve("outside.txt"),"not part of export");
            Files.createSymbolicLink(session.resolve("external-link"),tmp.resolve("outside.txt"));
            rejected=false;try {DiagnosticStore.export(session.toFile(),new ByteArrayOutputStream());}catch(IOException e){rejected=true;}
            check(rejected,"ZIP export refuses symlink outside diagnostic session");
        } finally { try(java.util.stream.Stream<Path> paths=Files.walk(tmp)){paths.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(IOException ignored){}});} }
        System.out.println(count+" host diagnostics checks passed; no Android service, su implementation or SAF UI was exercised.");
    }
}
