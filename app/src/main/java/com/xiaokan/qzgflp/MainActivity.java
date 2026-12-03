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
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import io.github.libxposed.service.XposedService;

public final class MainActivity extends Activity {

    private final ExecutorService scopeWorker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView scopeStatus;
    private Button scopeButton;
    private int queryGeneration;
    private boolean visible;
    private boolean requestPending;
    private int requestGeneration;
    private final List<String> missing = new ArrayList<>();
    private static final List<String> REQUIRED = Arrays.asList("system", "com.android.systemui");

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
        subtitle.setText("1.4.0 实验版 · 系统层 · API 102 / legacy");
        subtitle.setTextSize(12);
        subtitle.setTextColor(TEXT_SOFT);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, dp(6), 0, 0);
        card.addView(subtitle, matchWrap());

        card.addView(divider(), matchWrap());

        addSection(card, "作用域状态");
        scopeStatus = new TextView(this);
        scopeStatus.setTextSize(14);
        scopeStatus.setTextColor(TEXT_MAIN);
        scopeStatus.setLineSpacing(dp(3), 1.1f);
        scopeStatus.setText("正在连接框架服务…");
        card.addView(scopeStatus, matchWrap());
        scopeButton = new Button(this);
        scopeButton.setText("申请缺失的系统作用域");
        scopeButton.setVisibility(View.GONE);
        scopeButton.setOnClickListener(v -> requestMissing());
        card.addView(scopeButton, matchWrap());
        addText(card, "仅检测并申请系统框架与系统界面，不申请普通应用。授权后需重启；其他厂商截图组件可在管理器按需勾选。", 13, TEXT_SOFT);

        addSection(card, "使用说明");
        addText(card, "① 在 LSPosed 中启用本模块，作用域勾选「系统框架（system）」，可再加「系统界面」「Oplus 截屏」「Oplus 应用平台」等截图组件，然后重启手机。", 15, TEXT_MAIN);
        addText(card, "② 尝试从系统及截图组件处理 FLAG_SECURE、安全层和录屏截图；实际效果取决于 ROM、权限及渲染路径，不保证所有应用或 DRM 内容均可捕获。", 15, TEXT_MAIN);
        addText(card, "③ 手机需要已 Root 并装有兼容 Xposed 的框架。自动申请需要现代服务；厂商与版本兼容性需逐机验证。", 15, TEXT_MAIN);

        addSection(card, "适配范围");
        addText(card, "Android 9（API 28）起 · 以系统层为主，不保证覆盖应用自定义机制", 15, LILAC);
        addText(card, "包含 HyperOS / One UI / ColorOS 的候选兼容路径，未逐机验证", 15, LILAC);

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
        ((ScopeApp) getApplication()).attach(this);
        refreshScope();
    }

    @Override protected void onStop() {
        visible = false;
        queryGeneration++;
        ((ScopeApp) getApplication()).detach(this);
        super.onStop();
    }

    @Override protected void onDestroy() {
        scopeWorker.shutdownNow();
        super.onDestroy();
    }

    void onScopeServiceChanged() {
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
            scopeStatus.setText("尚未连接现代框架服务。请先在 LSPosed 启用本模块并返回；如果是旧版框架，请在管理器手动勾选系统框架及系统界面。无法仅凭未连接判断模块是否启用。");
            return;
        }
        scopeStatus.setText("正在读取框架的实际作用域…");
        scopeWorker.execute(() -> {
            try {
                List<String> actual = service.getScope();
                List<String> absent = new ArrayList<>();
                if (actual == null) throw new IllegalStateException("框架返回空的作用域结果");
                for (String target : REQUIRED) if (!actual.contains(target)) absent.add(target);
                main.post(() -> {
                    if (!visible || generation != queryGeneration || app.service() != service) return;
                    missing.clear(); missing.addAll(absent);
                    if (absent.isEmpty()) {
                        scopeStatus.setText("已授权系统框架与系统界面。作用域授权不代表 Hook 已生效；变更后请重启设备并实际截图验证。");
                        scopeButton.setVisibility(View.GONE);
                    } else {
                        scopeStatus.setText("缺少：" + pretty(absent) + "。点击下方按钮向框架申请，须在框架弹窗中确认。");
                        scopeButton.setVisibility(View.VISIBLE);
                        scopeButton.setEnabled(!requestPending);
                    }
                });
            } catch (Throwable e) {
                main.post(() -> {
                    if (!visible || generation != queryGeneration || app.service() != service) return;
                    scopeStatus.setText("读取作用域失败：" + e.getClass().getSimpleName() + "。请在 LSPosed 中手动核对，返回页面可重新检测。");
                    scopeButton.setVisibility(View.GONE);
                });
            }
        });
    }

    private String pretty(List<String> targets) {
        List<String> names = new ArrayList<>();
        for (String target : targets) names.add(target.equals("system") ? "系统框架" : "系统界面");
        return android.text.TextUtils.join("、", names);
    }

    private void requestMissing() {
        ScopeApp app = (ScopeApp) getApplication();
        XposedService service = app.service();
        if (service == null || missing.isEmpty() || requestPending) { refreshScope(); return; }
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
                            refreshScope();
                        });
                    }
                    @Override public void onScopeRequestFailed(String message) {
                        main.post(() -> {
                            if (requestId != requestGeneration || app.service() != service) return;
                            requestPending = false;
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
                    if (visible) {
                        scopeStatus.setText("申请失败：" + e.getClass().getSimpleName() + "。请手动在管理器中勾选。");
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
                if (visible && app.service() == service) {
                    scopeStatus.setText("等待框架确认超时；请检查弹窗或手动勾选后返回检测。");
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
