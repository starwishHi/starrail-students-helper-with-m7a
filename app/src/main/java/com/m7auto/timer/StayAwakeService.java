package com.m7auto.timer;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 常亮等待（防自动锁屏 · 护屏）：
 *  - 手动开启后，用全屏悬浮层（FLAG_KEEP_SCREEN_ON）+ 屏幕 WakeLock 让手机在等待下一次定时任务期间不熄屏、不自动锁定；
 *  - 真正全屏：进入时隐藏顶部状态栏与底部导航栏（含全面屏小白条 / 手势条），并延展到刘海挖孔区域，
 *    避免状态栏图标与小白条长期常亮造成 OLED 烧屏；开始时先全屏提示「长按屏幕 5 秒即可退出」，随后才进入极暗护屏模式；
 *  - 屏幕亮度固定为最低档（窗口级 screenBrightness，不改系统亮度设置），轻点屏幕可临时提亮 15 秒查看信息；
 *  - 烧屏（OLED 残影）防护：
 *      纯黑屏样式（默认）：全屏纯黑，OLED 黑像素不发光；每分钟只在随机位置极暗地显示约 8 秒倒计时提示，其余时间全黑；
 *      极暗迷你时钟样式：极暗小字显示时间与倒计时，每 55～80 秒换一个格子并慢速「呼吸」淡入淡出 + 位置漂移；
 *  - 退出方式：长按屏幕约 5 秒（底部有进度条）/ 通知栏「退出常亮等待」/ 设置里关闭开关；按电源键熄屏会自动退出；
 *  - 下一次定时任务开始执行（RunForegroundService 启动）时自动退出并恢复亮度，交给任务流程与「任务完成后自动息屏」接管。
 */
public class StayAwakeService extends Service {
    public static final String ACTION_START = "com.m7auto.timer.stay.START";
    public static final String ACTION_STOP = "com.m7auto.timer.stay.STOP";
    public static final String EXTRA_REASON = "reason";

    /** 极暗（默认等待）亮度：窗口 screenBrightness 取值范围 0～1，这里取最低档附近的极暗值 */
    public static final float BRIGHT_DIM = 0.012f;
    /** 极暗迷你时钟样式亮度（稍高一点点，仍极暗） */
    public static final float BRIGHT_CLOCK = 0.016f;
    /** 轻点/按住屏幕时的临时查看亮度（15 秒后自动回落） */
    public static final float BRIGHT_TOUCH = 0.045f;
    /** 刚进入时的全屏提示亮度（仅几秒，提示长按退出方式；按住时略提高） */
    public static final float BRIGHT_INTRO = 0.10f;
    /** 全屏提示阶段按住屏幕时的亮度 */
    public static final float BRIGHT_INTRO_TOUCH = 0.13f;

    private static volatile StayAwakeService instance;
    private static volatile boolean running = false;

    public static boolean isRunning() {
        return running && instance != null;
    }

    private WindowManager windowManager;
    private AwakeView overlayView;
    private WindowManager.LayoutParams overlayLp;
    private PowerManager.WakeLock cpuLock;
    private PowerManager.WakeLock screenLock;
    private BroadcastReceiver screenReceiver;
    private boolean registeredScreenReceiver = false;
    private boolean ended = false;
    private String lastStartReason = "开启常亮等待";

    // ------------------------------------------------------------------ 静态入口

    /** 从界面开启常亮等待（必须在可见 Activity 中调用）。 */
    public static void start(Context c) {
        start(c, "手动开启常亮等待");
    }

    /** 开启常亮等待并记录原因（自动 OLED 护屏也会调用）。 */
    public static void start(Context c, String reason) {
        try {
            Prefs.setStayAwakeOn(c, true);
            Intent i = new Intent(c, StayAwakeService.class).setAction(ACTION_START)
                    .putExtra(EXTRA_REASON, reason == null ? "开启常亮等待" : reason);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable t) {
            Prefs.setStayAwakeOn(c, false);
            LogStore.add(c, "启动常亮等待失败：" + t.getMessage());
        }
    }

    /** 从界面/同进程停止常亮等待（不需要启动新服务）。 */
    public static void stop(Context c, String reason) {
        StayAwakeService inst = instance;
        if (inst != null) {
            inst.finish(reason == null ? "已退出常亮等待" : reason, true);
            return;
        }
        try {
            if (c != null) c.stopService(new Intent(c, StayAwakeService.class));
        } catch (Throwable ignored) {}
        if (c != null) {
            try { Prefs.setStayAwakeOn(c, false); } catch (Throwable ignored) {}
        }
    }

    /**
     * 同进程内尽力结束正在运行的常亮等待（定时到点 / 任务开始 / 关闭定时总开关时调用）。
     * 不启动任何服务，可在后台广播中安全调用。
     */
    public static void terminateIfRunning(Context c, String reason) {
        StayAwakeService inst = instance;
        if (inst != null) {
            inst.finish(reason == null ? "已结束常亮等待" : reason);
        } else if (c != null) {
            try { Prefs.setStayAwakeOn(c, false); } catch (Throwable ignored) {}
        }
    }

    /** 屏幕样式改变后通知正在运行的服务立即刷新。 */
    public static void notifyStyleChanged(Context c) {
        StayAwakeService inst = instance;
        if (inst != null) {
            if (inst.overlayView != null) inst.overlayView.onStyleChanged();
            inst.updateNotification();
        }
    }

    public static String styleDisplayName(Context c) {
        return Prefs.STAY_STYLE_CLOCK.equals(Prefs.getStayAwakeStyle(c))
                ? "极暗迷你时钟" : "纯黑屏";
    }

    public static String formatRemain(long ms) {
        if (ms <= 0L) return "即将开始";
        long mins = (ms + 30_000L) / 60_000L;
        if (mins < 1L) return "不到 1 分钟";
        long h = mins / 60L;
        long m = mins % 60L;
        if (h > 0L) return h + " 小时" + (m > 0L ? " " + m + " 分钟" : "");
        return m + " 分钟";
    }

    // ------------------------------------------------------------------ 生命周期

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : String.valueOf(intent.getAction());

        if (ACTION_STOP.equals(action)) {
            String reason = intent != null ? intent.getStringExtra(EXTRA_REASON) : null;
            finish(reason == null || reason.isEmpty() ? "已退出常亮等待" : reason, true);
            return START_NOT_STICKY;
        }

        String startReason = intent != null ? intent.getStringExtra(EXTRA_REASON) : null;
        if (startReason != null && !startReason.isEmpty()) lastStartReason = startReason;

        if (running) {
            // 已在运行：幂等处理（刷新通知与样式即可）
            if (overlayView != null) overlayView.onStyleChanged();
            updateNotification();
            return START_STICKY;
        }

        boolean resumedBySystem = (intent == null);
        if (resumedBySystem && !Prefs.isStayAwakeOn(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }

        // 必须尽快 startForeground（用 startForegroundService 启动后 5 秒内不调用会被系统判定失败）
        try {
            Notification n = Notifier.buildStayAwake(this, initialNotificationText());
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(Notifier.ID_STAY, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(Notifier.ID_STAY, n);
            }
        } catch (Throwable t) {
            LogStore.add(this, "常亮等待前台服务启动失败：" + t);
            Prefs.setStayAwakeOn(this, false);
            stopSelf();
            return START_NOT_STICKY;
        }

        running = true;
        instance = this;
        ended = false;

        if (!Settings.canDrawOverlays(this)) {
            LogStore.add(this, "常亮等待开启失败：缺少悬浮窗权限（无法铺全屏护屏层）");
            finish("缺少悬浮窗权限，无法开启常亮等待");
            return START_NOT_STICKY;
        }

        try {
            showOverlay(!resumedBySystem);
            acquireLocks();
            registerScreenReceiver();
            Prefs.setStayAwakeOn(this, true);
            LogStore.add(this, "已开启常亮等待（" + styleDisplayName(this) + "，" + lastStartReason + "）：全屏最低亮度常亮，"
                    + "到下次定时任务开始执行后自动退出。下次执行：" + Prefs.formatDateTime(nextTriggerAt()));
            updateNotification();
            return START_STICKY; // 被系统回收后可重建恢复等待
        } catch (Throwable t) {
            LogStore.add(this, "常亮等待开启异常：" + t.getMessage());
            finish("开启异常，已自动退出");
            return START_NOT_STICKY;
        }
    }

    @Override
    public void onDestroy() {
        if (!ended) {
            finish("服务结束");
        }
        super.onDestroy();
    }

    private String initialNotificationText() {
        long next = nextTriggerAt();
        if (next <= 0L) return "正在等待下次定时任务…";
        return "下次 " + Prefs.formatDateTime(next) + " 自动执行（还剩 "
                + formatRemain(next - System.currentTimeMillis()) + "）";
    }

    long nextTriggerAt() {
        long t = 0L;
        try { t = Prefs.sp(this).getLong(Prefs.KEY_NEXT_TRIGGER, 0L); } catch (Throwable ignored) {}
        long now = System.currentTimeMillis();
        if (t <= now) {
            try { t = Prefs.computeNextTrigger(this); } catch (Throwable ignored) {}
        }
        return t;
    }

    // ------------------------------------------------------------------ 悬浮层 / 锁

    private void showOverlay(boolean showIntro) {
        windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        if (windowManager == null) throw new IllegalStateException("WindowManager 不可用");
        overlayView = new AwakeView(this, showIntro);
        // 注意：不加 FLAG_NOT_FOCUSABLE —— 护屏层需要成为焦点窗口才能请求隐藏状态栏/导航栏（沉浸全屏），
        // 按键由 AwakeView 自己吞掉（音量键仍交给系统）。
        overlayLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN
                        | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS,
                PixelFormat.OPAQUE);
        overlayLp.gravity = Gravity.TOP | Gravity.START;
        overlayLp.x = 0;
        overlayLp.y = 0;
        overlayLp.screenBrightness = showIntro ? BRIGHT_INTRO : BRIGHT_DIM;
        overlayLp.setTitle("m7auto-stay-awake");
        // 延展到刘海/挖孔区域，铺满整块屏幕
        if (Build.VERSION.SDK_INT >= 30) {
            overlayLp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            try { overlayLp.setFitInsetsTypes(0); } catch (Throwable ignored) {}
        } else if (Build.VERSION.SDK_INT >= 28) {
            overlayLp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        windowManager.addView(overlayView, overlayLp);
        overlayView.start();
        applyImmersive();
        overlayView.postDelayed(this::applyImmersive, 120L);
    }

    /** 隐藏状态栏 + 导航栏（含底部小白条/手势条），实现真正的沉浸全屏。 */
    @SuppressWarnings("deprecation")
    void applyImmersive() {
        if (overlayView == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController c = overlayView.getWindowInsetsController();
                if (c != null) {
                    c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                }
            } else {
                overlayView.setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
            }
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    private void acquireLocks() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm == null) return;
            cpuLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "m7auto:stay_cpu");
            cpuLock.setReferenceCounted(false);
            cpuLock.acquire();
            screenLock = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                    | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, "m7auto:stay_screen");
            screenLock.setReferenceCounted(false);
            screenLock.acquire();
        } catch (Throwable ignored) {}
    }

    private void releaseLocks() {
        try { if (cpuLock != null && cpuLock.isHeld()) cpuLock.release(); } catch (Throwable ignored) {}
        try { if (screenLock != null && screenLock.isHeld()) screenLock.release(); } catch (Throwable ignored) {}
        cpuLock = null;
        screenLock = null;
    }

    private void registerScreenReceiver() {
        if (screenReceiver != null) return;
        screenReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent != null && Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                    finish("检测到屏幕被按灭（电源键），已自动退出常亮等待", true);
                }
            }
        };
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(screenReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(screenReceiver, f);
            }
            registeredScreenReceiver = true;
        } catch (Throwable t) {
            screenReceiver = null;
            LogStore.add(this, "注册熄屏监听失败：" + t.getMessage());
        }
    }

    /** 窗口级亮度调整（不改系统亮度设置）；overlay 被移除后系统亮度自动恢复。 */
    void applyBrightness(float v) {
        if (overlayLp == null || overlayView == null || windowManager == null) return;
        if (Math.abs(overlayLp.screenBrightness - v) < 0.0008f) return;
        overlayLp.screenBrightness = v;
        try { windowManager.updateViewLayout(overlayView, overlayLp); } catch (Throwable ignored) {}
    }

    void updateNotification() {
        try {
            long next = nextTriggerAt();
            long now = System.currentTimeMillis();
            String text = next > 0L
                    ? "下次 " + Prefs.formatDateTime(next) + " 自动执行（还剩 " + formatRemain(next - now) + "）"
                    : "正在等待下次定时任务…";
            Notifier.updateStayAwake(this, text);
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ 结束

    /** 结束常亮等待：移除护屏层、释放锁、恢复亮度、清状态、写日志。幂等，需在主线程调用。 */
    void finish(String reason) {
        finish(reason, false);
    }

    /** 结束常亮等待；userExit=true 表示用户主动退出，本周期内不再自动重开（到下次触发时间变化后恢复）。 */
    void finish(String reason, boolean userExit) {
        if (ended) return;
        ended = true;
        boolean wasRunning = running;
        running = false;
        instance = null;
        try {
            if (overlayView != null) {
                overlayView.stopTick();
            }
        } catch (Throwable ignored) {}
        try {
            if (registeredScreenReceiver && screenReceiver != null) {
                unregisterReceiver(screenReceiver);
            }
        } catch (Throwable ignored) {}
        registeredScreenReceiver = false;
        screenReceiver = null;
        try {
            if (overlayView != null && windowManager != null) {
                windowManager.removeViewImmediate(overlayView);
            }
        } catch (Throwable ignored) {}
        overlayView = null;
        overlayLp = null;
        releaseLocks();
        try { Prefs.setStayAwakeOn(this, false); } catch (Throwable ignored) {}
        if (userExit) {
            try {
                long next = nextTriggerAt();
                if (next > System.currentTimeMillis()) Prefs.setOledGuardSuppressNext(this, next);
            } catch (Throwable ignored) {}
        }
        try { Notifier.cancelStayAwake(this); } catch (Throwable ignored) {}
        if (wasRunning) {
            try { LogStore.add(this, "常亮等待已结束：" + reason); } catch (Throwable ignored) {}
        }
        try { stopForeground(true); } catch (Throwable ignored) {}
        try { stopSelf(); } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ 全屏护屏层

    /**
     * 全屏护屏层：自己绘制，不依赖任何资源。
     * 全屏沉浸（隐藏状态栏/导航栏）纯黑背景 + 极暗文字；进入先全屏提示「长按 5 秒退出」；
     * 周期性随机换位 + 淡入淡出；长按 5 秒退出，轻点提亮查看 15 秒。
     */
    static class AwakeView extends View {
        private static final long HOLD_EXIT_MS = 5000L;
        private static final long INTRO_MS = 6000L;
        private static final long INTRO_FADE_MS = 500L;
        private static final long BLACK_SHOW_MS = 8000L;
        private static final long TOUCH_BRIGHT_MS = 15000L;
        private static final long PERIOD_MIN_MS = 55000L;
        private static final long PERIOD_EXTRA_MS = 25000L;

        private final StayAwakeService svc;
        private final Handler ticker = new Handler(Looper.getMainLooper());
        private final Paint mainPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint barBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.getDefault());

        private boolean clockStyle;
        private long periodStart = 0L;
        private long periodEnd = 0L;
        private long showUntil = 0L;
        private long brightUntil = 0L;
        private long lastNotifAt = 0L;
        private boolean touching = false;
        private boolean ending = false;
        private long downAt = 0L;
        private int slot = -1;
        private float anchorX = 0.5f;
        private float anchorY = 0.5f;
        private float jitterX = 0f;
        private float jitterY = 0f;
        private boolean ticking = false;
        private long introUntil = 0L;
        private boolean inIntro = false;
        private long keyguardSince = 0L;

        private final Runnable tickRunnable = new Runnable() {
            @Override
            public void run() {
                if (!ticking) return;
                step();
                invalidate();
                if (ticking) ticker.postDelayed(this, 500L);
            }
        };

        AwakeView(StayAwakeService svc, boolean showIntro) {
            super(svc);
            this.svc = svc;
            setBackgroundColor(Color.BLACK);
            // 成为焦点视图以接收按键（返回键等被吞掉，避免误操作下层应用）
            setFocusable(true);
            setFocusableInTouchMode(true);
            setOnKeyListener((v, keyCode, event) -> {
                if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) return false;
                return true;
            });
            if (showIntro) {
                introUntil = System.currentTimeMillis() + INTRO_MS;
                inIntro = true;
            }
            Typeface tf = Typeface.create("sans-serif-light", Typeface.NORMAL);
            mainPaint.setTypeface(tf);
            mainPaint.setTextAlign(Paint.Align.CENTER);
            subPaint.setTypeface(tf);
            subPaint.setTextAlign(Paint.Align.CENTER);
            barBgPaint.setColor(Color.argb(70, 255, 255, 255));
            barPaint.setColor(Color.argb(190, 190, 198, 255));
            clockStyle = Prefs.STAY_STYLE_CLOCK.equals(Prefs.getStayAwakeStyle(svc));
        }

        void start() {
            if (ticking) return;
            ticking = true;
            requestFocus();
            ticker.post(tickRunnable);
        }

        void stopTick() {
            ticking = false;
            ticker.removeCallbacks(tickRunnable);
        }

        void onStyleChanged() {
            clockStyle = Prefs.STAY_STYLE_CLOCK.equals(Prefs.getStayAwakeStyle(svc));
            // 立刻开始一个新周期，避免沿用上一种样式的位置/显示窗口
            periodEnd = 0L;
            invalidate();
        }

        private void step() {
            long now = System.currentTimeMillis();
            // 自动开启时若手机已经锁屏：护屏层显示在锁屏下层，不能强制锁屏界面长时间常亮（耗电 + 烧屏）
            try {
                KeyguardManager km = (KeyguardManager) svc.getSystemService(Context.KEYGUARD_SERVICE);
                boolean locked = km != null && km.isKeyguardLocked();
                if (locked) {
                    if (keyguardSince == 0L) keyguardSince = now;
                    if (now - keyguardSince > 60_000L) {
                        svc.finish("屏幕处于锁屏状态超过 1 分钟，护屏层无法显示，已自动结束本次护屏（不影响原定定时任务）");
                        return;
                    }
                } else {
                    keyguardSince = 0L;
                }
            } catch (Throwable ignored) {}
            // 状态栏/导航栏（小白条）被系统或用户临时唤出时，立刻重新隐藏
            if (!barsHidden()) svc.applyImmersive();
            if (inIntro && now >= introUntil) {
                inIntro = false;
                newPeriod(now);
            }
            if (periodEnd == 0L || now >= periodEnd) {
                newPeriod(now);
            }
            if (touching && now - downAt >= HOLD_EXIT_MS) {
                touching = false;
                if (!ending) {
                    ending = true;
                    svc.finish("长按屏幕约 5 秒，已退出常亮等待", true);
                }
                return;
            }
            float target;
            if (inIntro) {
                target = touching ? BRIGHT_INTRO_TOUCH : BRIGHT_INTRO;
            } else {
                boolean bright = touching || now < brightUntil;
                target = bright ? BRIGHT_TOUCH : (clockStyle ? BRIGHT_CLOCK : BRIGHT_DIM);
            }
            svc.applyBrightness(target);
            if (now - lastNotifAt >= 30000L) {
                lastNotifAt = now;
                svc.updateNotification();
            }
        }

        /** 状态栏或导航栏是否仍可见（可见就需要重新隐藏）。 */
        @SuppressWarnings("deprecation")
        private boolean barsHidden() {
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsets wi = getRootWindowInsets();
                if (wi == null) return true;
                return !wi.isVisible(WindowInsets.Type.statusBars())
                        && !wi.isVisible(WindowInsets.Type.navigationBars());
            }
            int v = getSystemUiVisibility();
            boolean full = (v & SYSTEM_UI_FLAG_FULLSCREEN) != 0;
            boolean noNav = (v & SYSTEM_UI_FLAG_HIDE_NAVIGATION) != 0;
            return full && noNav;
        }

        /** 每个周期换一个格子（2 列 × 4 行，共 8 个位置，绝不与上次相同）再叠加小随机漂移。 */
        private void newPeriod(long now) {
            periodStart = now;
            long period = PERIOD_MIN_MS + (long) (Math.random() * PERIOD_EXTRA_MS);
            periodEnd = now + period;
            showUntil = now + (clockStyle ? period : BLACK_SHOW_MS);
            int next;
            int guard = 0;
            do {
                next = (int) (Math.random() * 8);
                guard++;
            } while (next == slot && guard < 20);
            slot = next;
            int col = next % 2;      // 0 左 / 1 右
            int row = next / 2;      // 0..3
            anchorX = col == 0 ? 0.30f : 0.70f;
            anchorY = 0.17f + 0.208f * row; // 0.17 / 0.378 / 0.586 / 0.794
            jitterX = (float) ((Math.random() - 0.5) * 0.045);
            jitterY = (float) ((Math.random() - 0.5) * 0.035);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            long now = System.currentTimeMillis();
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                touching = true;
                downAt = now;
                brightUntil = now + TOUCH_BRIGHT_MS;
                invalidate();
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                long dur = now - downAt;
                touching = false;
                if (action == MotionEvent.ACTION_UP && dur >= HOLD_EXIT_MS && !ending) {
                    ending = true;
                    svc.finish("长按屏幕约 5 秒，已退出常亮等待", true);
                    return true;
                }
                brightUntil = now + TOUCH_BRIGHT_MS;
                invalidate();
                return true;
            }
            return true;
        }

        private static int withAlpha(int color, float alpha) {
            int a = Math.max(0, Math.min(255, Math.round(alpha * 255f)));
            return (color & 0x00FFFFFF) | (a << 24);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int W = getWidth();
            int H = getHeight();
            canvas.drawColor(Color.BLACK);
            if (W <= 0 || H <= 0) return;
            long now = System.currentTimeMillis();

            // ① 刚进入时的全屏提示：先明确告知「长按屏幕 5 秒即可退出」，几秒后才进入极暗护屏模式
            if (now < introUntil) {
                drawIntro(canvas, W, H, now);
                if (touching) drawHoldBar(canvas, W, H, now);
                return;
            }

            boolean clock = clockStyle;
            boolean periodShow = clock || now < showUntil;
            boolean bright = touching || now < brightUntil;
            boolean show = periodShow || bright;

            long next = svc.nextTriggerAt();
            String nextTime = next > 0L ? hm.format(new Date(next)) : "--:--";
            String remain = next > 0L ? formatRemain(next - now) : "";

            float cx = (anchorX + jitterX) * W;
            float cy = (anchorY + jitterY) * H;

            if (show) {
                if (clock) {
                    // 极暗迷你时钟：慢速呼吸（alpha 0.30～0.52），换位周期 55～80 秒，避免同一位置像素长期常亮
                    float breath = 0.41f + 0.11f * (float) Math.sin(now / 5200.0);
                    float a = bright ? 0.96f : breath;
                    String nowTime = hm.format(new Date(now));
                    mainPaint.setTextSize(W * 0.085f);
                    mainPaint.setColor(withAlpha(0xFFB9B0C8, a));
                    canvas.drawText(nowTime, cx, cy, mainPaint);

                    subPaint.setTextSize(W * 0.024f);
                    subPaint.setColor(withAlpha(0xFFA79FB8, bright ? 0.92f : 0.56f));
                    String line = next > 0L
                            ? "距 " + nextTime + " 自动执行 · 还剩 " + remain
                            : "等待下次定时任务";
                    canvas.drawText(line, cx, cy + W * 0.085f * 0.78f, subPaint);
                } else {
                    // 纯黑屏：只在周期前 8 秒于随机格子极暗地淡入淡出显示一行倒计时
                    float fadeIn = bright ? 1f : clamp01((now - periodStart) / 1200f);
                    float fadeOut = bright ? 1f : clamp01((showUntil - now) / 1500f);
                    float a = Math.max(0f, Math.min(fadeIn, fadeOut));
                    if (a > 0.01f) {
                        String line = next > 0L
                                ? nextTime + " 自动执行 · 还剩 " + remain
                                : "等待下次定时任务";
                        mainPaint.setTextSize(W * 0.027f);
                        mainPaint.setColor(withAlpha(0xFFC4BCCF, 0.62f * a));
                        canvas.drawText(line, cx, cy, mainPaint);
                    }
                }
                if (bright) {
                    subPaint.setTextSize(W * 0.022f);
                    subPaint.setColor(withAlpha(0xFFA79FB8, 0.80f));
                    float hintY = Math.min(H * 0.93f, cy + (clock ? W * 0.085f * 0.78f : 0f) + H * 0.055f);
                    canvas.drawText(clock ? "轻点查看 · 长按约 5 秒退出常亮等待" : "长按约 5 秒退出常亮等待", cx, hintY, subPaint);
                }
            }

            // 长按退出进度条（按住屏幕时显示）
            if (touching) drawHoldBar(canvas, W, H, now);
        }

        /** 进入时的全屏提示画面：黑底 + 高对比文字，仅显示几秒（短时间显示，不会造成烧屏）。 */
        private void drawIntro(Canvas canvas, int W, int H, long now) {
            long leftMs = Math.max(0L, introUntil - now);
            float fadeIn = clamp01((INTRO_MS - leftMs) / 320f);
            float fadeOut = clamp01(leftMs / (float) INTRO_FADE_MS);
            float fade = Math.max(0.2f, Math.min(fadeIn, fadeOut));

            mainPaint.setTextSize(W * 0.046f);
            mainPaint.setColor(withAlpha(0xFFF3EDF5, 0.94f * fade));
            canvas.drawText("常亮等待已开启", W / 2f, H * 0.33f, mainPaint);

            mainPaint.setTextSize(W * 0.064f);
            mainPaint.setColor(withAlpha(0xFFF48FB1, 0.97f * fade));
            canvas.drawText("长按屏幕 5 秒即可退出", W / 2f, H * 0.445f, mainPaint);

            subPaint.setTextSize(W * 0.027f);
            subPaint.setColor(withAlpha(0xFFCFC8DB, 0.88f * fade));
            canvas.drawText("屏幕将隐藏状态栏与导航条，以最低亮度保持常亮", W / 2f, H * 0.555f, subPaint);
            canvas.drawText("直到下一次定时任务开始执行后自动退出", W / 2f, H * 0.605f, subPaint);

            subPaint.setTextSize(W * 0.024f);
            subPaint.setColor(withAlpha(0xFFA79FB8, 0.82f * fade));
            long sec = (leftMs + 999L) / 1000L;
            canvas.drawText(sec + " 秒后进入护屏模式 · 轻点屏幕可临时提亮查看", W / 2f, H * 0.79f, subPaint);
        }

        /** 长按退出进度条 + 剩余秒数提示（按住屏幕时显示）。 */
        private void drawHoldBar(Canvas canvas, int W, int H, long now) {
            float p = clamp01((now - downAt) / (float) HOLD_EXIT_MS);
            float bw = W * 0.44f;
            float bh = Math.max(8f, H * 0.008f);
            float left = (W - bw) / 2f;
            float top = H * 0.88f;
            RectF bg = new RectF(left, top, left + bw, top + bh);
            canvas.drawRoundRect(bg, bh / 2f, bh / 2f, barBgPaint);
            if (p > 0.01f) {
                RectF fg = new RectF(left, top, left + bw * p, top + bh);
                canvas.drawRoundRect(fg, bh / 2f, bh / 2f, barPaint);
            }
            subPaint.setTextSize(W * 0.022f);
            subPaint.setColor(withAlpha(0xFFC9C2D6, 0.95f));
            float leftSec = Math.max(0f, (HOLD_EXIT_MS - (now - downAt)) / 1000f);
            String tip = String.format(Locale.getDefault(),
                    "继续按住 %.1f 秒退出常亮等待（松开取消）", leftSec);
            canvas.drawText(tip, W / 2f, top - H * 0.022f, subPaint);
        }

        private static float clamp01(float v) {
            return v < 0f ? 0f : (v > 1f ? 1f : v);
        }
    }
}
