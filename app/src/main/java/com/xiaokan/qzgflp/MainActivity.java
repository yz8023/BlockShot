package com.xiaokan.qzgflp;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Button;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import io.github.libxposed.service.XposedService;

public final class MainActivity extends Activity {

    private final ExecutorService scopeWorker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private DiagnosticPanel diagnostics;
    private String lastActualScope = "not queried";
    private TextView scopeStatus;
    private Button scopeButton;
    private int queryGeneration;
    private boolean visible;
    private boolean resumed;
    private XposedService requestService;
    private boolean requestPending;
    private int requestGeneration;
    private final List<String> missing = new ArrayList<>();

    private static final int PINK = 0xFFFF8FB1;
    private static final int PINK_DEEP = 0xFFD65582;
    private static final int LILAC = 0xFF7B61FF;
    private static final int TEXT_MAIN = 0xFF5D4157;
    private static final int TEXT_SOFT = 0xFF9E8090;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundResource(R.drawable.bg_main);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        page.setPadding(pad, dp(28), pad, pad);
        scroll.addView(page);
        setContentView(scroll);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        int inner = dp(20);
        card.setPadding(inner, dp(26), inner, inner);
        page.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.launcher_art);
        icon.setContentDescription(getString(R.string.app_name));
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(88), dp(88));
        iconLp.gravity = Gravity.CENTER_HORIZONTAL;
        card.addView(icon, iconLp);

        TextView title = new TextView(this);
        title.setText(getString(R.string.app_name));
        title.setTextSize(22);
        title.setTextColor(PINK_DEEP);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(16), 0, 0);
        card.addView(title, matchWrap());

        TextView subtitle = new TextView(this);
        subtitle.setText("1.9.5 · 纯 LSPosed 通配（内置 SF 补丁）");
        subtitle.setTextSize(12);
        subtitle.setTextColor(TEXT_SOFT);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, dp(6), 0, 0);
        card.addView(subtitle, matchWrap());

        card.addView(divider(), matchWrap());
        diagnostics = new DiagnosticPanel(this, card, () -> scopeStatus == null ? "scope UI not ready" : scopeStatus.getText().toString() + "\nall_authorized_scopes=" + lastActualScope);

        addSection(card, "作用域状态");
        scopeStatus = new TextView(this);
        scopeStatus.setTextSize(14);
        scopeStatus.setTextColor(TEXT_MAIN);
        scopeStatus.setLineSpacing(dp(3), 1.1f);
        scopeStatus.setText("正在连接框架服务…");
        card.addView(scopeStatus, matchWrap());
        scopeButton = new Button(this);
        scopeButton.setText("申请全部缺失的推荐作用域");
        scopeButton.setVisibility(View.GONE);
        scopeButton.setOnClickListener(v -> requestMissing());
        card.addView(scopeButton, matchWrap());
        addText(card, "连接框架后，一次申请本机已安装的全部推荐作用域中尚未授权的项；每次进程启动最多自动申请一次，仍须你确认。模块通过通配作用域（*）覆盖全部应用进程，无需针对任何具体应用单独勾选。", 13, TEXT_SOFT);

        addSection(card, "使用说明");
        addText(card, "① 本版为纯 LSPosed 单模块，不依赖 Magisk。模块在 system_server 启动时自动校验设备指纹，并对 SurfaceFlinger 原生层打补丁（放开截图图层过滤），配合系统层 Hook 实现通配。", 15, TEXT_MAIN);
        addText(card, "② 在 LSPosed 中启用本模块，作用域勾选「系统框架（system）」与「全部应用(通配)」，可再加「系统界面」「Oplus 截屏」「Oplus 应用平台」等截图组件，然后重启手机。", 15, TEXT_MAIN);
        addText(card, "③ 模块通过通配作用域（*）注入全部应用进程，对所有应用统一生效，无需针对任何具体应用单独勾选。通配效果以「勾选系统框架 + 通配、重启后能截到任意应用内容」为准；若仍白屏，用下方诊断导出日志反馈。", 15, TEXT_MAIN);

        addSection(card, "适配范围");
        addText(card, "Android 9（API 28）起 · 以系统层为主，不保证覆盖应用自定义机制", 15, LILAC);
        addText(card, "包含 HyperOS / One UI / ColorOS 的候选兼容路径，未逐机验证", 15, LILAC);

        addSection(card, "更新与重启");
        addText(card, "从 1.5.x 升级本版，仍需重启一次：旧版没有热重载交接。之后仅当现代 API102 框架支持并执行热重载、进程已注入且日志确认交接成功时，系统组件代码更新才可能免重启。新增作用域、旧框架及课程目标回退不支持免重启生效。", 14, TEXT_MAIN);

        addSection(card, "小提示");
        addText(card, "请在授权设备使用。系统框架 Hook 有稳定性和隐私风险；停用模块并重启可回退，建议先准备框架安全模式。", 15, TEXT_SOFT);

        TextView footer = new TextView(this);
        footer.setText("ForceCapture · 让每一帧画面都愿意被记住");
        footer.setTextSize(12);
        footer.setTextColor(PINK);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(22), 0, 0);
        card.addView(footer, matchWrap());
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        if (diagnostics != null) diagnostics.onStart();
        ((ScopeApp) getApplication()).attach(this);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        refreshScope();
    }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override protected void onStop() {
        visible = false;
        if (diagnostics != null) diagnostics.onStop();
        queryGeneration++;
        ((ScopeApp) getApplication()).detach(this);
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (diagnostics != null) diagnostics.onDestroy();
        scopeWorker.shutdownNow();
        super.onDestroy();
    }

    @Override protected void onActivityResult(int request, int result, android.content.Intent data) {
        super.onActivityResult(request, result, data);
        if (diagnostics != null) diagnostics.onResult(request, result, data);
    }

    void onScopeServiceChanged() {
        if (requestPending && requestService != ((ScopeApp) getApplication()).service()) {
            requestGeneration++;
            requestPending = false;
            requestService = null;
        }
        if (visible) refreshScope();
    }

    private void refreshScope() {
        if (!visible) return;
        final ScopeApp app = (ScopeApp) getApplication();
        final XposedService service = app.service();
        final int generation = ++queryGeneration;
        missing.clear();
        scopeButton.setVisibility(View.GONE);
        if (service == null) {
            scopeStatus.setText("尚未连接现代框架服务，无法提交作用域申请。请先在 LSPosed 启用本模块并重新打开页面。旧版框架或不提供此服务的实现需手动勾选；模块不能自行授予权限。");
            scopeButton.setText("重新检测框架服务");
            scopeButton.setVisibility(View.VISIBLE);
            scopeButton.setEnabled(true);
            return;
        }
        scopeStatus.setText("正在读取框架的实际作用域…");
        scopeWorker.execute(() -> {
            try {
                List<String> actual = service.getScope();
                final String framework = describeFramework(service);
                if (actual == null) throw new IllegalStateException("框架返回空的作用域结果");
                List<String> recommended = ScopeCatalog.recommended();
                List<String> applicable = ScopeCatalog.applicable(recommended, target -> {
                    try {
                        getPackageManager().getApplicationInfo(target, 0);
                        return true;
                    } catch (android.content.pm.PackageManager.NameNotFoundException e) { return false; }
                });
                List<String> skipped = new ArrayList<>(recommended);
                skipped.removeAll(applicable);
                List<String> absent = ScopeCatalog.missing(applicable, actual);
                final String coverage = "\n本机适用：" + pretty(applicable)
                        + (skipped.isEmpty() ? "" : "\n本机未安装：" + pretty(skipped));
                main.post(() -> {
                    if (!visible || generation != queryGeneration || app.service() != service) return;
                    lastActualScope = actual.toString();
                    missing.clear(); missing.addAll(absent);
                    if (absent.isEmpty()) {
                        scopeStatus.setText(framework + coverage + "\n本机全部推荐项已授权，无需重复申请。授权不代表通配生效；新增系统作用域仍需重启。");
                        scopeButton.setVisibility(View.GONE);
                    } else {
                        scopeStatus.setText(framework + coverage + "\n缺少：" + pretty(absent)
                                + "。将尝试主动申请；已申请或被拒绝后，可用下方按钮重试。");
                        scopeButton.setText("申请全部缺失的推荐作用域");
                        scopeButton.setVisibility(View.VISIBLE);
                        scopeButton.setEnabled(!requestPending);
                        if (app.autoScopeGate.claim(resumed, app.service() == service,
                                !missing.isEmpty(), requestPending)) requestMissing();
                    }
                });
            } catch (Throwable e) {
                main.post(() -> {
                    if (!visible || generation != queryGeneration || app.service() != service) return;
                    scopeStatus.setText("读取作用域失败：" + e.getClass().getSimpleName() + "。请在 LSPosed 中手动核对，返回页面可重新检测。");
                    scopeButton.setText("重新检测作用域");
                    scopeButton.setVisibility(View.VISIBLE);
                    scopeButton.setEnabled(true);
                });
            }
        });
    }

    private String describeFramework(XposedService service) {
        try {
            return service.getFrameworkName() + " " + service.getFrameworkVersion()
                    + " · 服务 API " + service.getApiVersion();
        } catch (Throwable ignored) {
            return "现代框架服务已连接（版本信息不可用）";
        }
    }

    private String pretty(List<String> targets) {
        List<String> names = new ArrayList<>();
        for (String target : targets) names.add(ScopeCatalog.label(target));
        return android.text.TextUtils.join("、", names);
    }

    private void requestMissing() {
        ScopeApp app = (ScopeApp) getApplication();
        XposedService service = app.service();
        if (!resumed || isFinishing() || isDestroyed()) return;
        if (requestPending) return;
        if (service == null || missing.isEmpty()) { refreshScope(); return; }
        app.autoScopeGate.markManualAttempt();
        requestService = service;
        List<String> targets = new ArrayList<>(missing);
        requestPending = true;
        final int requestId = ++requestGeneration;
        scopeButton.setEnabled(false);
        scopeStatus.setText("已提交申请，请在框架弹窗中确认；如没有弹窗，请到管理器手动勾选。");
        scopeWorker.execute(() -> {
            try {
                service.requestScope(targets, new XposedService.OnScopeEventListener() {
                    @Override public void onScopeRequestApproved(List<String> approved) {
                        main.post(() -> {
                            if (requestId != requestGeneration || app.service() != service) return;
                            requestPending = false;
                            requestService = null;
                            refreshScope();
                        });
                    }
                    @Override public void onScopeRequestFailed(String message) {
                        main.post(() -> {
                            if (requestId != requestGeneration || app.service() != service) return;
                            requestPending = false;
                            requestService = null;
                            if (visible) {
                                scopeStatus.setText("申请未完成：" + message + "。可在管理器手动勾选后返回检测。");
                                scopeButton.setVisibility(View.VISIBLE);
                                scopeButton.setEnabled(true);
                            }
                        });
                    }
                });
            } catch (Throwable e) {
                main.post(() -> {
                    if (requestId != requestGeneration || app.service() != service) return;
                    requestPending = false;
                    requestService = null;
                    if (visible) {
                        scopeStatus.setText("申请失败：" + e.getClass().getSimpleName() + "。请手动在管理器中勾选。");
                        scopeButton.setVisibility(View.VISIBLE);
                        scopeButton.setEnabled(true);
                    }
                });
            }
        });
        // Some frameworks never return a callback after dismissal. Restore retry without
        // interpreting timeout as approval, denial, or activation.
        main.postDelayed(() -> {
            if (requestPending && requestId == requestGeneration) {
                requestPending = false;
                requestService = null;
                if (visible && app.service() == service) {
                    scopeStatus.setText("等待框架确认超时；请检查弹窗或手动勾选后返回检测。");
                    scopeButton.setVisibility(View.VISIBLE);
                    scopeButton.setEnabled(true);
                }
            }
        }, 30000);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private View divider() {
        View bar = new View(this);
        bar.setBackgroundResource(R.drawable.bg_divider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(56), dp(3));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setGravity(Gravity.CENTER);
        wrapper.setPadding(0, dp(16), 0, dp(4));
        wrapper.addView(bar, lp);
        return wrapper;
    }

    private void addSection(LinearLayout parent, String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(15);
        view.setTextColor(PINK_DEEP);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_heart, 0, 0, 0);
        view.setCompoundDrawablePadding(dp(6));
        view.setPadding(0, dp(18), 0, dp(2));
        parent.addView(view, matchWrap());
    }

    private void addText(LinearLayout parent, String text, int sizeSp, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        view.setLineSpacing(dp(3), 1.1f);
        view.setPadding(0, dp(8), 0, 0);
        parent.addView(view, matchWrap());
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
