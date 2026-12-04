package com.xiaokan.qzgflp;

import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Executable;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** API102 stable IDs replace same-executable hooks atomically; record only successful installs. */
final class HookSession {
    private final XposedInterface module;
    private final Set<String> attempted = new LinkedHashSet<>();
    private final Set<String> installed = new LinkedHashSet<>();

    HookSession(XposedInterface module) { this.module = module; }

    void install(Executable method, XposedInterface.Hooker callback) {
        String id = "Forinxy.capture:" + method.toGenericString();
        attempted.add(id);
        module.hook(method).setId(id)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    CaptureTrace.sampled(id, "HIT " + method.getDeclaringClass().getName() + "." + method.getName());
                    return callback.intercept(chain);
                });
        installed.add(id);
        CaptureTrace.event("INSTALLED " + method.toGenericString());
    }

    int size() { return installed.size(); }

    /** Keep old hooks where replacement failed; retire only hooks removed from the new build. */
    int retireRemoved(List<XposedInterface.HookHandle> old) {
        int removed = 0;
        for (XposedInterface.HookHandle handle : old) {
            String id = handle.getId();
            // Matching successful IDs have been atomically replaced and old handles are invalid.
            // Attempted-but-failed IDs remain active to avoid dropping working old protection logic.
            if (id != null && (installed.contains(id) || attempted.contains(id))) continue;
            handle.unhook();
            removed++;
        }
        return removed;
    }
}
