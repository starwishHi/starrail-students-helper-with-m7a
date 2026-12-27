package com.m7auto.timer;

import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 定时触发后执行完整流程的前台服务：唤醒屏幕 -> 拉起小助手 -> 无障碍点击「开始…」-> 通知结果。
 */
public class RunForegroundService extends Service {
    public static final String ACTION_RUN = "com.m7auto.timer.action.RUN";
    public static final String EXTRA_MANUAL = "manual";

    private static volatile boolean running = false;
    public static boolean isRunning() { return running; }

    private final AtomicBoolean finishedFlag = new AtomicBoolean(false);
    private Handler handler;
    private PowerManager.WakeLock partialLock;
    private PowerManager.WakeLock screenLock;
    private WindowManager windowManager;
    private View overlayView;
    private String targetPkg;
    private long runStartElapsed;
    private boolean clickStarted = false;
    private int relaunchCount = 0;

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
        Notifier.ensureChannels(this);
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || !ACTION_RUN.equals(intent.getAction())) {
            if (!running) stopSelf();
            return START_NOT_STICKY;
        }
        if (running) {
            return START_NOT_STICKY;
        }
        running = true;
        finishedFlag.set(false);
        boolean manual = intent.getBooleanExtra(EXTRA_MANUAL, false);

        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(Notifier.ID_RUNNING,
                        Notifier.buildRunning(this, "正在唤醒并准备打开小助手…"),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(Notifier.ID_RUNNING,
                        Notifier.buildRunning(this, "正在唤醒并准备打开小助手…"));
            }
        } catch (Throwable t) {
            LogStore.add(this, "启动前台服务失败：" + t);
            running = false;
            stopSelf();
            return START_NOT_STICKY;
        }

        beginRun(manual);
        return START_NOT_STICKY; // 进程被系统回收后不自动重启重跑，防止重复点击
    }

    @SuppressWarnings("deprecation")
    private void beginRun(boolean manual) {
        manualRunValue = manual;
        targetPkg = Prefs.getTargetPackage(this);
        runStartElapsed = SystemClock.elapsedRealtime();
        clickStarted = false;
        relaunchCount = 0;

        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                partialLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "m7auto:run_cpu");
                partialLock.acquire(3 * 60 * 1000L);
                screenLock = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                        | PowerManager.ACQUIRE_CAUSES_WAKEUP
                        | PowerManager.ON_AFTER_RELEASE, "m7auto:screen_on");
                screenLock.acquire(90 * 1000L);
            }
        } catch (Throwable ignored) {}

        showTinyOverlay();
        Notifier.postWakeupFsi(this);

        LogStore.add(this, (manual ? "手动测试开始" : "定时任务触发") + "，目标包名 " + targetPkg);
        boolean ok = launchTargetDirect(this, targetPkg);
        if (!ok) {
            finishRun(false, "未找到目标应用「" + targetPkg + "」。请先安装三月七小助手，或在界面中检查包名设置。");
            return;
        }

        handler.postDelayed(orchestrator, 1000L);
        long hardTimeout = Prefs.getTimeoutSec(this) * 1000L + 40_000L;
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (!finishedFlag.get()) {
                    finishRun(false, "执行超时，已自动结束本次任务并释放资源，请查看日志或稍后重试。");
                }
            }
        }, hardTimeout);
    }

    private final Runnable orchestrator = new Runnable() {
        @Override
        public void run() {
            if (finishedFlag.get()) return;
            long elapsed = SystemClock.elapsedRealtime() - runStartElapsed;

            try {
                AutoClickService svc = AutoClickService.instance;
                boolean visible = svc != null && svc.isPackageVisible(targetPkg);

                if (visible || elapsed >= 16_000L) {
                    Notifier.cancelWakeupFsi(RunForegroundService.this);
                }
                if ((visible && elapsed >= 6_000L) || elapsed >= 16_000L) {
                    removeTinyOverlay();
                }

                // 若目标应用迟迟没出现在前台，多次兜底重新拉起
                if (!visible && relaunchCount < 4 && elapsed >= 4_000L * (relaunchCount + 1)) {
                    relaunchCount++;
                    tryTrampolineLaunch();
                    launchTargetDirect(RunForegroundService.this, targetPkg);
                }

                if (!clickStarted) {
                    if (svc != null) {
                        boolean started = svc.startClickTask(
                                targetPkg,
                                Prefs.getKeywordList(RunForegroundService.this),
                                Prefs.getTimeoutSec(RunForegroundService.this),
                                Prefs.isAutoHomeTab(RunForegroundService.this),
                                !isManualRun(),
                                clickCallback
                        );
                        if (started) clickStarted = true;
                    } else if (!AutoClickService.isServiceEnabled(RunForegroundService.this) && elapsed > 6000L) {
                        finishRun(false, "已尝试打开小助手，但无障碍服务未开启，无法自动点击按钮。请在「崩铁住校生救星」中开启无障碍权限。");
                        return;
                    } else if (elapsed > 16_000L) {
                        finishRun(false, "无障碍服务已授权但未连接上系统，请进入系统无障碍设置，将「崩铁住校生救星自动点击」关闭后再重新开启。");
                        return;
                    }
                }
            } catch (Throwable ignored) {}

            if (!finishedFlag.get()) handler.postDelayed(this, 1000L);
        }
    };

    private boolean manualRunValue = false;
    private boolean isManualRun() { return manualRunValue; }

    private void tryTrampolineLaunch() {
        try {
            Intent ti = new Intent(this, TrampolineActivity.class);
            ti.putExtra("target_package", targetPkg);
            ti.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(ti);
        } catch (Throwable ignored) {}
    }

    private final AutoClickService.ClickCallback clickCallback = new AutoClickService.ClickCallback() {
        @Override public void onProgress(String text) {
            handler.post(() -> Notifier.updateRunning(RunForegroundService.this, text));
        }

        @Override public void onDone(boolean success, String message) {
            handler.post(() -> finishRun(success, message));
        }
    };

    private void finishRun(boolean success, String message) {
        if (!finishedFlag.compareAndSet(false, true)) return;
        handler.removeCallbacksAndMessages(null);
        if (success) Prefs.setLastSuccess(this, System.currentTimeMillis());
        LogStore.add(this, (success ? "成功：" : "未完成：") + message);
        Notifier.cancelWakeupFsi(this);
        Notifier.postResult(this, success, message);
        removeTinyOverlay();
        releaseLocks();
        running = false;
        try { stopForeground(true); } catch (Throwable ignored) {}
        stopSelf();
    }

    private void showTinyOverlay() {
        if (!Settings.canDrawOverlays(this)) return;
        try {
            windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            if (windowManager == null) return;
            overlayView = new View(this);
            overlayView.setBackgroundColor(0x18FF80AB);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    1, 1,
                    Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                            : WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.x = 0;
            lp.y = 0;
            windowManager.addView(overlayView, lp);
        } catch (Throwable t) {
            overlayView = null;
        }
    }

    private void removeTinyOverlay() {
        if (overlayView != null && windowManager != null) {
            try { windowManager.removeViewImmediate(overlayView); } catch (Throwable ignored) {}
        }
        overlayView = null;
    }

    private void releaseLocks() {
        try { if (partialLock != null && partialLock.isHeld()) partialLock.release(); } catch (Throwable ignored) {}
        try { if (screenLock != null && screenLock.isHeld()) screenLock.release(); } catch (Throwable ignored) {}
        partialLock = null;
        screenLock = null;
    }

    public static boolean launchTargetDirect(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent li = pm.getLaunchIntentForPackage(pkg);
            if (li == null) {
                Intent fallback = new Intent(Intent.ACTION_MAIN);
                fallback.addCategory(Intent.CATEGORY_LAUNCHER);
                fallback.setPackage(pkg);
                if (fallback.resolveActivity(pm) == null) return false;
                li = fallback;
            }
            li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            ctx.startActivity(li);
            return true;
        } catch (Throwable t) {
            LogStore.add(ctx, "拉起应用异常：" + t.getMessage());
            return false;
        }
    }

    public static boolean isTargetInstalled(Context ctx, String pkg) {
        try {
            return ctx.getPackageManager().getLaunchIntentForPackage(pkg) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        removeTinyOverlay();
        releaseLocks();
        if (handler != null) handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
