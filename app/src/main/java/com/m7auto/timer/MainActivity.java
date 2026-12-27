package com.m7auto.timer;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.TimePickerDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {
    private static final int COLOR_BG = Color.parseColor("#FFF6F9");
    private static final int COLOR_PINK = Color.parseColor("#F06292");
    private static final int COLOR_PINK_DARK = Color.parseColor("#D81B60");
    private static final int COLOR_PINK_LIGHT = Color.parseColor("#FCE4EC");
    private static final int COLOR_TEXT = Color.parseColor("#2D2330");
    private static final int COLOR_SUB = Color.parseColor("#7A6B7E");
    private static final int COLOR_GREEN = Color.parseColor("#43A047");
    private static final int COLOR_RED = Color.parseColor("#E53935");
    private static final int COLOR_LINE = Color.parseColor("#F3E5EB");

    private int selHour, selMinute;
    private Switch switchEnabled;
    private TextView timeValueView;
    private TextView nextRunView;
    private TextView pkgStatusView;
    private EditText editPackage;
    private EditText editKeywords;
    private EditText editTimeout;
    private Switch switchAutoHome;
    private LinearLayout permContainer;
    private TextView logView;

    private final Handler refreshHandler = new Handler(Looper.getMainLooper());
    private final Runnable periodicRefresh = new Runnable() {
        @Override public void run() {
            refreshStatusOnly();
            refreshHandler.postDelayed(this, 2000L);
        }
    };

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Notifier.ensureChannels(this);
        selHour = Prefs.getHour(this);
        selMinute = Prefs.getMinute(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(COLOR_BG);
        scroll.setClipToPadding(false);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int left = dp(18), top = dp(20), right = dp(18), bottom = dp(36);
        root.setPadding(left, top, right, bottom);
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(left, top + insets.getSystemWindowInsetTop(), right,
                    bottom + insets.getSystemWindowInsetBottom());
            return insets;
        });

        buildHeader(root);
        buildTimerCard(root);
        buildTargetCard(root);
        buildPermissionCard(root);
        buildTestCard(root);
        buildLogCard(root);
        buildHelpEntry(root);

        setContentView(scroll);
        refreshAll();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAll();
        refreshHandler.removeCallbacks(periodicRefresh);
        refreshHandler.postDelayed(periodicRefresh, 2000L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        refreshHandler.removeCallbacks(periodicRefresh);
    }

    private GradientDrawable bg(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private TextView tv(String text, float sizeSp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        t.setLineSpacing(dp(2), 1.08f);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private void margin(LinearLayout.LayoutParams lp, int l, int t, int r, int b) {
        lp.setMargins(dp(l), dp(t), dp(r), dp(b));
    }

    private LinearLayout card(LinearLayout root, String title, String subtitle) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        c.setBackground(bg(Color.WHITE, 20));
        c.setElevation(dp(1.5f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(lp, 0, 6, 0, 10);
        root.addView(c, lp);
        if (title != null) {
            TextView t = tv(title, 16, COLOR_TEXT, true);
            c.addView(t);
        }
        if (subtitle != null) {
            TextView s = tv(subtitle, 12.5f, COLOR_SUB, false);
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            margin(lp2, 0, 4, 0, 6);
            c.addView(s, lp2);
        }
        return c;
    }

    private Button makeBtn(String label, int bgColor, int textColor, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(textColor);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setBackground(bg(bgColor, 12));
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        b.setOnClickListener(l);
        return b;
    }

    private EditText edit(String value, int inputType) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setTextSize(14.5f);
        e.setTextColor(COLOR_TEXT);
        e.setInputType(inputType);
        e.setBackground(bg(Color.parseColor("#FAF4F7"), 10));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        e.setSingleLine(true);
        return e;
    }

    private void buildHeader(LinearLayout root) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView badge = tv("✦", 24, Color.WHITE, true);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(bg(COLOR_PINK, 26));
        row.addView(badge, new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(tp, 12, 0, 0, 0);
        titleBox.setLayoutParams(tp);
        titleBox.addView(tv("崩铁住校生救星", 22, COLOR_TEXT, true));
        titleBox.addView(tv("每天定点唤醒小助手 · 自动点击开始按钮", 12.5f, COLOR_SUB, false));
        row.addView(titleBox);
        root.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void buildTimerCard(LinearLayout root) {
        LinearLayout c = card(root, "每日定时", null);

        nextRunView = tv("", 13.5f, COLOR_PINK_DARK, true);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(np, 0, 2, 0, 8);
        nextRunView.setLayoutParams(np);
        c.addView(nextRunView);

        LinearLayout switchRow = new LinearLayout(this);
        switchRow.setGravity(Gravity.CENTER_VERTICAL);
        switchRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView lbl = tv("启用每日自动执行", 15, COLOR_TEXT, true);
        switchRow.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        switchEnabled = new Switch(this);
        switchEnabled.setChecked(Prefs.isEnabled(this));
        switchEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            saveSettings(isChecked);
            if (isChecked) {
                long next = AlarmScheduler.schedule(this);
                toast("已开启定时，下次执行：" + Prefs.formatDateTime(next));
            } else {
                AlarmScheduler.cancel(this);
                toast("已关闭每日定时");
            }
            refreshStatusOnly();
        });
        switchRow.addView(switchEnabled);
        c.addView(switchRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setGravity(Gravity.CENTER_VERTICAL);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams trp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(trp, 0, 12, 0, 12);
        TextView tl = tv("执行时间（每日刷新后建议 04:05～06:00）", 13, COLOR_SUB, false);
        timeRow.addView(tl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        timeValueView = tv(String.format(Locale.getDefault(), "%02d:%02d", selHour, selMinute), 20, COLOR_PINK_DARK, true);
        timeValueView.setGravity(Gravity.CENTER);
        timeValueView.setBackground(bg(COLOR_PINK_LIGHT, 12));
        timeValueView.setPadding(dp(16), dp(6), dp(16), dp(6));
        timeValueView.setOnClickListener(v -> {
            TimePickerDialog dlg = new TimePickerDialog(this, (view, hourOfDay, minute) -> {
                selHour = hourOfDay;
                selMinute = minute;
                timeValueView.setText(String.format(Locale.getDefault(), "%02d:%02d", selHour, selMinute));
            }, selHour, selMinute, true);
            dlg.show();
        });
        timeRow.addView(timeValueView);
        c.addView(timeRow, trp);

        Button saveBtn = makeBtn("保存设置并更新定时", COLOR_PINK, Color.WHITE, v -> {
            boolean enabled = switchEnabled.isChecked();
            saveSettings(enabled);
            if (enabled) {
                long next = AlarmScheduler.schedule(this);
                toast("已保存并开启定时，下次执行：" + Prefs.formatDateTime(next));
            } else {
                AlarmScheduler.schedule(this);
                toast("设置已保存（当前定时开关为关闭状态）");
            }
            refreshStatusOnly();
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        c.addView(saveBtn, sp);
    }

    private void buildTargetCard(LinearLayout root) {
        LinearLayout c = card(root, "目标应用与按钮", "已默认适配三月七小助手（top.m7a）的「开始日常 / 开始每日实训」按钮，并自动避开「停止」。");

        c.addView(tv("目标应用包名", 13, COLOR_SUB, false));
        LinearLayout pkgRow = new LinearLayout(this);
        pkgRow.setGravity(Gravity.CENTER_VERTICAL);
        pkgRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(prp, 0, 4, 0, 4);
        editPackage = edit(Prefs.getTargetPackage(this), InputType.TYPE_CLASS_TEXT);
        pkgRow.addView(editPackage, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button pickBtn = makeBtn("选择", COLOR_PINK_LIGHT, COLOR_PINK_DARK, v -> showAppPicker());
        LinearLayout.LayoutParams pbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(pbp, 8, 0, 0, 0);
        pkgRow.addView(pickBtn, pbp);
        c.addView(pkgRow, prp);

        pkgStatusView = tv("", 12.5f, COLOR_SUB, false);
        LinearLayout.LayoutParams pslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(pslp, 0, 2, 0, 10);
        pkgStatusView.setLayoutParams(pslp);
        c.addView(pkgStatusView);

        c.addView(tv("要点击的按钮文字（多个用逗号分隔）", 13, COLOR_SUB, false));
        editKeywords = edit(Prefs.getKeywordsRaw(this), InputType.TYPE_CLASS_TEXT);
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(kp, 0, 4, 0, 4);
        c.addView(editKeywords, kp);
        TextView tip = tv("优先精确匹配，其次前缀匹配；包含「停止 / 暂停 / 取消」的文字永远不会被点击。", 11.5f, COLOR_SUB, false);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(tp, 0, 0, 0, 10);
        tip.setLayoutParams(tp);
        c.addView(tip);

        c.addView(tv("最长查找/重试时间（秒，15～180）", 13, COLOR_SUB, false));
        editTimeout = edit(String.valueOf(Prefs.getTimeoutSec(this)), InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(ep, 0, 4, 0, 10);
        c.addView(editTimeout, ep);

        LinearLayout autoHomeRow = new LinearLayout(this);
        autoHomeRow.setOrientation(LinearLayout.HORIZONTAL);
        autoHomeRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView ah = tv("找不到按钮时自动点底部「首页」标签", 13.5f, COLOR_TEXT, false);
        autoHomeRow.addView(ah, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        switchAutoHome = new Switch(this);
        switchAutoHome.setChecked(Prefs.isAutoHomeTab(this));
        autoHomeRow.addView(switchAutoHome);
        c.addView(autoHomeRow);
    }

    private void buildPermissionCard(LinearLayout root) {
        LinearLayout c = card(root, "运行所需权限自检", "红灯项建议全部点右侧按钮开启，否则可能出现准点无法弹出小助手或点了没反应。");
        permContainer = new LinearLayout(this);
        permContainer.setOrientation(LinearLayout.VERTICAL);
        c.addView(permContainer);

        Button oemBtn = makeBtn("打开自启动 / 后台运行设置（国产机必看）", COLOR_PINK_LIGHT, COLOR_PINK_DARK,
                v -> openOemBackgroundSettings());
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(op, 0, 10, 0, 0);
        c.addView(oemBtn, op);
    }

    private void rebuildPermissions() {
        if (permContainer == null) return;
        permContainer.removeAllViews();

        addPermRow("无障碍自动点击服务", "核心：用于识别并点击「开始」按钮",
                AutoClickService.isServiceEnabled(this), "去开启", v -> {
                    try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                    catch (Throwable t) { toast("请手动到系统设置搜索「无障碍」"); }
                });

        boolean exactOk = Prefs.canExactAlarm(this);
        if (Build.VERSION.SDK_INT >= 31) {
            addPermRow("精确闹钟权限", exactOk ? "已授权准点唤醒" : "未授权时将自动使用系统闹钟模式（状态栏显示闹钟图标）",
                    exactOk, "去授权", v -> {
                        try {
                            Intent i = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                    Uri.parse("package:" + getPackageName()));
                            startActivity(i);
                        } catch (Throwable t) {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + getPackageName())));
                        }
                    });
        }

        boolean overlayOk = Settings.canDrawOverlays(this);
        addPermRow("悬浮窗权限", "核心：防止安卓 10+ 后台限制拦截小助手弹出",
                overlayOk, "去授权", v -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())));
                    } catch (Throwable t) {
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName())));
                    }
                });

        boolean notifOk = Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        addPermRow("通知权限", "接收每天自动执行的成功/失败结果推送",
                notifOk, "去开启", v -> {
                    if (Build.VERSION.SDK_INT >= 33) {
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 3001);
                    } else {
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName())));
                    }
                });

        boolean batteryOk = false;
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            batteryOk = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Throwable ignored) {}
        addPermRow("忽略电池优化", "防止息屏后系统休眠延迟或杀掉定时任务",
                batteryOk, "去设置", v -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + getPackageName())));
                    } catch (Throwable t) {
                        try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
                        catch (Throwable ignored) { toast("请在应用详情页手动关闭电池优化"); }
                    }
                });

        if (Build.VERSION.SDK_INT >= 34) {
            boolean fsiOk = false;
            try {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                fsiOk = nm != null && nm.canUseFullScreenIntent();
            } catch (Throwable ignored) {}
            addPermRow("全屏通知权限（息屏拉起兜底）", "用于息屏/锁屏时全屏拉起小助手",
                    fsiOk, "去开启", v -> {
                        try {
                            startActivity(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Throwable t) {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + getPackageName())));
                        }
                    });
        }
    }

    private void addPermRow(String title, String sub, boolean ok, String btnLabel, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));

        TextView dot = tv("●", 14, ok ? COLOR_GREEN : COLOR_RED, true);
        LinearLayout.LayoutParams dotp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(dotp, 0, 0, 8, 0);
        row.addView(dot, dotp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(tv(title, 14, COLOR_TEXT, true));
        TextView s = tv(sub, 11.5f, COLOR_SUB, false);
        s.setMaxLines(2);
        s.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(s);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (ok) {
            TextView tag = tv("已就绪", 12, COLOR_GREEN, true);
            tag.setPadding(dp(8), dp(4), 0, dp(4));
            row.addView(tag);
        } else {
            Button b = makeBtn(btnLabel, COLOR_PINK_LIGHT, COLOR_PINK_DARK, click);
            b.setTextSize(12.5f);
            b.setMinHeight(dp(36));
            b.setMinimumHeight(dp(36));
            row.addView(b);
        }

        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        permContainer.addView(row, rp);

        View line = new View(this);
        line.setBackgroundColor(COLOR_LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        permContainer.addView(line, lp);
    }

    private void buildTestCard(LinearLayout root) {
        LinearLayout c = card(root, "立即验证", "测试会马上走一遍「唤醒 -> 打开小助手 -> 找按钮点击」完整流程，不影响已设定的每日定时。");

        Button testBtn = makeBtn("立即测试一次（打开小助手并点击）", COLOR_PINK, Color.WHITE, v -> runTestNow());
        c.addView(testBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button manualOpenBtn = makeBtn("仅打开三月七小助手（检查首页按钮文字）", Color.parseColor("#F5F0F3"), COLOR_TEXT,
                v -> {
                    saveSettings(false);
                    String pkg = Prefs.getTargetPackage(this);
                    if (!RunForegroundService.isTargetInstalled(this, pkg)) {
                        toast("未检测到已安装目标应用：" + pkg);
                        return;
                    }
                    RunForegroundService.launchTargetDirect(this, pkg);
                });
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(mp, 0, 10, 0, 0);
        c.addView(manualOpenBtn, mp);
    }

    private void buildLogCard(LinearLayout root) {
        LinearLayout c = card(root, "运行日志", null);
        Button clearBtn = makeBtn("清空日志", Color.parseColor("#F5F0F3"), COLOR_SUB, v -> {
            LogStore.clear(this);
            logView.setText(LogStore.get(this));
        });
        c.addView(clearBtn);

        logView = tv(LogStore.get(this), 11.5f, Color.parseColor("#4E4354"), false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setBackground(bg(Color.parseColor("#FAF4F7"), 12));
        logView.setPadding(dp(12), dp(12), dp(12), dp(12));
        logView.setTextIsSelectable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(lp, 0, 10, 0, 0);
        c.addView(logView, lp);
    }

    private void buildHelpEntry(LinearLayout root) {
        Button helpBtn = makeBtn("使用说明与排错指南（第一次使用请读）", Color.WHITE, COLOR_PINK_DARK, v -> showHelp());
        helpBtn.setBackground(strokeBg(Color.WHITE, COLOR_PINK, 12));
        root.addView(helpBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private GradientDrawable strokeBg(int fill, int stroke, float radiusDp) {
        GradientDrawable g = bg(fill, radiusDp);
        g.setStroke(dp(1.5f), stroke);
        return g;
    }

    private void saveSettings(boolean enableFlag) {
        String pkg = editPackage.getText().toString().trim();
        if (pkg.isEmpty()) pkg = Prefs.DEFAULT_PACKAGE;
        String kws = editKeywords.getText().toString().trim();
        if (kws.isEmpty()) kws = Prefs.DEFAULT_KEYWORDS;
        int timeout = Prefs.getTimeoutSec(this);
        try {
            timeout = Integer.parseInt(editTimeout.getText().toString().trim());
        } catch (Throwable ignored) {}
        if (timeout < 15) timeout = 15;
        if (timeout > 180) timeout = 180;
        editTimeout.setText(String.valueOf(timeout));

        Prefs.sp(this).edit()
                .putBoolean(Prefs.KEY_ENABLED, enableFlag)
                .putInt(Prefs.KEY_HOUR, selHour)
                .putInt(Prefs.KEY_MINUTE, selMinute)
                .putString(Prefs.KEY_PACKAGE, pkg)
                .putString(Prefs.KEY_KEYWORDS, kws)
                .putInt(Prefs.KEY_TIMEOUT, timeout)
                .putBoolean(Prefs.KEY_AUTO_HOME, switchAutoHome.isChecked())
                .apply();
    }

    private void runTestNow() {
        saveSettings(switchEnabled.isChecked());
        final String pkg = Prefs.getTargetPackage(this);
        if (!RunForegroundService.isTargetInstalled(this, pkg)) {
            new AlertDialog.Builder(this)
                    .setTitle("未检测到三月七小助手")
                    .setMessage("包名「" + pkg + "」在当前手机上没有安装或不可启动。\n\n如果你安装的是其他助手，请通过「选择」按钮换成正确包名。")
                    .setPositiveButton("知道了", null)
                    .show();
            return;
        }
        if (RunForegroundService.isRunning()) {
            toast("上一次执行还在进行中，请稍候或看通知栏状态");
            return;
        }
        if (!AutoClickService.isServiceEnabled(this)) {
            new AlertDialog.Builder(this)
                    .setTitle("尚未开启无障碍服务")
                    .setMessage("没有无障碍服务就只能打开小助手、无法自动点击按钮。\n\n建议先点「去开启」，在列表中找到「崩铁住校生救星自动点击」并打开。是否仍然先测试打开应用？")
                    .setPositiveButton("仍然测试", (d, w) -> startRunServiceNow())
                    .setNegativeButton("去开启无障碍", (d, w) -> {
                        try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                        catch (Throwable ignored) {}
                    })
                    .show();
            return;
        }
        startRunServiceNow();
    }

    private void startRunServiceNow() {
        try {
            Intent svc = new Intent(this, RunForegroundService.class)
                    .setAction(RunForegroundService.ACTION_RUN)
                    .putExtra(RunForegroundService.EXTRA_MANUAL, true);
            startForegroundService(svc);
            toast("已开始测试！请观察屏幕，结果稍后会发通知并写入下方日志");
            refreshHandler.postDelayed(this::refreshAll, 3000L);
        } catch (Throwable t) {
            toast("启动失败：" + t.getMessage());
        }
    }

    private void refreshAll() {
        if (switchEnabled != null && !switchEnabled.isPressed()) {
            switchEnabled.setChecked(Prefs.isEnabled(this));
        }
        refreshStatusOnly();
        rebuildPermissions();
        if (logView != null) logView.setText(LogStore.get(this));
    }

    private void refreshStatusOnly() {
        if (nextRunView != null) {
            if (Prefs.isEnabled(this)) {
                long next = Prefs.sp(this).getLong(Prefs.KEY_NEXT_TRIGGER, Prefs.computeNextTrigger(this));
                boolean clockMode = Prefs.sp(this).getBoolean(Prefs.KEY_ALARM_CLOCK_MODE, false);
                String extra = clockMode ? "（系统闹钟模式）" : "";
                nextRunView.setText("下次执行：" + Prefs.formatDateTime(next) + " " + extra
                        + (Prefs.canExactAlarm(this) ? "" : " · 提示：可开启精确闹钟权限"));
            } else {
                nextRunView.setText("每日定时当前未开启 · 设定时间 " + String.format(Locale.getDefault(), "%02d:%02d", selHour, selMinute));
            }
        }
        if (pkgStatusView != null && editPackage != null) {
            String pkg = editPackage.getText().toString().trim();
            boolean installed = RunForegroundService.isTargetInstalled(this, pkg);
            pkgStatusView.setText(installed ? "✓ 已检测到目标应用已安装" : "⚠ 未检测到该包名的应用（保存后请确认包名无误）");
            pkgStatusView.setTextColor(installed ? COLOR_GREEN : COLOR_SUB);
        }
    }

    private void showAppPicker() {
        final List<String[]> apps = new ArrayList<>(); // [label, pkg]
        PackageManager pm = getPackageManager();
        Map<String, String> map = new LinkedHashMap<>();
        try {
            List<ResolveInfo> ris = pm.queryIntentActivities(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
            for (ResolveInfo r : ris) {
                if (r.activityInfo != null && r.activityInfo.packageName != null) {
                    String p = r.activityInfo.packageName;
                    String label = String.valueOf(r.loadLabel(pm));
                    if (!map.containsKey(p)) map.put(p, label);
                }
            }
        } catch (Throwable ignored) {}
        List<String> keys = new ArrayList<>(map.keySet());
        Collections.sort(keys, new Comparator<String>() {
            @Override public int compare(String a, String b) {
                if (a.equals(Prefs.DEFAULT_PACKAGE)) return -1;
                if (b.equals(Prefs.DEFAULT_PACKAGE)) return 1;
                return map.get(a).compareToIgnoreCase(map.get(b));
            }
        });
        for (String p : keys) apps.add(new String[]{map.get(p), p});
        String[] items = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) items[i] = apps.get(i)[0] + "\n" + apps.get(i)[1];
        new AlertDialog.Builder(this)
                .setTitle("选择要定时启动的应用")
                .setItems(items, (d, which) -> {
                    editPackage.setText(apps.get(which)[1]);
                    refreshStatusOnly();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void openOemBackgroundSettings() {
        String[][] candidates = {
                {"com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"},
                {"com.miui.securitycenter", "com.miui.appmanager.ApplicationsDetailsActivity"},
                {"com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"},
                {"com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"},
                {"com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity"},
                {"com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"},
                {"com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"},
                {"com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
                {"com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"},
                {"com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
                {"com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"},
        };
        for (String[] c : candidates) {
            try {
                Intent i = new Intent();
                i.setComponent(new ComponentName(c[0], c[1]));
                i.putExtra("packageName", getPackageName());
                startActivity(i);
                toast("请在列表中为本应用开启「自启动 / 允许后台活动」，小米红米还请在应用详情开启「后台弹出界面」");
                return;
            } catch (Throwable ignored) {}
        }
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
            toast("已进入本应用系统设置，请允许自启动/后台活动及「后台弹出界面」权限");
        } catch (Throwable t) {
            toast("请手动到系统设置为本应用开启自启动和后台弹出界面权限");
        }
    }

    private void showHelp() {
        String msg =
                "【使用步骤】\n" +
                "1. 先手动打开「三月七小助手」，选好运行方式（网页版或 Shizuku/Root 后台模式）并完成授权/登录。\n" +
                "2. 在小助手首页选好「首页任务」（日常或每日实训等），确认底部大按钮显示「开始日常」或「开始每日实训」。\n" +
                "3. 回到本 App，把上方权限自检里的红灯项全部开启（无障碍、悬浮窗、电池优化白名单、通知等），再点「保存设置并更新定时」。\n" +
                "4. 国产机务必点「自启动 / 后台运行设置」允许自启动；小米/红米请到本应用详情 → 权限管理 → 其他权限，把「后台弹出界面」设为允许。\n" +
                "5. 点击「立即测试一次」验证是否能自动打开并点击。确认无误后保持定时开启即可。\n\n" +
                "【重要提醒】\n" +
                "• 锁屏密码：若手机处于密码锁屏界面，安卓安全机制可能拦截点击。建议定时时段内保持屏幕可滑动解锁（无密码锁屏），或定时前不要锁屏。\n" +
                "• 安全防误触：程序只点击你配置的关键词（如「开始日常」），绝不点击「停止」。如果小助手已经在运行（按钮显示「停止」），会直接判定为成功并跳过。\n" +
                "• 运行模式：小助手「后台虚拟屏模式」开始后可在后台跑；「网页版模式」需要小助手保持在前台且亮屏（运行结束后可手动切回）。\n" +
                "• 本应用不联网、不收集任何信息，所有配置和日志只保存在手机本地。";
        new AlertDialog.Builder(this)
                .setTitle("使用说明与排错指南")
                .setMessage(msg)
                .setPositiveButton("我知道了", null)
                .show();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
