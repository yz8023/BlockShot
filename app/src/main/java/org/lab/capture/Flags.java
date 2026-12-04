package org.lab.capture;

/** Pure bit operation, kept separate for an ordinary JVM test. */
final class Flags {
    static final int SECURE = 0x00002000;
    private Flags() {}
    static int withoutSecure(int value) { return value & ~SECURE; }
}
