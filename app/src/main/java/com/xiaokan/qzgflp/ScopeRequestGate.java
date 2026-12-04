package com.xiaokan.qzgflp;

/** Process-session gate: do not reprompt on resume, rotation, denial or timeout. */
final class ScopeRequestGate {
    private boolean attempted;

    synchronized boolean claim(boolean resumed, boolean serviceReady, boolean hasMissing,
                               boolean pending) {
        if (attempted || !resumed || !serviceReady || !hasMissing || pending) return false;
        attempted = true;
        return true;
    }

    synchronized void markManualAttempt() { attempted = true; }
}
