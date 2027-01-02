package com.m7auto.timer;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.NotificationManager;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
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
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {
    // 三月七小助手同款深色主题：炭黑底 + 樱花粉 + 冰蓝点缀
    private static final int COLOR_BG = Color.parseColor("#1C1A20");
    private static final int COLOR_BG_BOTTOM = Color.parseColor("#242029");
    private static final int COLOR_CARD = Color.parseColor("#27242E");
    private static final int COLOR_CARD_ALT = Color.parseColor("#322E3A");
    private static final int COLOR_PINK = Color.parseColor("#F48FB1");
    private static final int COLOR_PINK_DARK = Color.parseColor("#F48FB1");
    private static final int COLOR_PINK_LIGHT = Color.parseColor("#3E2736");
    private static final int COLOR_ICE = Color.parseColor("#7CC4FA");
    private static final int COLOR_ICE_DARK = Color.parseColor("#8ED0FF");
    private static final int COLOR_ICE_LIGHT = Color.parseColor("#253A4C");
    private static final int COLOR_BORDER = Color.parseColor("#3B3644");
    private static final int COLOR_TEXT = Color.parseColor("#F3EDF5");
    private static final int COLOR_SUB = Color.parseColor("#AEA3B5");
    private static final int COLOR_GREEN = Color.parseColor("#52D6A0");
    private static final int COLOR_RED = Color.parseColor("#FF6B7B");
    private static final int COLOR_LINE = Color.parseColor("#3B3644");

    private static final String M7A_OFFICIAL_SITE = "https://m7a.top/";

    private static final int REQ_EXPORT_FILE = 4001;
    private static final int REQ_IMPORT_FILE = 4002;
    private static final int REQ_HOLIDAY_FILE = 4003;

    private List<Prefs.ScheduleSlot> slotList = new ArrayList<>();
    private LinearLayout slotsContainer;
    private Switch switchEnabled;
    private TextView nextRunView;
    private TextView pkgStatusView;
    private EditText editKeywords;
    private EditText editTimeout;
    private Switch switchAutoHome;
    private Switch switchAutoScreenOffDone;
    private Switch switchStayAwake;
    private TextView stayStatusView;
    private Button stayStyleBtn;
    private boolean staySwitchSyncing = false;
    private Switch switchAutoOledGuard;
    private Button autoOledLeadBtn;
    private boolean autoGuardSyncing = false;
    private boolean autoGuardPromptShown = false;
    private EditText editPreSteps;
    private EditText editPostSteps;
    private LinearLayout permContainer;
    // 国产 ROM 的自启动/后台锁定无系统读取接口：本次进程内手动确认后才变绿，冷启动重新强制自检
    private static boolean oemBgManualOk = false;
    private final List<String> mandatoryMissing = new ArrayList<>();
    private final LinearLayout[] tabPages = new LinearLayout[4];
    private final TextView[] tabButtons = new TextView[4];
    private int currentTab = 0;
    private boolean bypassMandatoryCheck = false;
    private TextView logView;
    private Dialog noticeDialog;
    private final CheckBox[] weekCheckBoxes = new CheckBox[7];
    private CheckBox workdayOnlyBox;
    private TextView dayFilterHintView;
    private Button onlineHolidayBtn;
    private TextView holidayOnlineStatusView;
    private boolean holidayUpdating = false;

    private final Handler refreshHandler = new Handler(Looper.getMainLooper());
    private final Runnable periodicRefresh = new Runnable() {
        @Override public void run() {
            refreshStatusOnly();
            if (logView != null) logView.setText(LogStore.get(MainActivity.this));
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
        slotList = Prefs.getScheduleSlots(this);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable pageBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{COLOR_BG, COLOR_BG_BOTTOM});
        page.setBackground(pageBg);

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int left = dp(16), top = dp(18), right = dp(16), bottom = dp(16);
        root.setPadding(left, top, right, bottom);
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 底部四标签栏（仿三月七小助手：首页 / 任务 / 日志 / 设置）
        LinearLayout tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setGravity(Gravity.CENTER_VERTICAL);
        tabBar.setPadding(dp(8), dp(6), dp(8), dp(10));
        tabBar.setBackgroundColor(Color.parseColor("#16141A"));
        page.addView(tabBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        String[] tabNames = {"⌂ 首页", "▤ 任务", "▧ 日志", "⚙ 设置"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView tab = tv(tabNames[i], 13, COLOR_SUB, true);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(dp(6), dp(10), dp(6), dp(10));
            tabButtons[i] = tab;
            tab.setOnClickListener(v -> selectTab(idx));
            tabBar.addView(tab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        for (int i = 0; i < 4; i++) {
            tabPages[i] = new LinearLayout(this);
            tabPages[i].setOrientation(LinearLayout.VERTICAL);
            root.addView(tabPages[i], new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        // 首页：声明 + 可展开重要提醒 + 头部 + 快捷双卡 + 目标应用 + 立即验证 + 常亮等待（防自动锁屏）
        buildTopCards(tabPages[0]);
        buildHeader(tabPages[0]);
        buildQuickCards(tabPages[0]);
        buildTargetCard(tabPages[0]);
        buildTestCard(tabPages[0]);
        buildStayAwakeCard(tabPages[0]);
        // 任务：每日定时 + 完成后自动息屏 + 动作步骤编排
        buildTimerCard(tabPages[1]);
        buildAutoScreenOffCard(tabPages[1]);
        buildStepsCard(tabPages[1]);
        // 日志：运行日志 + 规则导入导出
        buildLogCard(tabPages[2]);
        buildExportCard(tabPages[2]);
        // 设置：强制权限自检 + 用前先看
        buildPermissionCard(tabPages[3]);
        buildHelpEntry(tabPages[3]);

        setContentView(page);
        selectTab(0);
        loadInputsFromPrefs();
        refreshAll();
        // 启动即检测三月七小助手是否已安装，未安装自动跳转官网
        ensureM7aInstalledOrOpenSite();

        // 节假日表超过 24 小时未联网更新时，后台静默拉取一次今年/明年的最新安排
        long lastHolidaySync = Prefs.sp(this).getLong(Prefs.KEY_HOLIDAY_LAST_UPDATE, 0L);
        if (System.currentTimeMillis() - lastHolidaySync > 24L * 3600L * 1000L) {
            updateHolidaysOnlineNow(true);
        }

        // 打开软件时自动弹出全屏「用前先看」，除非用户已勾选「以后不再弹出此窗口」
        if (!Prefs.sp(this).getBoolean(Prefs.KEY_SKIP_START_NOTICE, false)) {
            showHelp();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAll();
        refreshHandler.removeCallbacks(periodicRefresh);
        refreshHandler.postDelayed(periodicRefresh, 2000L);
        // 自动 OLED 护屏：进入提前窗口内则自动开启（无需手动开关），返回本页时自动检查一次
        refreshHandler.postDelayed(() -> autoOledGuardCheck(true), 500L);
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

    private GradientDrawable strokeBg(int fill, int stroke, float radiusDp) {
        GradientDrawable g = bg(fill, radiusDp);
        g.setStroke(dp(1.5f), stroke);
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
        c.setBackground(strokeBg(COLOR_CARD, COLOR_BORDER, 20));
        c.setElevation(dp(2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(lp, 0, 6, 0, 10);
        root.addView(c, lp);
        if (title != null) {
            TextView titleView = tv("✦ " + title, 16, COLOR_PINK_DARK, true);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (subtitle != null) margin(tlp, 0, 0, 0, 2);
            c.addView(titleView, tlp);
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
        b.setTextSize(13.5f);
        b.setTextColor(textColor);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setBackground(bg(bgColor, 12));
        b.setMinHeight(dp(42));
        b.setMinimumHeight(dp(42));
        b.setPadding(dp(12), dp(8), dp(12), dp(8));
        b.setOnClickListener(l);
        return b;
    }

    private Button smallBtn(String label, View.OnClickListener l) {
        Button b = makeBtn(label, COLOR_PINK_LIGHT, COLOR_PINK_DARK, l);
        b.setTextSize(12);
        b.setMinHeight(dp(36));
        b.setMinimumHeight(dp(36));
        return b;
    }

    private EditText edit(String value, int inputType) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setTextSize(14.5f);
        e.setTextColor(COLOR_TEXT);
        e.setInputType(inputType);
        e.setBackground(bg(COLOR_CARD_ALT, 10));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        e.setSingleLine(true);
        return e;
    }

    private EditText editMulti(String value, String hint, int minLines) {
        EditText e = edit(value, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setSingleLine(false);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setMinLines(minLines);
        e.setMinHeight(dp(76));
        e.setHint(hint);
        e.setHintTextColor(Color.parseColor("#7E7488"));
        return e;
    }

    private LinearLayout horizontalRow(LinearLayout parent, int topMarginDp, int bottomMarginDp) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(lp, 0, topMarginDp, 0, bottomMarginDp);
        parent.addView(row, lp);
        return row;
    }

    private void addHalfButton(LinearLayout row, Button b, boolean isFirst) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        margin(lp, isFirst ? 0 : 4, 0, isFirst ? 4 : 0, 0);
        row.addView(b, lp);
    }

    /** 顶部两张小卡片：独立制作声明 + 可展开的「重要提醒」。 */
    private void buildTopCards(LinearLayout root) {
        LinearLayout disclaimer = new LinearLayout(this);
        disclaimer.setOrientation(LinearLayout.HORIZONTAL);
        disclaimer.setGravity(Gravity.CENTER_VERTICAL);
        disclaimer.setPadding(dp(12), dp(9), dp(12), dp(9));
        disclaimer.setBackground(strokeBg(COLOR_CARD, COLOR_BORDER, 12));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(dlp, 0, 0, 0, 8);
        disclaimer.setLayoutParams(dlp);
        disclaimer.addView(tv("✦", 13, COLOR_ICE_DARK, true));
        TextView dt = tv("本工具由 StarWishHi 独立制作，与三月七小助手团队及米哈游 / HoYoverse 无任何关联。",
                11f, COLOR_SUB, false);
        LinearLayout.LayoutParams dtp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        margin(dtp, 8, 0, 0, 0);
        disclaimer.addView(dt, dtp);
        root.addView(disclaimer);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(strokeBg(Color.parseColor("#3A232C"), Color.parseColor("#8A4452"), 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(lp, 0, 0, 0, 10);
        box.setLayoutParams(lp);

        final boolean[] expanded = {false};
        LinearLayout head = horizontalRow(box, 0, 0);
        head.setPadding(dp(12), dp(9), dp(12), dp(9));
        head.addView(tv("⚠ 重要提醒", 13, Color.parseColor("#FF8A94"), true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView toggle = tv("右侧展开 ▾", 12, Color.parseColor("#FFB3BA"), false);
        head.addView(toggle);

        final LinearLayout detail = new LinearLayout(this);
        detail.setOrientation(LinearLayout.VERTICAL);
        detail.setPadding(dp(12), 0, dp(12), dp(11));
        detail.setVisibility(View.GONE);
        detail.addView(tv("如果手机熄屏后开启定时，记得把手机的锁屏密码关闭！（密码/指纹锁屏会拦截自动拉起与点击）",
                12f, Color.parseColor("#FF8A94"), true));
        TextView tip = tv("不想关密码？可在手机「设置 → 安全/锁屏密码 → 智能锁 / 可信地点」把手机常放的位置添加为可信地点，到该地点即可免密解锁，无需关闭锁屏密码。添加后请先用「立即验证 → 熄屏唤醒测试」确认能正常解锁；部分手机会弹出位置权限或安全确认弹窗，需先点允许/确认。",
                11.5f, Color.parseColor("#FFB3BA"), false);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(tp, 0, 6, 0, 0);
        tip.setLayoutParams(tp);
        detail.addView(tip);
        box.addView(detail);

        head.setOnClickListener(v -> {
            expanded[0] = !expanded[0];
            detail.setVisibility(expanded[0] ? View.VISIBLE : View.GONE);
            toggle.setText(expanded[0] ? "收起 ▴" : "右侧展开 ▾");
        });
        root.addView(box);
    }

    private void selectTab(int idx) {
        currentTab = idx;
        for (int i = 0; i < 4; i++) {
            tabPages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
            TextView b = tabButtons[i];
            if (i == idx) {
                GradientDrawable pill = bg(Color.parseColor("#8E2C5F"), 20);
                b.setBackground(pill);
                b.setTextColor(Color.WHITE);
            } else {
                b.setBackground(null);
                b.setTextColor(COLOR_SUB);
            }
        }
    }

    /** 仿三月七小助手首页快捷双卡：权限自检状态 / 定时状态。 */
    private void buildQuickCards(LinearLayout root) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(rlp, 0, 0, 0, 10);
        row.setLayoutParams(rlp);

        LinearLayout permCard = quickCard("✓", Color.parseColor("#2E8B6E"), "权限自检",
                "点击查看强制自检", v -> selectTab(3));
        LinearLayout timerCard = quickCard("✦", Color.parseColor("#9C2F63"), "每日定时",
                "点击查看时间点", v -> selectTab(1));
        row.addView(permCard, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        margin(gap, 10, 0, 0, 0);
        row.addView(timerCard, gap);
        root.addView(row);

        LinearLayout statusCard = new LinearLayout(this);
        statusCard.setOrientation(LinearLayout.VERTICAL);
        statusCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        statusCard.setBackground(strokeBg(COLOR_CARD, COLOR_BORDER, 20));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(slp, 0, 0, 0, 10);
        statusCard.setLayoutParams(slp);
        statusCard.addView(tv("运行状态", 14, COLOR_TEXT, true));
        statusCard.addView(tv("三月七小助手已锁定 · " +
                (RunForegroundService.isRunning() ? "正在执行任务…" : "当前没有任务在运行"), 12f, COLOR_SUB, false));
        root.addView(statusCard);
    }

    private LinearLayout quickCard(String icon, int iconColor, String title, String sub, View.OnClickListener click) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        c.setBackground(strokeBg(COLOR_CARD, COLOR_BORDER, 20));
        c.setOnClickListener(click);
        TextView ic = tv(icon, 20, Color.WHITE, true);
        ic.setGravity(Gravity.CENTER);
        GradientDrawable circle = bg(iconColor, 20);
        c.addView(ic, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView t = tv(title, 15, COLOR_TEXT, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(tlp, 0, 12, 0, 2);
        c.addView(t, tlp);
        c.addView(tv(sub, 11.5f, COLOR_SUB, false));
        return c;
    }

    private void buildHeader(LinearLayout root) {
        LinearLayout banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable hero = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#4A2439"), Color.parseColor("#342538"), Color.parseColor("#22384C")});
        hero.setCornerRadius(dp(22));
        hero.setStroke(dp(1), Color.parseColor("#6E415A"));
        banner.setBackground(hero);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(blp, 0, 0, 0, 12);
        banner.setLayoutParams(blp);

        TextView badge = tv("✦", 26, Color.WHITE, true);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable star = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{COLOR_PINK, COLOR_ICE});
        star.setCornerRadius(dp(26));
        badge.setBackground(star);
        banner.addView(badge, new LinearLayout.LayoutParams(dp(52), dp(52)));

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        margin(tp, 14, 0, 0, 0);
        titleBox.setLayoutParams(tp);
        titleBox.addView(tv("崩铁住校生救星", 22, COLOR_PINK_DARK, true));
        titleBox.addView(tv("✧ 三月七小助手专属 · 定时唤醒 · 自动点日常 ✧", 11.5f, COLOR_ICE_DARK, false));
        banner.addView(titleBox);
        root.addView(banner);
    }

    private void buildTimerCard(LinearLayout root) {
        LinearLayout c = card(root, "每日定时（支持多个时间点）", null);

        nextRunView = tv("", 13.5f, COLOR_PINK_DARK, true);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(np, 0, 2, 0, 8);
        nextRunView.setLayoutParams(np);
        c.addView(nextRunView);

        LinearLayout switchRow = horizontalRow(c, 0, 8);
        switchRow.addView(tv("启用定时总开关", 15, COLOR_TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        switchEnabled = new Switch(this);
        switchEnabled.setChecked(Prefs.isEnabled(this));
        switchEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked && !bypassMandatoryCheck && !mandatoryMissing.isEmpty()) {
                switchEnabled.setChecked(false);
                showMandatoryCheckDialog();
                return;
            }
            applyTimerSwitch(isChecked);
        });
        switchRow.addView(switchEnabled);

        c.addView(tv("定时时间点（修改时间点或开关立即生效，最多 10 个）", 12.5f, COLOR_SUB, false));
        slotsContainer = new LinearLayout(this);
        slotsContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams scp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(scp, 0, 8, 0, 8);
        c.addView(slotsContainer, scp);

        Button addBtn = makeBtn("＋ 添加一个时间点（如 12:30 或 21:00）", COLOR_PINK_LIGHT, COLOR_PINK_DARK, v -> {
            if (slotList.size() >= Prefs.MAX_SLOTS) {
                toast("最多支持 " + Prefs.MAX_SLOTS + " 个时间点");
                return;
            }
            TimePickerDialog dlg = new TimePickerDialog(this, (view, hourOfDay, minute) -> {
                if (hasTimeConflict(slotList, -1, hourOfDay, minute)) {
                    toast("这个时间点已经存在啦，不会重复添加");
                    return;
                }
                slotList.add(new Prefs.ScheduleSlot(hourOfDay, minute, true));
                sortSlots(slotList);
                commitSlotsAndApply();
                rebuildSlotsList();
                toast("已添加时间点 " + String.format(Locale.getDefault(), "%02d:%02d", hourOfDay, minute));
            }, 12, 30, true);
            dlg.show();
        });
        c.addView(addBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        buildDayFilterSection(c);

        Button saveBtn = makeBtn("保存所有设置（含包名/关键词/步骤）", COLOR_PINK, Color.WHITE, v -> {
            saveSettings(switchEnabled.isChecked());
            long next = AlarmScheduler.schedule(this);
            toast(Prefs.isEnabled(this)
                    ? "全部设置已保存，下次执行：" + Prefs.formatDateTime(next)
                    : "全部设置已保存（定时总开关当前关闭）");
            refreshStatusOnly();
            autoOledGuardCheck(true);
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(sp, 0, 10, 0, 0);
        c.addView(saveBtn, sp);
    }

    private void buildDayFilterSection(LinearLayout c) {
        TextView label = tv("执行星期（勾选每周在哪些天自动运行）", 13.5f, COLOR_TEXT, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(lp, 0, 14, 0, 4);
        label.setLayoutParams(lp);
        c.addView(label);

        String[] names = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
        boolean[] wd = Prefs.getWeekDays(this);
        LinearLayout rowA = horizontalRow(c, 0, 0);
        LinearLayout rowB = horizontalRow(c, 0, 2);
        for (int i = 0; i < 7; i++) {
            CheckBox cb = new CheckBox(this);
            cb.setText(names[i]);
            cb.setTextSize(14);
            cb.setTextColor(COLOR_TEXT);
            cb.setChecked(wd[i]);
            cb.setMinWidth(0);
            cb.setMinimumWidth(0);
            cb.setPadding(0, dp(4), dp(4), dp(4));
            cb.setOnClickListener(v -> onDayFilterEdited());
            weekCheckBoxes[i] = cb;
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 4) rowA.addView(cb, blp);
            else rowB.addView(cb, blp);
        }

        workdayOnlyBox = new CheckBox(this);
        workdayOnlyBox.setText("工作日（自动跳过调休）");
        workdayOnlyBox.setTextSize(15);
        workdayOnlyBox.setTextColor(COLOR_TEXT);
        workdayOnlyBox.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        workdayOnlyBox.setChecked(Prefs.isWorkdayOnly(this));
        workdayOnlyBox.setPadding(0, dp(2), 0, dp(2));
        workdayOnlyBox.setOnClickListener(v -> onDayFilterEdited());
        c.addView(workdayOnlyBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        dayFilterHintView = tv("", 12f, COLOR_SUB, false);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(hlp, 0, 0, 0, 6);
        dayFilterHintView.setLayoutParams(hlp);
        c.addView(dayFilterHintView);

        onlineHolidayBtn = makeBtn("联网更新放假调休表（获取今年/明年最新官方安排）",
                COLOR_PINK_LIGHT, COLOR_PINK_DARK, v -> updateHolidaysOnlineNow(false));
        LinearLayout.LayoutParams ohlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(ohlp, 0, 4, 0, 4);
        c.addView(onlineHolidayBtn, ohlp);

        holidayOnlineStatusView = tv("", 11.5f, COLOR_SUB, false);
        LinearLayout.LayoutParams hslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(hslp, 0, 0, 0, 6);
        holidayOnlineStatusView.setLayoutParams(hslp);
        c.addView(holidayOnlineStatusView);
        updateHolidayOnlineStatus();

        Button importHolidayBtn = smallBtn("手动导入节假日 JSON 文件（离线导入 holiday-cn 格式）", v -> importHolidayJsonFile());
        importHolidayBtn.setTextSize(11.5f);
        LinearLayout.LayoutParams ibp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(ibp, 0, 2, 0, 4);
        c.addView(importHolidayBtn, ibp);

        updateDayFilterUi();
    }

    private void onDayFilterEdited() {
        persistDayFilter();
        AlarmScheduler.schedule(this);
        updateDayFilterUi();
        rebuildSlotsList();
        refreshStatusOnly();
        if (switchEnabled.isChecked()) {
            long next = Prefs.computeNextTrigger(this);
            if (next > 0) {
                toast("日期规则已生效，下次执行：" + Prefs.formatDateTime(next));
            } else {
                toast("日期规则已保存（当前未选择任何可执行的星期）");
            }
        }
    }

    private void persistDayFilter() {
        if (workdayOnlyBox == null || weekCheckBoxes[0] == null) return;
        boolean[] wd = new boolean[7];
        for (int i = 0; i < 7; i++) wd[i] = weekCheckBoxes[i].isChecked();
        Prefs.saveDayFilter(this, wd, workdayOnlyBox.isChecked());
    }

    private void updateDayFilterUi() {
        if (workdayOnlyBox == null || weekCheckBoxes[0] == null) return;
        boolean workday = workdayOnlyBox.isChecked();
        for (int i = 0; i < 7; i++) {
            if (weekCheckBoxes[i] != null) {
                weekCheckBoxes[i].setEnabled(!workday);
                weekCheckBoxes[i].setAlpha(workday ? 0.4f : 1.0f);
            }
        }
        if (dayFilterHintView != null) {
            if (workday) {
                dayFilterHintView.setText("已开启工作日模式：所有官方工作日自动运行，跳过法定节假日和调休放假日，调休补班的周末也会执行。上方星期勾选暂不生效（内置离线表 + 联网自动同步最新官方安排）。");
                dayFilterHintView.setTextColor(COLOR_SUB);
            } else {
                boolean any = false;
                for (int i = 0; i < 7; i++) if (weekCheckBoxes[i] != null && weekCheckBoxes[i].isChecked()) any = true;
                if (any) {
                    dayFilterHintView.setText("当前按勾选的星期执行：" + Prefs.dayFilterSummary(this) + "，未勾选的星期不会触发。勾选立即生效。");
                    dayFilterHintView.setTextColor(COLOR_SUB);
                } else {
                    dayFilterHintView.setText("⚠ 尚未勾选任何星期，且未开启工作日模式，定时任务不会触发！");
                    dayFilterHintView.setTextColor(COLOR_RED);
                }
            }
        }
    }

    private boolean isNetworkConnected() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            Network n = cm.getActiveNetwork();
            NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
            return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable t) {
            return true; // 检测失败时仍然尝试连接
        }
    }

    private void updateHolidayOnlineStatus() {
        if (holidayOnlineStatusView == null) return;
        long last = Prefs.sp(this).getLong(Prefs.KEY_HOLIDAY_LAST_UPDATE, 0L);
        holidayOnlineStatusView.setText("节假日表当前收录年份：" + HolidayCalendar.coveredYearsText(this)
                + " ｜ 上次联网更新：" + (last > 0 ? Prefs.formatDateTime(last) : "尚未联网更新（用内置表）"));
    }

    private void updateHolidaysOnlineNow(final boolean silent) {
        if (holidayUpdating) return;
        if (!isNetworkConnected()) {
            if (!silent) toast("当前手机未连接网络，请连接 Wi-Fi 或移动数据后再更新");
            return;
        }
        holidayUpdating = true;
        if (onlineHolidayBtn != null) {
            onlineHolidayBtn.setEnabled(false);
            onlineHolidayBtn.setText("正在联网获取官方放假调休表...");
        }
        if (!silent) toast("开始联网获取最新节假日与调休安排...");

        new Thread(() -> {
            String summary = null;
            String err = null;
            try {
                summary = HolidayCalendar.updateFromNetwork(getApplicationContext());
            } catch (Throwable t) {
                err = String.valueOf(t.getMessage());
            }
            final String fSummary = summary;
            final String fErr = err;
            runOnUiThread(() -> {
                holidayUpdating = false;
                if (onlineHolidayBtn != null) {
                    onlineHolidayBtn.setEnabled(true);
                    onlineHolidayBtn.setText("联网更新放假调休表（获取今年/明年最新官方安排）");
                }
                if (fSummary != null) {
                    LogStore.add(MainActivity.this, (silent ? "后台自动" : "手动") + fSummary);
                    refreshAll();
                    rebuildSlotsList();
                    if (!silent) toast(fSummary);
                } else {
                    if (!silent) {
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle("联网更新节假日未成功")
                                .setMessage(fErr + "\n\n你仍可继续使用内置离线节假日表，或手动导入 JSON 文件。")
                                .setPositiveButton("知道了", null)
                                .show();
                    }
                }
            });
        }, "m7-holiday-sync").start();
    }

    private void importHolidayJsonFile() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_HOLIDAY_FILE);
        } catch (Throwable t) {
            toast("无法打开系统文件选择器：" + t.getMessage());
        }
    }

    private void rebuildSlotsList() {
        if (slotsContainer == null) return;
        slotsContainer.removeAllViews();
        for (int i = 0; i < slotList.size(); i++) {
            final int index = i;
            Prefs.ScheduleSlot slot = slotList.get(i);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(bg(COLOR_CARD_ALT, 12));
            row.setPadding(dp(10), dp(8), dp(10), dp(8));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            margin(rp, 0, 0, 0, 6);
            slotsContainer.addView(row, rp);

            TextView timeBtn = tv(slot.timeText(), 19, COLOR_PINK_DARK, true);
            timeBtn.setGravity(Gravity.CENTER);
            timeBtn.setBackground(bg(COLOR_PINK_LIGHT, 10));
            timeBtn.setPadding(dp(14), dp(6), dp(14), dp(6));
            timeBtn.setOnClickListener(v -> {
                TimePickerDialog dlg = new TimePickerDialog(this, (view, hourOfDay, minute) -> {
                    if (hasTimeConflict(slotList, index, hourOfDay, minute)) {
                        toast("已经有相同的时间点，请换一个时间");
                        return;
                    }
                    slot.hour = hourOfDay;
                    slot.minute = minute;
                    sortSlots(slotList);
                    commitSlotsAndApply();
                    rebuildSlotsList();
                    toast("时间点已更新为 " + String.format(Locale.getDefault(), "%02d:%02d", hourOfDay, minute));
                }, slot.hour, slot.minute, true);
                dlg.show();
            });
            row.addView(timeBtn);

            TextView perDay = tv(Prefs.dayFilterSummary(this), 11.5f, COLOR_SUB, false);
            LinearLayout.LayoutParams pdp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            margin(pdp, 10, 0, 0, 0);
            perDay.setLayoutParams(pdp);
            row.addView(perDay);

            View spacer = new View(this);
            row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

            Switch sw = new Switch(this);
            sw.setChecked(slot.enabled);
            sw.setOnCheckedChangeListener((b, checked) -> {
                slot.enabled = checked;
                commitSlotsAndApply();
                refreshStatusOnly();
            });
            row.addView(sw);

            Button del = makeBtn("删除", Color.parseColor("#3A3442"), COLOR_SUB, v -> {
                if (slotList.size() <= 1) {
                    toast("至少保留一个时间点；不需要定时可直接关掉它右侧的开关或总开关");
                    return;
                }
                slotList.remove(index);
                commitSlotsAndApply();
                rebuildSlotsList();
                toast("已删除该时间点");
            });
            del.setTextSize(12);
            del.setMinHeight(dp(36));
            del.setMinimumHeight(dp(36));
            del.setPadding(dp(10), dp(4), dp(10), dp(4));
            LinearLayout.LayoutParams delp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            margin(delp, 6, 0, 0, 0);
            row.addView(del, delp);
        }
    }

    private boolean hasTimeConflict(List<Prefs.ScheduleSlot> list, int ignoreIndex, int h, int m) {
        for (int i = 0; i < list.size(); i++) {
            if (i == ignoreIndex) continue;
            if (list.get(i).hour == h && list.get(i).minute == m) return true;
        }
        return false;
    }

    private static void sortSlots(List<Prefs.ScheduleSlot> list) {
        Collections.sort(list, (a, b) -> (a.hour * 60 + a.minute) - (b.hour * 60 + b.minute));
    }

    private void commitSlotsAndApply() {
        saveSettings(switchEnabled != null ? switchEnabled.isChecked() : Prefs.isEnabled(this));
        AlarmScheduler.schedule(this);
    }

    private void buildTargetCard(LinearLayout root) {
        LinearLayout c = card(root, "目标应用与按钮", "已默认适配三月七小助手（top.m7a）的「开始日常 / 开始每日实训」按钮，并自动避开「停止」。");

        c.addView(tv("目标应用（已锁定，仅支持三月七小助手）", 13, COLOR_SUB, false));
        LinearLayout pkgRow = horizontalRow(c, 4, 4);
        TextView lockedPkg = tv("✦ 三月七小助手  ·  " + Prefs.DEFAULT_PACKAGE, 14, COLOR_PINK_DARK, true);
        lockedPkg.setBackground(strokeBg(Color.parseColor("#3B2433"), Color.parseColor("#7A4562"), 12));
        lockedPkg.setPadding(dp(12), dp(10), dp(12), dp(10));
        pkgRow.addView(lockedPkg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button siteBtn = makeBtn("官网安装", COLOR_ICE_LIGHT, COLOR_ICE_DARK, v -> openOfficialSite());
        LinearLayout.LayoutParams pbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(pbp, 8, 0, 0, 0);
        pkgRow.addView(siteBtn, pbp);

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

        LinearLayout autoHomeRow = horizontalRow(c, 0, 0);
        autoHomeRow.addView(tv("找不到按钮时自动点底部「首页」标签", 13.5f, COLOR_TEXT, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        switchAutoHome = new Switch(this);
        switchAutoHome.setChecked(Prefs.isAutoHomeTab(this));
        autoHomeRow.addView(switchAutoHome);
    }

    /** 常亮等待（防自动锁屏 · 护屏）：手机久放 1～2 小时会被系统判定无操作自动锁定，此模式用最低亮度常亮撑到定时任务开始。 */
    private void buildStayAwakeCard(LinearLayout root) {
        LinearLayout c = card(root, "OLED 护屏 · 防自动锁屏（自动开启）",
                "自动 OLED 护屏默认开启、不挑机型：只要打开定时总开关并设好时间点，到点前会自动进入最低亮度护屏等待，一直撑到任务开始执行后自动退出并执行任务，不需要你手动开关。\n进入时先全屏提示「长按屏幕 5 秒即可退出」，随后自动隐藏顶部状态栏与底部导航条（含全面屏小白条）并铺满到挖孔区。");

        LinearLayout autoRow = horizontalRow(c, 0, 6);
        TextView autoLabel = tv("自动 OLED 护屏（全机型默认开启 · 到点自动生效）", 14, COLOR_PINK, true);
        autoRow.addView(autoLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        switchAutoOledGuard = new Switch(this);
        switchAutoOledGuard.setChecked(Prefs.isAutoOledGuard(this));
        switchAutoOledGuard.setOnCheckedChangeListener((btn, checked) -> onAutoOledGuardSwitch(checked));
        autoRow.addView(switchAutoOledGuard);

        autoOledLeadBtn = makeBtn("", COLOR_CARD_ALT, COLOR_TEXT, v -> {
            int cur = Prefs.getOledGuardLeadMin(this);
            int nextLead = cur == 30 ? 60 : cur == 60 ? 90 : cur == 90 ? 120 : 30;
            Prefs.setOledGuardLeadMin(this, nextLead);
            AlarmScheduler.schedule(this);
            autoOledGuardCheck(true);
            updateStayAwakeUi();
            toast("已设置：定时到点前 " + nextLead + " 分钟自动开启 OLED 护屏");
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(alp, 0, 2, 0, 8);
        c.addView(autoOledLeadBtn, alp);

        LinearLayout row = horizontalRow(c, 0, 6);
        TextView label = tv("立即开启一次常亮等待（手动，可选）", 14, COLOR_TEXT, true);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        switchStayAwake = new Switch(this);
        switchStayAwake.setChecked(Prefs.isStayAwakeOn(this) || StayAwakeService.isRunning());
        switchStayAwake.setOnCheckedChangeListener((btn, checked) -> onStayAwakeSwitch(checked));
        row.addView(switchStayAwake);

        stayStatusView = tv("", 13.5f, COLOR_PINK_DARK, true);
        LinearLayout.LayoutParams stp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(stp, 0, 2, 0, 8);
        stayStatusView.setLayoutParams(stp);
        c.addView(stayStatusView);

        stayStyleBtn = makeBtn("", COLOR_CARD_ALT, COLOR_TEXT, v -> {
            String cur = Prefs.getStayAwakeStyle(this);
            boolean toClock = Prefs.STAY_STYLE_BLACK.equals(cur);
            Prefs.setStayAwakeStyle(this, toClock ? Prefs.STAY_STYLE_CLOCK : Prefs.STAY_STYLE_BLACK);
            StayAwakeService.notifyStyleChanged(this);
            updateStayAwakeUi();
            toast(toClock ? "已切换：极暗迷你时钟（慢速漂移 + 呼吸，可看时间）" : "已切换：纯黑屏（最防烧屏，推荐）");
        });
        LinearLayout.LayoutParams sfp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(sfp, 0, 0, 0, 8);
        c.addView(stayStyleBtn, sfp);

        TextView explain = tv("【全屏 · 防状态栏/小白条烧屏】\n"
                + "· 进入后自动隐藏顶部状态栏与底部导航条（含全面屏小白条 / 手势条），窗口延展到刘海挖孔区域，整块屏幕只剩黑底画面，状态栏图标与小白条不会长时间常亮。\n"
                + "· 刚开启时会先全屏提示「长按屏幕 5 秒即可退出」约 6 秒（短时间显示，不会烧屏），随后自动进入下面的极暗护屏模式；若系统/手势临时唤出状态栏或小白条，会立刻重新隐藏。\n"
                + "【烧屏（OLED 残影）防护】\n"
                + "· 纯黑屏（默认 · 最防烧屏）：全屏纯黑，OLED 黑色像素不发光；每个周期只在随机位置极暗地淡入淡出显示约 8 秒倒计时提示，其余时间全黑。\n"
                + "· 极暗迷你时钟：极暗小字显示当前时间和倒计时，每 55～80 秒整体换到另一个格子，叠加小幅漂移和亮度「呼吸」，同一处像素不会长时间常亮。\n"
                + "· 亮度只作用在护屏层（窗口级最低亮度），不改动你的系统亮度设置；轻点屏幕可临时提亮 15 秒查看信息，随后自动回落。\n"
                + "【怎么退出】长按屏幕任意处约 5 秒（底部有进度条，松手取消）/ 点通知栏「退出常亮等待」/ 关闭本开关；按电源键熄屏会自动退出。\n"
                + "【衔接】到点开始执行任务时自动退出常亮等待并恢复正常亮度，交给定时任务与「任务完成后自动息屏」接管；关闭定时总开关或重启手机后常亮等待自动结束。\n"
                + "【提醒】常亮等待期间桌面会被全屏护屏层遮住（防误触），建议边充电使用；最长连续开启不建议超过一整晚（8～12 小时）。", 12, COLOR_SUB, false);
        LinearLayout.LayoutParams exp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(exp, 0, 0, 0, 2);
        c.addView(explain, exp);

        updateStayAwakeUi();
    }

    private void onAutoOledGuardSwitch(boolean checked) {
        if (autoGuardSyncing) return;
        Prefs.setAutoOledGuard(this, checked);
        if (checked) {
            Prefs.setOledGuardSuppressNext(this, 0L);
            AlarmScheduler.schedule(this);
            toast("已开启自动 OLED 护屏：到点前 " + Prefs.getOledGuardLeadMin(this) + " 分钟自动进入，无需手动");
            autoOledGuardCheck(true);
        } else {
            AlarmScheduler.schedule(this); // 同时取消已排定的提前护屏闹钟
            if (StayAwakeService.isRunning()) StayAwakeService.stop(this, "关闭了自动 OLED 护屏");
            toast("已关闭自动 OLED 护屏，之后不会再自动开启");
        }
        updateStayAwakeUi();
        refreshStatusOnly();
    }

    /**
     * 自动 OLED 护屏检查（不依赖任何品牌专属功能，只依赖定时与悬浮窗权限）：
     * 已进入提前窗口（下次定时前 N 分钟）且未被用户本次手动退出抑制时，自动开启护屏。
     */
    private void autoOledGuardCheck(boolean allowPromptPermission) {
        try {
            if (!Prefs.isAutoOledGuard(this) || !Prefs.isEnabled(this)) return;
            if (RunForegroundService.isRunning() || StayAwakeService.isRunning()) return;
            long now = System.currentTimeMillis();
            long next = Prefs.computeNextTrigger(this);
            if (next <= now + 60_000L) return;
            if (Prefs.getOledGuardSuppressNext(this) == next) return; // 用户本周期主动退出过
            long leadMs = Prefs.getOledGuardLeadMin(this) * 60_000L;
            if (now < next - leadMs) return; // 还没到提前窗口，交给提前护屏闹钟
            if (!Settings.canDrawOverlays(this)) {
                if (allowPromptPermission && !autoGuardPromptShown) {
                    autoGuardPromptShown = true;
                    new AlertDialog.Builder(this)
                            .setTitle("自动 OLED 护屏需要悬浮窗权限")
                            .setMessage("要实现「任何机型都不用手动开关、到点前自动进入护屏」，需要授予「悬浮窗 / 显示在其他应用上层」权限。\n\n点「去授权」开启后返回本页，就会自动进入护屏。")
                            .setPositiveButton("去授权", (d, w) -> {
                                try {
                                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:" + getPackageName())));
                                } catch (Throwable t) {
                                    toast("请到系统设置中授予悬浮窗权限");
                                }
                            })
                            .setNegativeButton("以后再说", null)
                            .show();
                }
                return;
            }
            StayAwakeService.start(this, "自动 OLED 护屏（提前窗口内自动开启）");
            updateStayAwakeUi();
        } catch (Throwable t) {
            LogStore.add(this, "自动 OLED 护屏检查异常：" + t.getMessage());
        }
    }

    private void onStayAwakeSwitch(boolean checked) {
        if (staySwitchSyncing) return;
        if (checked) {
            Prefs.setOledGuardSuppressNext(this, 0L); // 手动开启：解除本次抑制
            if (RunForegroundService.isRunning()) {
                syncStayAwakeSwitch(false);
                toast("定时任务正在执行中，请等本次任务结束后再开启常亮等待");
                return;
            }
            if (!Prefs.isEnabled(this) || Prefs.computeNextTrigger(this) <= 0L) {
                syncStayAwakeSwitch(false);
                toast("请先在「任务」页的「每日定时」打开定时总开关并启用至少一个时间点，常亮等待才知道要等到什么时候");
                return;
            }
            if (!Settings.canDrawOverlays(this)) {
                syncStayAwakeSwitch(false);
                new AlertDialog.Builder(this)
                        .setTitle("需要悬浮窗权限")
                        .setMessage("常亮等待需要「悬浮窗 / 显示在其他应用上层」权限来铺一层全屏护屏层（最低亮度 + 防烧屏覆盖）。\n\n请在权限自检里点「悬浮窗权限 → 去授权」，授权后回来再开启。")
                        .setPositiveButton("去授权", (d, w) -> {
                            try {
                                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:" + getPackageName())));
                            } catch (Throwable t) {
                                toast("请到系统设置中授予悬浮窗权限");
                            }
                        })
                        .setNegativeButton("取消", null)
                        .show();
                return;
            }
            StayAwakeService.start(this);
            toast("常亮等待已开启：先全屏提示，之后隐藏状态栏与小白条、以最低亮度保持常亮直到下次定时任务开始；长按屏幕约 5 秒可随时退出");
        } else {
            StayAwakeService.stop(this, "用户在设置中关闭常亮等待");
            toast("已关闭常亮等待");
        }
        updateStayAwakeUi();
        refreshHandler.postDelayed(this::refreshStatusOnly, 600L);
    }

    private void syncStayAwakeSwitch(boolean on) {
        if (switchStayAwake == null) return;
        staySwitchSyncing = true;
        switchStayAwake.setChecked(on);
        staySwitchSyncing = false;
    }

    private void updateStayAwakeUi() {
        if (stayStatusView == null) return;
        boolean on = Prefs.isStayAwakeOn(this) || StayAwakeService.isRunning();
        boolean clock = Prefs.STAY_STYLE_CLOCK.equals(Prefs.getStayAwakeStyle(this));
        long next = Prefs.sp(this).getLong(Prefs.KEY_NEXT_TRIGGER, 0L);
        if (next <= 0L && Prefs.isEnabled(this)) next = Prefs.computeNextTrigger(this);
        if (on) {
            String tail = next > 0L
                    ? "下次 " + Prefs.formatDateTime(next) + "（还剩 " + StayAwakeService.formatRemain(next - System.currentTimeMillis()) + "）"
                    : "当前没有下一次定时";
            stayStatusView.setText("● 常亮等待中 · " + tail + " · 样式：" + (clock ? "极暗迷你时钟" : "纯黑屏"));
            stayStatusView.setTextColor(COLOR_PINK_DARK);
        } else {
            stayStatusView.setText(next > 0L
                    ? "未开启常亮等待 · 下次定时：" + Prefs.formatDateTime(next) + "（提前开启可防久放自动锁屏）"
                    : "未开启常亮等待（请先在「每日定时」打开总开关并启用时间点）");
            stayStatusView.setTextColor(COLOR_SUB);
        }
        if (stayStyleBtn != null) {
            stayStyleBtn.setText("屏幕样式：" + (clock ? "极暗迷你时钟（慢速漂移 + 呼吸）" : "纯黑屏（最防烧屏 · 推荐）")
                    + "  ·  点击切换");
        }
        boolean want = Prefs.isStayAwakeOn(this) || StayAwakeService.isRunning();
        if (switchStayAwake != null && switchStayAwake.isChecked() != want) syncStayAwakeSwitch(want);
        if (switchAutoOledGuard != null) {
            boolean auto = Prefs.isAutoOledGuard(this);
            if (switchAutoOledGuard.isChecked() != auto) {
                autoGuardSyncing = true;
                switchAutoOledGuard.setChecked(auto);
                autoGuardSyncing = false;
            }
        }
        if (autoOledLeadBtn != null) {
            long nextT = next > 0L ? next : Prefs.computeNextTrigger(this);
            String pre = nextT > System.currentTimeMillis()
                    ? "，预计 " + new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                        .format(new java.util.Date(nextT - Prefs.getOledGuardLeadMin(this) * 60_000L)) + " 自动开"
                    : "";
            autoOledLeadBtn.setText("自动开启时机：提前 " + Prefs.getOledGuardLeadMin(this) + " 分钟自动进入"
                    + pre + " · 点击切换");
        }
        if (!on && autoOledLeadBtn != null && stayStatusView != null) {
            if (Prefs.isAutoOledGuard(this) && Prefs.isEnabled(this) && next > System.currentTimeMillis()) {
                long sup = Prefs.getOledGuardSuppressNext(this);
                stayStatusView.setText(sup == next
                        ? "本次已手动退出自动护屏 · 下次定时任务起将自动恢复自动护屏"
                        : "自动 OLED 护屏已开启 · 到点前 " + Prefs.getOledGuardLeadMin(this)
                            + " 分钟自动进入，无需手动（需已授悬浮窗权限）");
                stayStatusView.setTextColor(COLOR_GREEN);
            }
        }
    }

    private void buildAutoScreenOffCard(LinearLayout root) {
        LinearLayout c = card(root, "任务完成后自动息屏（独立功能）",
                "独立于下方的「动作步骤编排（进阶玩法）」，无需在步骤里写指令。勾选立即生效。");

        LinearLayout row = horizontalRow(c, 0, 6);
        TextView label = tv("识别到三月七小助手完成任务后自动给手机息屏", 14, COLOR_TEXT, true);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        switchAutoScreenOffDone = new Switch(this);
        switchAutoScreenOffDone.setChecked(Prefs.isAutoScreenOffOnDone(this));
        switchAutoScreenOffDone.setOnCheckedChangeListener((btn, checked) -> {
            Prefs.setAutoScreenOffOnDone(this, checked);
            toast(checked ? "已开启：小助手跑完任务后将自动息屏" : "已关闭完成后自动息屏");
        });
        row.addView(switchAutoScreenOffDone);

        c.addView(tv("判断方式：由本软件成功拉起并开始小助手任务后，后台持续观察小助手界面，当底部大按钮从「停止」恢复为「开始…」且连续确认 2 次（间隔 10 秒）后，自动发送系统关屏指令息屏。\n"
                + "注意事项：\n"
                + "· 需要保持无障碍服务开启并连接系统（用于识别界面和关屏，需安卓 9.0 及以上）。\n"
                + "· 后台虚拟屏模式下小助手窗口不在前台属正常，会继续监控不误判；最长监控 60 分钟。若屏幕中途已被手动按灭，会自动结束监控。\n"
                + "· 小助手运行期间屏幕需保持点亮（尤其是网页版，锁屏会暂停任务），本功能只负责在识别到完成后把屏幕关掉。", 12, COLOR_SUB, false));
    }

    private void buildStepsCard(LinearLayout root) {
        LinearLayout c = card(root, "动作步骤编排（进阶玩法）",
                "每行写一条指令（# 开头为注释）。可用指令：亮屏、回桌面、返回、等待 秒数（如「等待 3」）、打开应用 包名（可省略包名）。点击成功后步骤还额外支持：点击文字 内容（自动重试 8 秒）、关屏（锁屏省电）。");

        c.addView(tv("1. 启动前步骤（拉起小助手之前执行，可留空）", 13, COLOR_TEXT, true));
        editPreSteps = editMulti(Prefs.getPreSteps(this), "留空则直接拉起小助手。例：\n回桌面\n等待 3", 2);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(pp, 0, 4, 0, 6);
        c.addView(editPreSteps, pp);

        LinearLayout preTpl = horizontalRow(c, 0, 10);
        addHalfButton(preTpl, smallBtn("示例：先回桌面等3秒", v -> {
            editPreSteps.setText("回桌面\n等待 3\n");
            toast("已填入示例模板，点「保存所有设置」生效");
        }), true);
        addHalfButton(preTpl, smallBtn("示例：亮屏等2秒再开", v -> {
            editPreSteps.setText("亮屏\n等待 2\n");
            toast("已填入示例模板，点「保存所有设置」生效");
        }), false);

        c.addView(tv("2. 点击成功后步骤（点完「开始」后执行，可留空）", 13, COLOR_TEXT, true));
        editPostSteps = editMulti(Prefs.getPostSteps(this), "留空则保持小助手在前台。例：\n等待 60\n关屏", 2);
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(qp, 0, 4, 0, 6);
        c.addView(editPostSteps, qp);

        LinearLayout postTpl1 = horizontalRow(c, 0, 6);
        addHalfButton(postTpl1, smallBtn("模板：60秒后回桌面", v -> {
            editPostSteps.setText("# 给小助手留出启动虚拟屏的时间，再退回桌面\n等待 60\n回桌面\n");
            toast("已填入模板，点「保存所有设置」生效");
        }), true);
        addHalfButton(postTpl1, smallBtn("模板：60秒后关屏", v -> {
            editPostSteps.setText("# 给小助手留出启动虚拟屏的时间，再关屏省电（仅后台模式）\n等待 60\n关屏\n");
            toast("已填入关屏模板（注意：网页版运行模式不能用关屏！）");
        }), false);

        LinearLayout postTpl2 = horizontalRow(c, 0, 8);
        addHalfButton(postTpl2, smallBtn("模板：自动点「确认」弹窗", v -> {
            editPostSteps.setText("# 若开始后弹出确认框，自动点确认（没有则跳过）\n点击文字 确认\n");
            toast("已填入模板，点「保存所有设置」生效");
        }), true);
        addHalfButton(postTpl2, smallBtn("清空后续步骤", v -> {
            editPostSteps.setText("");
            toast("后续步骤已清空，点「保存所有设置」生效");
        }), false);

        TextView warn = tv("⚠ 重要：小助手「后台虚拟屏（Shizuku/Root）」模式可以在后台跑，用回桌面/关屏省电最香；但「网页版」模式要求小助手留在前台且亮屏，关屏或回桌面会暂停网页版任务，网页版请把后续步骤留空！", 11.5f, COLOR_PINK_DARK, false);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(wp, 0, 2, 0, 4);
        c.addView(warn, wp);
    }

    private void buildExportCard(LinearLayout root) {
        LinearLayout c = card(root, "规则导入 / 导出分享",
                "把时间点、目标包名、关键词和动作步骤打包成规则，方便发给别人一键套用（不含日志）。导入前会完整校验格式，文件损坏不会覆盖现有设置。");

        LinearLayout r1 = horizontalRow(c, 4, 6);
        addHalfButton(r1, makeBtn("导出为 JSON 文件", COLOR_PINK_LIGHT, COLOR_PINK_DARK, v -> exportToFile()), true);
        addHalfButton(r1, makeBtn("从 JSON 文件导入", COLOR_PINK_LIGHT, COLOR_PINK_DARK, v -> importFromFile()), false);

        LinearLayout r2 = horizontalRow(c, 0, 0);
        addHalfButton(r2, makeBtn("复制规则到剪贴板", COLOR_CARD_ALT, COLOR_TEXT, v -> copyRulesToClipboard()), true);
        addHalfButton(r2, makeBtn("从剪贴板导入规则", COLOR_CARD_ALT, COLOR_TEXT, v -> pasteRulesFromClipboard()), false);
    }

    private void buildPermissionCard(LinearLayout root) {
        LinearLayout c = card(root, "运行所需权限自检（强制自检）",
                "带「必检」标记的项目必须全部变绿；若有红点，开启定时时会强制弹窗提醒，否则熄屏定时到点大概率无法拉起小助手。");

        TextView explain = tv("【为什么必须开启这些权限】\n"
                + "• 自启动：手机重启或清理后台后，允许本软件自己启动来接收定时闹钟。\n"
                + "• 后台锁定 / 后台弹出界面：定时到点允许从后台直接把小助手弹到前台（国产 ROM 默认会拦截）。\n"
                + "• 电池设为无限制 / 不受电池优化：防止系统深度休眠延迟闹钟或直接杀掉本软件服务。\n"
                + "注：国产机的「自启动 / 后台锁定」没有系统读取接口，点「去设置」按厂商说明开启后，请点「我已设好」确认；每次重新打开软件都会再次强制自检。电池项可在「设置 → 电池 → 应用耗电管理」里选「无限制」。",
                11.5f, COLOR_SUB, false);
        explain.setBackground(strokeBg(Color.parseColor("#2F2A36"), Color.parseColor("#443B4C"), 12));
        explain.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(ep, 0, 6, 0, 8);
        explain.setLayoutParams(ep);
        c.addView(explain);

        permContainer = new LinearLayout(this);
        permContainer.setOrientation(LinearLayout.VERTICAL);
        c.addView(permContainer);
    }

    private void rebuildPermissions() {
        if (permContainer == null) return;
        permContainer.removeAllViews();
        mandatoryMissing.clear();

        boolean m7aInstalled = RunForegroundService.isTargetInstalled(this, Prefs.DEFAULT_PACKAGE);
        addPermRow("三月七小助手已安装", m7aInstalled
                ? "已检测到三月七小助手（top.m7a），可正常定时拉起"
                : "必检：未检测到三月七小助手，将自动打开官网 " + M7A_OFFICIAL_SITE + " 下载安装",
                m7aInstalled, "去官网安装", v -> openOfficialSite(), true);

        boolean a11yEnabled = AutoClickService.isServiceEnabled(this);
        boolean a11yConnected = AutoClickService.instance != null;
        String a11yDesc = (a11yEnabled && a11yConnected) ? "已连接系统，可自动点击与执行动作"
                : (a11yEnabled ? "已授权但服务未连接系统（可能被「受限设置」拦截），点右侧处理" : "核心：用于识别点击按钮、执行关屏/回桌面动作");
        addPermRow("无障碍自动点击服务", a11yDesc, a11yEnabled && a11yConnected,
                a11yEnabled && !a11yConnected ? "处理" : "去开启", v -> {
                    if (a11yEnabled && !a11yConnected) {
                        showAccessibilityNotConnectedDialog();
                    } else {
                        try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                        catch (Throwable t) { toast("请手动到系统设置搜索「无障碍」"); }
                    }
                }, true);

        boolean exactOk = Prefs.canExactAlarm(this);
        if (Build.VERSION.SDK_INT >= 31) {
            addPermRow("精确闹钟权限", exactOk ? "已授权准点唤醒" : "未授权时将自动使用系统闹钟模式（状态栏显示闹钟图标）",
                    exactOk, "去授权", v -> {
                        try {
                            startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Throwable t) {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + getPackageName())));
                        }
                    });
        }

        boolean overlayOk = Settings.canDrawOverlays(this);
        addPermRow("悬浮窗权限", "必检：防止安卓 10+ 后台限制拦截小助手弹出",
                overlayOk, "去授权", v -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())));
                    } catch (Throwable t) {
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName())));
                    }
                }, true);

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

        // 必检项：自启动 + 后台锁定/后台弹出界面（国产 ROM 无读取接口，采用「去设置 + 我已设好」确认，冷启动重新自检）
        addOemMandatoryRow();

        boolean batteryOk = false;
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            batteryOk = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Throwable ignored) {}
        addPermRow("电池设为无限制（忽略电池优化）", "必检：防止息屏后系统深度休眠延迟闹钟或杀掉后端服务；部分国产机还需在「电池 → 应用耗电管理」选「无限制」",
                batteryOk, "去设置", v -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + getPackageName())));
                    } catch (Throwable t) {
                        try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
                        catch (Throwable ignored) { toast("请到「设置 → 电池 → 应用耗电管理」把本应用设为无限制"); }
                    }
                }, true);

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

        // 强制自检结果汇总，置顶显示
        TextView summary;
        if (mandatoryMissing.isEmpty()) {
            summary = tv("✓ 强制自检已全部通过：必检项均已就绪，熄屏定时可正常触发",
                    12.5f, COLOR_GREEN, true);
            summary.setBackground(strokeBg(Color.parseColor("#1E3A31"), Color.parseColor("#3E8E6E"), 12));
        } else {
            summary = tv("✕ 强制自检未通过（" + mandatoryMissing.size() + " 项必检未就绪：" +
                    TextUtils.join("、", mandatoryMissing) + "）— 请点各行按钮全部变绿后再开启定时",
                    12.5f, COLOR_RED, true);
            summary.setBackground(strokeBg(Color.parseColor("#3A232C"), Color.parseColor("#8A4452"), 12));
        }
        summary.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(sp, 0, 0, 0, 4);
        summary.setLayoutParams(sp);
        permContainer.addView(summary, 0);
    }

    private void applyTimerSwitch(boolean isChecked) {
        saveSettings(isChecked);
        long next = AlarmScheduler.schedule(this);
        if (isChecked) autoOledGuardCheck(true);
        if (isChecked) {
            toast(next > 0 ? "已开启定时，下次执行：" + Prefs.formatDateTime(next) : "总开关已开启，但下方没有启用的时间点");
        } else {
            // 定时都关了，常亮等待已无意义，顺手结束，避免屏幕一直亮着耗电
            StayAwakeService.terminateIfRunning(this, "定时总开关已关闭，常亮等待自动结束");
            toast("已关闭全部定时");
        }
        refreshStatusOnly();
        rebuildPermissions();
    }

    /** 开启定时前强制自检：必检项未全部就绪时弹窗列出缺项，可去补设置或选择仍然开启。 */
    private void showMandatoryCheckDialog() {
        String missing = TextUtils.join("、", mandatoryMissing);
        new AlertDialog.Builder(this)
                .setTitle("强制自检未通过，暂不建议开启定时")
                .setMessage("以下必检项尚未就绪：\n" + missing
                        + "\n\n这些权限关系到熄屏定时到点时能否准点唤醒、允许本软件在后台拉起小助手并点击开始。"
                        + "\n请往下找到「运行所需权限自检（强制自检）」，把带「必检」的红点项全部变绿后再开启定时，否则可能到点不触发。")
                .setPositiveButton("去补设置", (d, w) -> toast("请向下滚动到「运行所需权限自检」，把红点必检项全部变绿"))
                .setNegativeButton("仍然开启", (d, w) -> {
                    bypassMandatoryCheck = true;
                    if (switchEnabled != null) switchEnabled.setChecked(true);
                    bypassMandatoryCheck = false;
                })
                .show();
    }

    private void openOfficialSite() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(M7A_OFFICIAL_SITE)));
        } catch (Throwable t) {
            toast("无法自动打开浏览器，请手动访问 " + M7A_OFFICIAL_SITE);
        }
    }

    /** 检测三月七小助手是否安装；未安装则提示并自动打开官网 https://m7a.top/ 。 */
    private boolean ensureM7aInstalledOrOpenSite() {
        if (RunForegroundService.isTargetInstalled(this, Prefs.DEFAULT_PACKAGE)) return true;
        toast("未检测到三月七小助手，正在打开官网 " + M7A_OFFICIAL_SITE + " 供安装");
        openOfficialSite();
        return false;
    }

    /** 自启动 + 后台锁定/后台弹出界面：两枚按钮（去设置 / 我已设好），每次冷启动重新确认。 */
    private void addOemMandatoryRow() {
        boolean ok = oemBgManualOk;
        if (!ok) mandatoryMissing.add("自启动与后台锁定");
        LinearLayout row = horizontalRow(permContainer, 0, 0);
        row.setPadding(0, dp(10), 0, dp(10));
        TextView dot = tv("●", 14, ok ? COLOR_GREEN : COLOR_RED, true);
        LinearLayout.LayoutParams dotp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(dotp, 0, 0, 8, 0);
        row.addView(dot, dotp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(tv("必检 · 自启动与后台锁定（国产机必看）", 14, COLOR_TEXT, true));
        TextView s = tv(ok
                ? "已确认开启自启动与后台锁定（每次重新打开软件会再次强制自检）"
                : "必检：开启「自启动」+「后台锁定/后台弹出界面」，否则定时到点系统可能拦截小助手弹出；按厂商说明开好后点「我已设好」",
                11.5f, COLOR_SUB, false);
        s.setMaxLines(3);
        texts.addView(s);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (ok) {
            TextView tag = tv("已就绪", 12, COLOR_GREEN, true);
            tag.setPadding(dp(8), dp(4), 0, dp(4));
            row.addView(tag);
        } else {
            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.VERTICAL);
            Button go = makeBtn("去设置", COLOR_PINK_LIGHT, COLOR_PINK_DARK, v -> showOemGuideDialog());
            go.setTextSize(12f);
            go.setMinHeight(dp(34));
            Button confirm = makeBtn("我已设好", COLOR_PINK, Color.WHITE, v -> {
                oemBgManualOk = true;
                rebuildPermissions();
                toast("已确认自启动与后台锁定开启，每次重新打开软件会再次自检");
            });
            confirm.setTextSize(12f);
            confirm.setMinHeight(dp(34));
            btns.addView(go);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            margin(cp, 0, 6, 0, 0);
            btns.addView(confirm, cp);
            row.addView(btns);
        }
    }

    private void addPermRow(String title, String sub, boolean ok, String btnLabel, View.OnClickListener click) {
        addPermRow(title, sub, ok, btnLabel, click, false);
    }

    private void addPermRow(String title, String sub, boolean ok, String btnLabel, View.OnClickListener click, boolean required) {
        if (required && !ok) mandatoryMissing.add(title.replace("必检 · ", ""));
        String displayTitle = required ? "必检 · " + title : title;
        LinearLayout row = horizontalRow(permContainer, 0, 0);
        row.setPadding(0, dp(10), 0, dp(10));

        TextView dot = tv("●", 14, ok ? COLOR_GREEN : COLOR_RED, true);
        LinearLayout.LayoutParams dotp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(dotp, 0, 0, 8, 0);
        row.addView(dot, dotp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(tv(displayTitle, 14, COLOR_TEXT, true));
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

        View line = new View(this);
        line.setBackgroundColor(COLOR_LINE);
        permContainer.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
    }

    private void buildTestCard(LinearLayout root) {
        LinearLayout c = card(root, "立即验证", "测试会马上走一遍「前置步骤 -> 打开小助手 -> 找按钮点击 -> 后置步骤」完整流程，不影响已设定的每日定时。");

        Button testBtn = makeBtn("▶  立即验证一次", COLOR_PINK, COLOR_BG, v -> runTestNow());
        testBtn.setBackground(bg(COLOR_PINK, 28));
        testBtn.setTextSize(16f);
        testBtn.setMinHeight(dp(54));
        testBtn.setMinimumHeight(dp(54));
        LinearLayout.LayoutParams tbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(tbp, 0, 4, 0, 10);
        c.addView(testBtn, tbp);

        Button screenOffTestBtn = makeBtn("熄屏唤醒测试（先关屏，等 3 秒自动亮屏再执行）",
                COLOR_PINK_LIGHT, COLOR_PINK_DARK, v -> runScreenOffTestNow());
        LinearLayout.LayoutParams sotp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(sotp, 0, 10, 0, 0);
        c.addView(screenOffTestBtn, sotp);

        TextView screenOffHint = tv("专门测试熄屏状态下的亮屏功能：先把手机屏幕关掉，保持 3 秒，再自动点亮屏幕并打开小助手。需开启无障碍服务；请确认已关闭锁屏密码。",
                11.5f, COLOR_SUB, false);
        LinearLayout.LayoutParams sohp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(sohp, 0, 6, 0, 2);
        screenOffHint.setLayoutParams(sohp);
        c.addView(screenOffHint);

        Button manualOpenBtn = makeBtn("仅打开三月七小助手（检查首页按钮文字）", COLOR_CARD_ALT, COLOR_TEXT,
                v -> {
                    saveSettings(switchEnabled.isChecked());
                    if (!ensureM7aInstalledOrOpenSite()) return;
                    RunForegroundService.launchTargetDirect(this, Prefs.DEFAULT_PACKAGE);
                });
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(mp, 0, 10, 0, 0);
        c.addView(manualOpenBtn, mp);
    }

    private void buildLogCard(LinearLayout root) {
        LinearLayout c = card(root, "运行日志（含每一步动作记录）", null);
        Button clearBtn = makeBtn("清空日志", COLOR_CARD_ALT, COLOR_SUB, v -> {
            LogStore.clear(this);
            logView.setText(LogStore.get(this));
        });
        c.addView(clearBtn);

        logView = tv(LogStore.get(this), 11.5f, Color.parseColor("#D9CFE0"), false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setBackground(bg(COLOR_CARD_ALT, 12));
        logView.setPadding(dp(12), dp(12), dp(12), dp(12));
        logView.setTextIsSelectable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(lp, 0, 10, 0, 0);
        c.addView(logView, lp);
    }

    private void buildHelpEntry(LinearLayout root) {
        Button helpBtn = makeBtn("查看「用前先看」使用说明与排错指南", Color.WHITE, COLOR_PINK_DARK, v -> showHelp());
        helpBtn.setBackground(strokeBg(Color.WHITE, COLOR_PINK, 12));
        root.addView(helpBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void loadInputsFromPrefs() {
        slotList = Prefs.getScheduleSlots(this);
        editKeywords.setText(Prefs.getKeywordsRaw(this));
        editTimeout.setText(String.valueOf(Prefs.getTimeoutSec(this)));
        switchAutoHome.setChecked(Prefs.isAutoHomeTab(this));
        if (switchAutoScreenOffDone != null) switchAutoScreenOffDone.setChecked(Prefs.isAutoScreenOffOnDone(this));
        editPreSteps.setText(Prefs.getPreSteps(this));
        editPostSteps.setText(Prefs.getPostSteps(this));
        if (workdayOnlyBox != null) {
            boolean[] wd = Prefs.getWeekDays(this);
            for (int i = 0; i < 7; i++) {
                if (weekCheckBoxes[i] != null) weekCheckBoxes[i].setChecked(wd[i]);
            }
            workdayOnlyBox.setChecked(Prefs.isWorkdayOnly(this));
            updateDayFilterUi();
        }
        bypassMandatoryCheck = true;
        switchEnabled.setChecked(Prefs.isEnabled(this));
        bypassMandatoryCheck = false;
        updateStayAwakeUi();
    }

    private void saveSettings(boolean enableFlag) {
        String pkg = Prefs.DEFAULT_PACKAGE;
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
                .putString(Prefs.KEY_PACKAGE, pkg)
                .putString(Prefs.KEY_KEYWORDS, kws)
                .putInt(Prefs.KEY_TIMEOUT, timeout)
                .putBoolean(Prefs.KEY_AUTO_HOME, switchAutoHome.isChecked())
                .putString(Prefs.KEY_PRE_STEPS, editPreSteps.getText().toString())
                .putString(Prefs.KEY_POST_STEPS, editPostSteps.getText().toString())
                .apply();
        Prefs.saveScheduleSlots(this, slotList);
        persistDayFilter();
    }

    private void runTestNow() {
        saveSettings(switchEnabled.isChecked());
        final String pkg = Prefs.DEFAULT_PACKAGE;
        if (!ensureM7aInstalledOrOpenSite()) return;
        if (RunForegroundService.isRunning()) {
            toast("上一次执行还在进行中（可能在等待后续步骤），请稍候或看通知栏状态");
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

    private void runScreenOffTestNow() {
        saveSettings(switchEnabled.isChecked());
        String pkg = Prefs.DEFAULT_PACKAGE;
        if (!ensureM7aInstalledOrOpenSite()) return;
        if (RunForegroundService.isRunning()) {
            toast("上一次执行还在进行中，请稍候再试");
            return;
        }
        if (Build.VERSION.SDK_INT < 28 || AutoClickService.instance == null) {
            new AlertDialog.Builder(this)
                    .setTitle("无法执行关屏测试（无障碍未连接）")
                    .setMessage(Build.VERSION.SDK_INT < 28
                            ? "自动关屏需要 Android 9.0（API 28）及以上系统。"
                            : "熄屏测试需要先通过无障碍服务发送「关屏」指令，而当前无障碍服务尚未连接到系统。\n\n请先在权限自检里开启无障碍；若显示「已开启但未连接」，点「处理」按指引开启受限设置后重试。")
                    .setPositiveButton("去无障碍设置", (d, w) -> {
                        try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                        catch (Throwable ignored) {}
                    })
                    .setNegativeButton("取消", null)
                    .show();
            return;
        }
        startRunServiceNow(true);
    }

    private void startRunServiceNow() {
        startRunServiceNow(false);
    }

    private void startRunServiceNow(boolean screenOffTest) {
        try {
            Intent svc = new Intent(this, RunForegroundService.class)
                    .setAction(RunForegroundService.ACTION_RUN)
                    .putExtra(RunForegroundService.EXTRA_MANUAL, true)
                    .putExtra(RunForegroundService.EXTRA_SCREEN_OFF_TEST, screenOffTest);
            startForegroundService(svc);
            if (screenOffTest) {
                toast("已开始熄屏唤醒测试：屏幕即将关闭，3 秒后自动点亮！");
            } else {
                toast("已开始测试！请观察屏幕与通知，日志会逐步记录每一步动作");
            }
            refreshHandler.postDelayed(this::refreshStatusOnly, 3000L);
        } catch (Throwable t) {
            toast("启动失败：" + t.getMessage());
        }
    }

    private void refreshAll() {
        if (switchEnabled != null && switchEnabled.isChecked() != Prefs.isEnabled(this)) {
            bypassMandatoryCheck = true;
            switchEnabled.setChecked(Prefs.isEnabled(this));
            bypassMandatoryCheck = false;
        }
        rebuildSlotsList();
        refreshStatusOnly();
        rebuildPermissions();
        if (logView != null) logView.setText(LogStore.get(this));
        updateDayFilterUi();
        updateHolidayOnlineStatus();
    }

    private void refreshStatusOnly() {
        if (nextRunView != null) {
            int activeCount = 0;
            for (Prefs.ScheduleSlot s : slotList) if (s.enabled) activeCount++;
            if (Prefs.isEnabled(this)) {
                long next = Prefs.sp(this).getLong(Prefs.KEY_NEXT_TRIGGER, Prefs.computeNextTrigger(this));
                boolean clockMode = Prefs.sp(this).getBoolean(Prefs.KEY_ALARM_CLOCK_MODE, false);
                String extra = clockMode ? "（系统闹钟模式）" : "";
                if (next > 0) {
                    String dayRule = Prefs.dayFilterSummary(this);
                    String ruleTag = "每天".equals(dayRule) ? "" : "（" + dayRule + "）";
                    nextRunView.setText("下次执行：" + Prefs.formatDateTime(next) + ruleTag
                            + "（共 " + activeCount + " 个时间点已启用）" + extra);
                } else if (!Prefs.hasAnyDayRuleSelected(this)) {
                    nextRunView.setText("总开关已开，但未勾选任何星期且未开启工作日，定时不会触发");
                } else {
                    nextRunView.setText("总开关已开，但下方没有启用的时间点（请打开时间点右侧开关）");
                }
            } else {
                nextRunView.setText("定时总开关当前未开启 · 已配置 " + slotList.size() + " 个时间点");
            }
        }
        if (pkgStatusView != null) {
            boolean installed = RunForegroundService.isTargetInstalled(this, Prefs.DEFAULT_PACKAGE);
            pkgStatusView.setText(installed ? "✓ 已检测到三月七小助手（top.m7a）" : "⚠ 未检测到三月七小助手，将自动打开官网安装");
            pkgStatusView.setTextColor(installed ? COLOR_GREEN : COLOR_RED);
        }
        updateStayAwakeUi();
    }

    private void exportToFile() {
        try {
            saveSettings(switchEnabled.isChecked());
            AlarmScheduler.schedule(this);
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "崩铁住校生救星规则.json");
            startActivityForResult(i, REQ_EXPORT_FILE);
        } catch (Throwable t) {
            toast("当前系统没有可用的文件管理器，建议改用「复制规则到剪贴板」");
        }
    }

    private void importFromFile() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_IMPORT_FILE);
        } catch (Throwable t) {
            toast("无法打开系统文件选择器，建议用「从剪贴板导入规则」");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_EXPORT_FILE) {
            try (OutputStream os = getContentResolver().openOutputStream(uri, "wt")) {
                if (os == null) throw new IllegalStateException("无法写入所选位置");
                os.write(ConfigCodec.toJson(this).getBytes(StandardCharsets.UTF_8));
                os.flush();
                toast("规则已导出为 JSON 文件，可以直接发给别人使用");
            } catch (Throwable t) {
                toast("导出失败：" + t.getMessage());
            }
        } else if (requestCode == REQ_IMPORT_FILE) {
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) throw new IllegalStateException("无法读取所选文件");
                String text = readStreamUtf8(is, 512 * 1024);
                ConfigCodec.applyJson(this, text);
                afterImportSuccess();
            } catch (Throwable t) {
                new AlertDialog.Builder(this)
                        .setTitle("导入失败，原设置未被修改")
                        .setMessage(String.valueOf(t.getMessage()))
                        .setPositiveButton("知道了", null)
                        .show();
            }
        } else if (requestCode == REQ_HOLIDAY_FILE) {
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) throw new IllegalStateException("无法读取所选文件");
                String text = readStreamUtf8(is, 2 * 1024 * 1024);
                int n = HolidayCalendar.importHolidayJson(this, text);
                refreshAll();
                rebuildSlotsList();
                toast("成功导入 " + n + " 条节假日/调休记录，闹钟已重排");
            } catch (Throwable t) {
                new AlertDialog.Builder(this)
                        .setTitle("节假日 JSON 导入失败，未修改原数据")
                        .setMessage(String.valueOf(t.getMessage())
                                + "\n\n提示：支持开源 holiday-cn 格式，即包含 days 数组（每项含 date、isOffDay、name）的 JSON 文件。")
                        .setPositiveButton("知道了", null)
                        .show();
            }
        }
    }

    private String readStreamUtf8(InputStream is, int maxBytes) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] tmp = new byte[4096];
        int n;
        int total = 0;
        while ((n = is.read(tmp)) != -1) {
            total += n;
            if (total > maxBytes) throw new IllegalArgumentException("文件过大，不像规则配置文件");
            buf.write(tmp, 0, n);
        }
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private void afterImportSuccess() {
        loadInputsFromPrefs();
        refreshAll();
        long next = Prefs.computeNextTrigger(this);
        toast("规则导入成功并已应用！下次执行：" + Prefs.formatDateTime(next));
    }

    private void copyRulesToClipboard() {
        try {
            saveSettings(switchEnabled.isChecked());
            AlarmScheduler.schedule(this);
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) throw new IllegalStateException("系统剪贴板不可用");
            cm.setPrimaryClip(ClipData.newPlainText("崩铁住校生救星规则", ConfigCodec.toJson(this)));
            toast("已复制规则 JSON 到剪贴板！直接粘贴到 QQ/微信发给好友即可");
        } catch (Throwable t) {
            toast("复制失败：" + t.getMessage());
        }
    }

    private void pasteRulesFromClipboard() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = cm != null ? cm.getPrimaryClip() : null;
            if (clip == null || clip.getItemCount() == 0) {
                toast("剪贴板是空的，请先复制好友发来的规则 JSON 文本");
                return;
            }
            CharSequence text = clip.getItemAt(0).coerceToText(this);
            ConfigCodec.applyJson(this, text == null ? "" : text.toString());
            afterImportSuccess();
        } catch (Throwable t) {
            new AlertDialog.Builder(this)
                    .setTitle("剪贴板内容不是有效的规则，原设置未改动")
                    .setMessage(String.valueOf(t.getMessage()) + "\n\n提示：请让对方在 App 里点「复制规则到剪贴板」后，完整复制整段 { ... } 内容发给你。")
                    .setPositiveButton("知道了", null)
                    .show();
        }
    }

    private String[] detectBrandInfo() {
        String s = (Build.BRAND + " " + Build.MANUFACTURER).toLowerCase(Locale.ROOT);
        if (s.contains("xiaomi") || s.contains("redmi") || s.contains("poco")) {
            return new String[]{"xiaomi", "小米 / Redmi"};
        }
        if (s.contains("oppo") || s.contains("oneplus") || s.contains("realme") || s.contains("oplus")) {
            return new String[]{"oppo", "OPPO / 一加 / 真我"};
        }
        if (s.contains("vivo") || s.contains("iqoo")) {
            return new String[]{"vivo", "vivo / iQOO"};
        }
        if (s.contains("huawei") || s.contains("honor")) {
            return new String[]{"huawei", s.contains("honor") ? "荣耀 (HONOR)" : "华为 (HUAWEI)"};
        }
        if (s.contains("samsung")) {
            return new String[]{"samsung", "三星 (Samsung)"};
        }
        if (s.contains("meizu")) {
            return new String[]{"meizu", "魅族 (MEIZU)"};
        }
        return new String[]{"other", Build.MANUFACTURER + "（通用安卓）"};
    }

    private void showOemGuideDialog() {
        String[] info = detectBrandInfo();
        String key = info[0];
        String label = info[1];
        String body;
        switch (key) {
            case "xiaomi":
                body = "1. 开启「自启动」权限。\n" +
                        "2. 省电策略设为「无限制」（省电与电池 / 应用智能省电中把本应用设为无限制）。\n" +
                        "3. 进入「应用详情 → 权限管理 → 其他权限」，把「后台弹出界面」设为「允许」（最关键，不开这项息屏后可能弹不出小助手！）。\n" +
                        "4. 建议在最近任务里长按本应用卡片点击小锁加锁，防止一键清理杀掉后台。";
                break;
            case "oppo":
                body = "1. 开启「自启动」权限与「关联启动」。\n" +
                        "2. 电池耗电管理：本应用设为「允许后台活动 / 允许后台运行」，不要开启「智能省电限制」。\n" +
                        "3. 权限管理中允许「后台弹出界面 / 悬浮窗」，避免系统拦截小助手弹出。\n" +
                        "4. 若手机夜间频繁杀后台，可在电池设置中关闭「睡眠待机优化」。";
                break;
            case "vivo":
                body = "1. 开启「自启动」权限。\n" +
                        "2. 电池 → 后台耗电管理（后台高耗电）：把本应用设为「允许后台高耗电 / 允许后台运行」。\n" +
                        "3. 权限设置中允许「后台弹出界面」权限（系统拦截弹窗时请选择始终允许）。\n" +
                        "4. 最近任务界面下拉本应用卡片加锁，避免被后台清理。";
                break;
            case "huawei":
                body = "1. 在「应用启动管理」中找到本应用，关闭「自动管理」，切换为「手动管理」。\n" +
                        "2. 手动管理下把三项全部勾选开启：「允许自启动」「允许关联启动」「允许后台活动」。\n" +
                        "3. 电池设置中允许本应用「后台高耗电」或设为「不受限制」，防止熄屏休眠断网。";
                break;
            case "samsung":
                body = "1. 电池 → 后台使用限制：将本应用加入「从不自动休眠的应用」。\n" +
                        "2. 电池用量模式设为「不受限制」。\n" +
                        "3. 智能管理器 → 自动运行应用程序中，允许本应用自启动。";
                break;
            case "meizu":
                body = "1. 开启「自启动」权限。\n" +
                        "2. 后台省电策略选择「无限制」或「允许后台运行」。\n" +
                        "3. 权限管理中允许「后台弹出界面」权限。";
                break;
            default:
                body = "请为本应用开启以下权限（通常在系统「设置 → 应用 → 崩铁住校生救星」中）：\n" +
                        "1. 自启动权限：允许应用开机自启动与被闹钟唤醒。\n" +
                        "2. 电池优化：将本应用电池策略设为「无限制 / 不受限制」。\n" +
                        "3. 后台弹出界面：允许从后台弹出其他应用的界面。\n" +
                        "4. 在最近任务中加锁本应用卡片，避免被一键清理。";
                break;
        }
        String msg = "当前识别到您的手机品牌为：【" + label + "】\n\n" +
                "为什么必须设置：国产安卓系统会严格限制应用自启动、后台运行和后台弹出界面。不设置好，手机熄屏后可能出现闹钟不触发、小助手被系统拦截打不开、点完被立刻清理等情况。\n\n" +
                "【针对您手机需要开启的项目】\n" + body + "\n\n" +
                "点击下方「我知道了」会自动跳转到您该品牌手机对应的自启动/后台设置页面。";

        new AlertDialog.Builder(this)
                .setTitle("自启动与后台运行说明（" + label + "）")
                .setMessage(msg)
                .setPositiveButton("我知道了", (d, w) -> openOemBackgroundSettings(key))
                .setNegativeButton("暂不设置", null)
                .show();
    }

    private void openOemBackgroundSettings(String brandKey) {
        List<String[]> list = new ArrayList<>();
        List<String[]> mi = Arrays.asList(
                new String[]{"com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"},
                new String[]{"com.miui.securitycenter", "com.miui.appmanager.ApplicationsDetailsActivity"});
        List<String[]> op = Arrays.asList(
                new String[]{"com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"},
                new String[]{"com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"},
                new String[]{"com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity"},
                new String[]{"com.coloros.safecenter", "com.coloros.safecenter.permission.startup.FakeActivity"});
        List<String[]> vi = Arrays.asList(
                new String[]{"com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"},
                new String[]{"com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"},
                new String[]{"com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.SoftPermissionDetailActivity"});
        List<String[]> hw = Arrays.asList(
                new String[]{"com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
                new String[]{"com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"},
                new String[]{"com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"});
        List<String[]> sa = Collections.singletonList(
                new String[]{"com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"});

        switch (brandKey) {
            case "xiaomi": list.addAll(mi); break;
            case "oppo": list.addAll(op); break;
            case "vivo": list.addAll(vi); break;
            case "huawei": list.addAll(hw); break;
            case "samsung": list.addAll(sa); break;
            default: break;
        }
        // 其余品牌的候选页也放在后面兜底尝试
        list.addAll(mi); list.addAll(op); list.addAll(vi); list.addAll(hw); list.addAll(sa);

        for (String[] c : list) {
            try {
                Intent i = new Intent();
                i.setComponent(new ComponentName(c[0], c[1]));
                i.putExtra("packageName", getPackageName());
                if (i.resolveActivity(getPackageManager()) != null) {
                    startActivity(i);
                    toast("已跳转到自启动/后台设置页，请按刚才的说明为本应用开启权限");
                    return;
                }
            } catch (Throwable ignored) {}
        }
        // 找不到专用页时，跳转系统电池优化白名单列表或本应用详情页
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            toast("未找到专用自启动页，已打开电池优化设置，请将本应用设为「不优化 / 无限制」");
            return;
        } catch (Throwable ignored) {}
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
            toast("已进入本应用系统设置，请允许自启动、后台活动及「后台弹出界面」权限");
        } catch (Throwable t) {
            toast("跳转失败，请手动到系统设置搜索「自启动管理」并为本应用开启权限");
        }
    }

    private void showAccessibilityNotConnectedDialog() {
        String msg = "系统设置里虽然写了已开启，但无障碍服务并没有真正连接到系统。\n\n" +
                "在 Android 13 / 14 / 15 / 16 上，通过安装包（非手机自带应用商店）侧载安装的 App 默认会被「受限设置」（Restricted Settings）拦截，导致无障碍开关失效。\n\n" +
                "【解决办法】\n" +
                "1. 点下方「去无障碍设置」：先把「崩铁住校生救星自动点击」的开关关闭，再重新开启一次。\n" +
                "2. 如果系统弹出「已因受限设置而停用」或开关打不开：点下方「打开应用详情」进入系统应用详情页，点页面右上角的三个点菜单（⋮），选择「允许受限设置 / 允许限制设置」，然后再回到无障碍设置重开一次开关。\n" +
                "3. 操作完回到本应用，看「无障碍自动点击服务」变成绿点「已连接系统」即可。";
        new AlertDialog.Builder(this)
                .setTitle("无障碍已授权但未连接系统")
                .setMessage(msg)
                .setPositiveButton("去无障碍设置", (d, w) -> {
                    try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                    catch (Throwable t) { toast("请手动到系统设置搜索「无障碍」"); }
                })
                .setNegativeButton("打开应用详情", (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName())));
                    } catch (Throwable t) { toast("无法打开应用详情页：" + t.getMessage()); }
                })
                .show();
    }

    private void showHelp() {
        if (noticeDialog != null && noticeDialog.isShowing()) return;

        String msg =
                "【基础使用步骤】\n" +
                "1. 先手动打开「三月七小助手」，完成授权/登录，选好「首页任务」，确认底部大按钮显示「开始日常」或「开始每日实训」。\n\n" +
                "2. 把「运行所需权限自检」里的红点项开启（无障碍、悬浮窗、电池优化白名单等），国产机还要允许自启动和「后台弹出界面」。\n\n" +
                "3. 打开「启用定时总开关」，添加或修改时间点（右侧开关可单独控制每个点），再点「保存所有设置」。\n\n" +
                "4. 点「立即测试一次」验证完整流程（含自定义前后步骤）。\n\n" +
                "【常亮等待（防自动锁屏）】\n" +
                "手机久放 1～2 小时无操作会自动锁屏（「可信地点免密」也会失效）。「自动 OLED 护屏」默认开启、全机型通用：只要打开定时总开关，就会在下次定时前按设定提前量（默认 60 分钟，可改 30/60/90/120）自动进入护屏，不需要手动开关；也可在「首页」最下方手动立即开启一次。刚开始会先全屏提示「长按屏幕 5 秒即可退出」约 6 秒，随后自动隐藏顶部状态栏与底部导航条（含全面屏小白条）并铺满到挖孔区域，以最低亮度保持常亮，一直等到下一次定时任务到点开始执行后自动退出并恢复正常亮度。内置「纯黑屏（最防烧屏）」与「极暗迷你时钟」两种护屏样式，随机换位、淡入淡出 + 慢速呼吸，连状态栏和小白条都不会常亮，专为 OLED 防烧屏设计。长按屏幕约 5 秒（底部有进度条）、点通知栏「退出常亮等待」或关闭开关可随时退出，本次退出后当前周期不会再自动重开，下一次定时周期自动恢复；按电源键熄屏会自动退出。自动护屏需要在权限自检里授「悬浮窗权限」，并建议开启自启动、电池无限制，保证后台闹钟能准时唤醒护屏。\n\n" +
                "【动作步骤指令速查】\n" +
                "• 亮屏：点亮屏幕\n" +
                "• 回桌面：按 Home 键返回桌面\n" +
                "• 返回：按返回键\n" +
                "• 等待 秒数：如「等待 3」等待 3 秒\n" +
                "• 打开应用 包名：打开指定包名应用（不写包名默认开小助手）\n" +
                "• 点击文字 内容：仅后置步骤可用，自动重试 8 秒点击该文字控件\n" +
                "• 关屏：仅后置步骤可用，锁屏关屏省电（需安卓 9+ 且无障碍已连接）";

        String warnMsg =
                "【重要提醒】\n" +
                "• 网页版模式限制：小助手「网页版」运行中切后台或锁屏会暂停！所以网页版请勿用「回桌面 / 关屏」后续步骤，保持留空。关屏省电模板只适合 Shizuku/Root「后台虚拟屏」模式。\n\n" +
                "• 锁屏密码：密码锁屏可能挡住点击，建议定时时段无密码滑动解锁。\n\n" +
                "• 防误停：主按钮匹配绝不会点「停止」；后置「点击文字」是你自己写的指令，请只写「确认」「确定」这类安全词。\n\n" +
                "• 导入规则：支持 JSON 文件和剪贴板两种方式。坏文件会先被拦截，不会覆盖你现有配置。\n\n" +
                "• 隐私说明：仅在联网更新放假调休表时下载公开的节假日 JSON，不上传任何配置、日志或个人数据。";

        final Dialog d = new Dialog(this);
        noticeDialog = d;

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackgroundColor(COLOR_BG);
        final int padL = dp(20), padT = dp(20), padR = dp(20), padB = dp(16);
        container.setPadding(padL, padT, padR, padB);
        container.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(padL, padT + insets.getSystemWindowInsetTop(),
                    padR, padB + insets.getSystemWindowInsetBottom());
            return insets;
        });

        // 顶部标题区
        container.addView(tv("用前先看", 24, COLOR_PINK_DARK, true));
        TextView sub = tv("崩铁住校生救星 · 使用说明与排错指南（首次使用请仔细阅读）", 12.5f, COLOR_SUB, false);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(subLp, 0, 4, 0, 12);
        sub.setLayoutParams(subLp);
        container.addView(sub);

        // 中部可滚动正文（占满剩余空间）
        ScrollView sv = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setBackground(bg(Color.WHITE, 18));
        body.setPadding(dp(16), dp(16), dp(16), dp(16));

        TextView mainTv = tv(msg, 14, COLOR_TEXT, false);
        mainTv.setTextIsSelectable(true);
        mainTv.setLineSpacing(dp(3), 1.12f);
        body.addView(mainTv);

        TextView warnTv = tv(warnMsg, 13.5f, COLOR_PINK_DARK, false);
        warnTv.setTextIsSelectable(true);
        warnTv.setBackground(bg(COLOR_PINK_LIGHT, 12));
        warnTv.setPadding(dp(12), dp(12), dp(12), dp(12));
        warnTv.setLineSpacing(dp(2), 1.1f);
        LinearLayout.LayoutParams warnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(warnLp, 0, 14, 0, 0);
        warnTv.setLayoutParams(warnLp);
        body.addView(warnTv);

        sv.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        margin(svLp, 0, 0, 0, 8);
        sv.setLayoutParams(svLp);
        container.addView(sv);

        // 底部固定区：勾选框 + 关闭按钮（无需滚动即可勾选）
        CheckBox cb = new CheckBox(this);
        cb.setText("以后不再弹出此窗口");
        cb.setTextSize(15);
        cb.setTextColor(COLOR_TEXT);
        cb.setChecked(Prefs.sp(this).getBoolean(Prefs.KEY_SKIP_START_NOTICE, false));
        cb.setOnCheckedChangeListener((buttonView, isChecked) ->
                Prefs.sp(MainActivity.this).edit()
                        .putBoolean(Prefs.KEY_SKIP_START_NOTICE, isChecked)
                        .apply());
        container.addView(cb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button okBtn = makeBtn("我知道了", COLOR_PINK, Color.WHITE, v -> d.dismiss());
        okBtn.setTextSize(15.5f);
        LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        margin(okLp, 0, 6, 0, 0);
        okBtn.setLayoutParams(okLp);
        container.addView(okBtn);

        d.setContentView(container);
        d.setCancelable(true);
        d.setCanceledOnTouchOutside(false);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(COLOR_BG));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        d.show();
        if (d.getWindow() != null) {
            d.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
