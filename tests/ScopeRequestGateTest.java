package com.xiaokan.qzgflp;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

public final class ScopeRequestGateTest {
    static int checked;
    static void check(boolean good, String message) {
        if (!good) throw new AssertionError(message);
        checked++; System.out.println("PASS " + message);
    }
    public static void main(String[] args) throws Exception {
        ScopeRequestGate g = new ScopeRequestGate();
        check(!g.claim(false, true, true, false), "no request in background");
        check(!g.claim(true, false, true, false), "no request without service");
        check(!g.claim(true, true, false, false), "no request if scopes already granted");
        check(!g.claim(true, true, true, true), "no duplicate while pending");
        check(g.claim(true, true, true, false), "request once when resumed, connected and missing scopes");
        check(!g.claim(true, true, true, false), "no automatic reprompt after rejection, return, or rotation in same process");
        ScopeRequestGate manual = new ScopeRequestGate(); manual.markManualAttempt();
        check(!manual.claim(true, true, true, false), "manual retry also consumes automatic opportunity");
        check(new ScopeRequestGate().claim(true, true, true, false), "fresh process has a fresh opportunity");
        ScopeRequestGate shared = new ScopeRequestGate();
        CountDownLatch ready = new CountDownLatch(20), start = new CountDownLatch(1), done = new CountDownLatch(20);
        AtomicInteger count = new AtomicInteger();
        for (int i=0;i<20;i++) new Thread(() -> {
            ready.countDown();
            try { start.await(); if(shared.claim(true,true,true,false)) count.incrementAndGet(); }
            catch(InterruptedException e) { throw new RuntimeException(e); }
            finally { done.countDown(); }
        }).start();
        ready.await(); start.countDown(); done.await();
        check(count.get()==1, "parallel callbacks can only claim once");
        System.out.println(checked + " pure-Java checks passed. Does not test Android lifecycle or framework dialogs.");
    }
}
