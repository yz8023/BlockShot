package com.xiaokan.qzgflp;

import java.io.*;
import java.security.MessageDigest;
import java.util.Arrays;

/**
 * Host-side verification of SfPatcher patch byte logic against the real
 * OPPO PLG110 SurfaceFlinger binary. Does NOT touch the device.
 * Requires the original binary at the path given as arg[0].
 */
public class SfPatcherTest {
    static int n = 0;
    static void check(boolean v, String label) {
        if (!v) throw new AssertionError(label);
        n++;
        System.out.println("PASS " + label);
    }

    // Same patch ops as SfPatcher (must stay in sync).
    static final long[] OFF = { 0x2cec58L, 0x9df560L, 0x108L, 0x110L };
    static final byte[][] DATA = {
        hex("42421c14"),
        hex("f047bfa9611240b970a2413950000035210060b2f047c1a8b9bde317"),
        hex("7c35750000000000"),
        hex("7c35750000000000")
    };
    static final String EXPECT_ORIG =
        "9db4f7a48c6248b22896b057339a12e883141f558224add3c0d4a56c5f6e87bb";
    static final String EXPECT_PATCHED =
        "0734b75c02847a3750eb84704ddbaf05e45413294916f9eeb64b6a548b56f27f";

    public static void main(String[] args) throws Exception {
        String path = args.length > 0 ? args[0]
                : "/home/user/forinxy_device_collect/received/binary-01-surfaceflinger";
        byte[] orig = readAll(new File(path));
        check(sha256(orig).equals(EXPECT_ORIG), "original SF sha256 matches expected");
        check(orig.length > 0x9df57c, "binary large enough for cave region");

        byte[] patched = patch(orig);
        String patchedSha = sha256(patched);
        check(patchedSha.equals(EXPECT_PATCHED), "patched sha256 matches expected candidate");

        // Verify each op wrote the intended bytes.
        check(Arrays.equals(DATA[0], slice(patched, 0x2cec58, 4)),
              "OP1 branch bytes present at 0x2cec58");
        byte[] stub = slice(patched, 0x9df560, 28);
        check(Arrays.equals(stub, DATA[1]), "OP2 stub bytes present at 0x9df560");
        long pfsz = readLongLE(patched, 0x108);
        long pmemsz = readLongLE(patched, 0x110);
        check(pfsz == 0x75357c, "OP3 RX p_filesz = 0x75357c");
        check(pmemsz == 0x75357c, "OP4 RX p_memsz  = 0x75357c");

        // Idempotency: patching the already-patched binary should be detectable
        // (the original-hash gate prevents double-patch in SfPatcher).
        check(!sha256(patched).equals(EXPECT_ORIG), "patched binary differs from original");

        System.out.println(n + " SfPatcher host checks passed. Not a device test.");
    }

    static byte[] patch(byte[] data) {
        byte[] out = data.clone();
        for (int i = 0; i < OFF.length; i++) {
            int off = (int) OFF[i];
            System.arraycopy(DATA[i], 0, out, off, DATA[i].length);
        }
        return out;
    }

    static byte[] slice(byte[] d, int off, int len) {
        byte[] r = new byte[len];
        System.arraycopy(d, off, r, 0, len);
        return r;
    }

    static long readLongLE(byte[] d, int off) {
        long v = 0;
        for (int i = 0; i < 8; i++) v |= ((long) (d[off + i] & 0xff)) << (8 * i);
        return v;
    }

    static String sha256(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] h = md.digest(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : h) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    static byte[] readAll(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[65536];
            int n; while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++)
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return out;
    }
}
