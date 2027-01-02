package com.m7auto.timer;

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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 定时触发后执行完整流程的前台服务：
 * 唤醒屏幕 -> 前置动作步骤 -> 拉起小助手 -> 无障碍点击「开始…」-> 后置动作步骤 -> 通知结果。
 */
public class RunForegroundService extends Service {
    public static final String ACTION_RUN = "com.m7auto.timer.action.RUN";
    public static final String EXTRA_MANUAL = "manual";
    public static final String EXTRA_SCREEN_OFF_TEST = "screen_off_test";

    private static volatile boolean running = false;
    public static boolean isRunning() { return running; }

    private final AtomicBoolean finishedFlag = new AtomicBoolean(false);
    private final AtomicBoolean runCancel = new AtomicBoolean(false);
    private Handler handler;
    private PowerManager.WakeLock partialLock;
    private PowerManager.WakeLock screenLock;
    private WindowManager windowManager;
    private View overlayView;
    private String targetPkg;
    private long runStartElapsed;
    private boolean clickStarted = false;
    private int relaunchCount = 0;
    private boolean manualRunValue = false;
    private boolean screenOffTestMode = false;
    private List<StepRunner.Step> postSteps = new ArrayList<>();
    private String mainSuccessMessage = "";
    private Runnable clickTimeoutRunnable;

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
        runCancel.set(false);
        if (handler != null) handler.removeCallbacksAndMessages(null);
        boolean manual = intent.getBooleanExtra(EXTRA_MANUAL, false);
        screenOffTestMode = intent.getBooleanExtra(EXTRA_SCREEN_OFF_TEST, false);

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
        clickStarted = false;
        relaunchCount = 0;

        // 任务开始执行：常亮等待已完成使命，先撤掉护屏层并恢复亮度，再走唤醒/解锁/拉起流程
        try { StayAwakeService.terminateIfRunning(this, "任务开始执行，常亮等待自动结束"); } catch (Throwable ignored) {}

        List<StepRunner.Step> preSteps = StepRunner.parse(Prefs.getPreSteps(this), false);
        postSteps = StepRunner.parse(Prefs.getPostSteps(this), true);

        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                // 唤醒锁时长根据「前置等待 + 点击超时 + 后置等待」动态计算（上限 30 分钟）
                long needMs = StepRunner.estimateWaitMs(preSteps)
                        + StepRunner.estimateWaitMs(postSteps)
                        + Prefs.getTimeoutSec(this) * 1000L
                        + 4 * 60 * 1000L;
                needMs = Math.min(30 * 60 * 1000L, needMs);

                partialLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "m7auto:run_cpu");
                partialLock.acquire(needMs);
                if (!screenOffTestMode) acquireScreenLock(needMs);
            }
        } catch (Throwable ignored) {}

        showTinyOverlay();
        Notifier.postWakeupFsi(this);
        LogStore.add(this, (manual ? "手动测试开始" : "定时任务触发") + "，目标包名 " + targetPkg
                + (screenOffTestMode ? "（熄屏唤醒专项测试）" : "")
                + (preSteps.isEmpty() ? "" : "（含 " + preSteps.size() + " 个前置步骤）"));

        if (screenOffTestMode) {
            runScreenOffTestSequence(preSteps);
        } else {
            ensureUnlockedThenRun(preSteps, "定时/手动启动");
        }
    }

    public static boolean isKeyguardLocked(Context ctx) {
        try {
            android.app.KeyguardManager km = (android.app.KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
            return km != null && km.isKeyguardLocked();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 亮屏后若仍停在锁屏界面（无密码但需上滑），自动请求解锁并用无障碍上滑，确认解锁后再执行拉起流程。 */
    private void ensureUnlockedThenRun(List<StepRunner.Step> preSteps, String tag) {
        new Thread(() -> {
            try {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pm != null && !pm.isInteractive()) {
                    LogStore.add(this, tag + "：屏幕处于熄灭状态，正在重新点亮…");
                    wakeScreenOnce(this);
                    acquireScreenLock(5 * 60 * 1000L);
                    sleepCancelable(600L);
                }

                if (isKeyguardLocked(this)) {
                    LogStore.add(this, tag + "：检测到仍在锁屏界面（可信地点免密码通常仍需上滑），正在自动解锁并进入桌面…");
                    Notifier.updateRunning(this, "正在上滑解锁锁屏界面…");
                }

                for (int round = 1; round <= 6; round++) {
                    if (finishedFlag.get() || runCancel.get()) return;
                    if (!isKeyguardLocked(this)) break;

                    // 1) 通过前台透明页请求系统解锁（无密码/可信地点下多数可直接解除）
                    try {
                        Intent ui = new Intent(this, TrampolineActivity.class);
                        ui.putExtra("only_unlock", true);
                        ui.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                        startActivity(ui);
                    } catch (Throwable ignored) {}

                    // 2) 同步模拟一次底部上滑手势（应对国产 ROM 忽略 requestDismissKeyguard 的情况）
                    try { Thread.sleep(300L); } catch (InterruptedException ignored) {}
                    if (!isKeyguardLocked(this)) break;
                    AutoClickService svc = AutoClickService.instance;
                    boolean swiped = false;
                    if (svc != null) swiped = svc.swipeUpToUnlock();
                    if (round == 1 || swiped) {
                        LogStore.add(this, "解锁尝试 第" + round + "轮：已发送系统解锁请求" + (swiped ? "并模拟上滑手势" : "（无障碍未连接，暂未模拟上滑）"));
                    }

                    // 必须等满 1.2 秒再检查状态，绝不盲目连发上滑，避免解锁后多余手势在桌面划出应用抽屉
                    if (!sleepCancelable(1200L)) return;
                }

                if (isKeyguardLocked(this)) {
                    LogStore.add(this, "提醒：锁屏界面仍未完全解除（若设了锁屏密码或人脸/指纹确认页，请先关闭锁屏密码）；继续尝试拉起小助手。");
                } else {
                    LogStore.add(this, "已确认离开锁屏界面进入桌面，准备打开小助手…");
                    sleepCancelable(500L); // 留出桌面过渡动画时间
                }
            } catch (Throwable t) {
                LogStore.add(this, "自动解锁过程异常：" + t.getMessage());
            }
            handler.post(() -> {
                if (!finishedFlag.get() && !runCancel.get()) runPreStepsThenLaunch(preSteps);
            });
        }, "m7-unlock-check").start();
    }

    private void acquireScreenLock(long needMs) {
        try {
            if (screenLock != null && screenLock.isHeld()) screenLock.release();
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                screenLock = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                        | PowerManager.ACQUIRE_CAUSES_WAKEUP
                        | PowerManager.ON_AFTER_RELEASE, "m7auto:screen_on");
                screenLock.acquire(Math.min(needMs, 5 * 60 * 1000L));
            }
        } catch (Throwable ignored) {}
    }

    private void releaseScreenLockOnly() {
        try {
            if (screenLock != null && screenLock.isHeld()) screenLock.release();
        } catch (Throwable ignored) {}
        screenLock = null;
    }

    private void runPreStepsThenLaunch(List<StepRunner.Step> preSteps) {
        if (finishedFlag.get() || runCancel.get()) return;
        if (preSteps != null && !preSteps.isEmpty()) {
            Notifier.updateRunning(this, "正在执行启动前动作步骤…");
            new Thread(() -> {
                StepRunner.runSteps(this, preSteps, targetPkg, runCancel,
                        text -> handler.post(() -> {
                            if (!finishedFlag.get()) Notifier.updateRunning(this, text);
                        }));
                handler.post(() -> {
                    if (!finishedFlag.get() && !runCancel.get()) startLaunchPhase();
                });
            }, "m7-pre-steps").start();
        } else {
            startLaunchPhase();
        }
    }

    /** 专项测试：先释放亮屏锁并系统关屏 -> 保持 3 秒 -> 再点亮屏幕 -> 继续正常拉起小助手流程。 */
    private void runScreenOffTestSequence(List<StepRunner.Step> preSteps) {
        new Thread(() -> {
            if (!sleepCancelable(800L)) return; // 留出时间让界面提示显示出来
            LogStore.add(this, "熄屏测试：正在关闭手机屏幕（释放亮屏唤醒锁并发送系统关屏指令）…");
            handler.post(() -> { if (!finishedFlag.get()) Notifier.updateRunning(this, "熄屏测试：正在关闭屏幕…"); });
            releaseScreenLockOnly();
            try { Thread.sleep(250L); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }

            boolean lockSent = false;
            try {
                AutoClickService svc = AutoClickService.instance;
                if (svc != null && Build.VERSION.SDK_INT >= 28) {
                    lockSent = svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN);
                }
            } catch (Throwable t) {
                LogStore.add(this, "发送关屏指令异常：" + t.getMessage());
            }
            LogStore.add(this, lockSent
                    ? "已发出关屏指令，现在保持熄屏状态，等待 3 秒后自动点亮屏幕…"
                    : "关屏指令未生效（请确认无障碍已连接），仍将在 3 秒后测试自动亮屏");

            if (!sleepCancelable(3000L)) return;

            LogStore.add(this, "熄屏测试：3 秒等待结束，正在点亮手机屏幕…");
            try {
                wakeScreenOnce(this);
                acquireScreenLock(5 * 60 * 1000L);
                LogStore.add(this, "亮屏指令已发出，开始检查锁屏并准备打开小助手…");
                Notifier.updateRunning(this, "已自动亮屏，正在解锁屏幕…");
            } catch (Throwable t) {
                LogStore.add(this, "亮屏唤醒异常：" + t.getMessage());
            }
            sleepCancelable(400L);
            // 先在工作线程完成锁屏检测与自动上滑解锁，再进入拉起小助手流程
            ensureUnlockedThenRun(preSteps, "熄屏唤醒");
        }, "m7-screen-off-test").start();
    }

    private boolean sleepCancelable(long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (finishedFlag.get() || runCancel.get()) return false;
            try {
                Thread.sleep(Math.min(150L, Math.max(20L, end - System.currentTimeMillis())));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return !finishedFlag.get() && !runCancel.get();
    }

    private void startLaunchPhase() {
        if (finishedFlag.get()) return;
        runStartElapsed = SystemClock.elapsedRealtime();
        // 优先通过前台透明中转 Activity 拉起目标：绕过安卓 10+ 后台服务 startActivity 限制，且可显示在锁屏之上
        boolean ok = false;
        try {
            Intent ti = new Intent(this, TrampolineActivity.class);
            ti.putExtra("target_package", targetPkg);
            ti.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(ti);
            ok = true;
        } catch (Throwable t) {
            ok = launchTargetDirect(this, targetPkg);
        }
        if (!ok) {
            finishRun(false, "未找到目标应用「" + targetPkg + "」。请先安装三月七小助手，或在界面中检查包名设置。");
            return;
        }

        handler.postDelayed(orchestrator, 1000L);
        long hardTimeout = Prefs.getTimeoutSec(this) * 1000L + 40_000L;
        clickTimeoutRunnable = () -> {
            if (!finishedFlag.get() && clickStarted) {
                finishRun(false, "执行超时，已自动结束本次任务并释放资源，请查看日志或稍后重试。");
            }
        };
        handler.postDelayed(clickTimeoutRunnable, hardTimeout);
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
                                !manualRunValue,
                                clickCallback
                        );
                        if (started) clickStarted = true;
                    } else if (!AutoClickService.isServiceEnabled(RunForegroundService.this) && elapsed > 6000L) {
                        finishRun(false, "已尝试打开小助手，但无障碍服务未开启，无法自动点击按钮。请在「崩铁住校生救星」中开启无障碍权限。");
                        return;
                    } else if (elapsed > 16_000L) {
                        finishRun(false, "无障碍服务已授权但未连接上系统（安卓 13+ 可能被「受限设置」拦截）。请在权限自检点「处理」，关闭重开无障碍开关，并在应用详情右上角菜单选择「允许受限设置」。");
                        return;
                    }
                }
            } catch (Throwable t) {
                LogStore.add(RunForegroundService.this, "调度循环异常：" + t.getClass().getSimpleName() + " " + t.getMessage());
            }

            if (!finishedFlag.get()) handler.postDelayed(this, 1000L);
        }
    };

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
            handler.post(() -> {
                if (!finishedFlag.get()) Notifier.updateRunning(RunForegroundService.this, text);
            });
        }

        @Override public void onDone(boolean success, String message) {
            handler.post(() -> onMainClickDone(success, message));
        }
    };

    private void onMainClickDone(boolean success, String message) {
        if (clickTimeoutRunnable != null) handler.removeCallbacks(clickTimeoutRunnable);
        handler.removeCallbacks(orchestrator);
        if (finishedFlag.get()) return;
        if (!success) {
            finishRun(false, message);
            return;
        }
        if (message.contains("跳过")) {
            // 冷却期跳过时不执行后置步骤，避免误关屏/误回桌面
            finishRun(true, message);
            return;
        }
        mainSuccessMessage = message;
        Prefs.setLastSuccess(this, System.currentTimeMillis());
        LogStore.add(this, "成功：" + message);

        if (StepRunner.hasSteps(postSteps) && !runCancel.get()) {
            Notifier.updateRunning(this, "已触发开始，正在执行后续动作步骤…");
            long estimatedMs = StepRunner.estimateWaitMs(postSteps);
            long postBudgetMs = Math.min(15 * 60 * 1000L, estimatedMs + 60_000L);
            // 后置步骤超时保险（finishRun 内部有原子锁，不会重复结束）
            handler.postDelayed(() -> finishRun(true, mainSuccessMessage + "（部分后续步骤超时已提前结束）"), postBudgetMs);

            new Thread(() -> {
                StepRunner.runSteps(this, postSteps, targetPkg, runCancel,
                        text -> handler.post(() -> {
                            if (!finishedFlag.get()) Notifier.updateRunning(this, text);
                        }));
                handler.post(() -> {
                    if (!finishedFlag.get()) {
                        LogStore.add(this, "成功：全部后续动作步骤已执行完毕");
                    }
                    finishRun(true, mainSuccessMessage + "\n后续动作步骤已执行完毕。");
                });
            }, "m7-post-steps").start();
        } else {
            finishRun(true, message);
        }
    }

    private void finishRun(boolean success, String message) {
        if (!finishedFlag.compareAndSet(false, true)) return;
        try {
            runCancel.set(true);
            if (handler != null) handler.removeCallbacksAndMessages(null);
            if (success) Prefs.setLastSuccess(this, System.currentTimeMillis());
            LogStore.add(this, (success ? "成功：" : "未完成：") + message);
            Notifier.cancelWakeupFsi(this);
            Notifier.postResult(this, success, message);
        } catch (Throwable t) {
            try { LogStore.add(this, "结果收尾时出现异常：" + t.getMessage()); } catch (Throwable ignored) {}
        } finally {
            // 无论日志/通知是否异常，都必须释放锁并停止前台服务，绝不残留卡死
            try { removeTinyOverlay(); } catch (Throwable ignored) {}
            try { releaseLocks(); } catch (Throwable ignored) {}
            running = false;
            try { stopForeground(true); } catch (Throwable ignored) {}
            try { stopSelf(); } catch (Throwable ignored) {}
        }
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

    @SuppressWarnings("deprecation")
    public static void wakeScreenOnce(Context ctx) {
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                        | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, "m7auto:step_wake");
                wl.acquire(10 * 1000L); // 10 秒后由系统自动释放
            }
        } catch (Throwable ignored) {}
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
        runCancel.set(true);
        running = false;
        removeTinyOverlay();
        releaseLocks();
        if (handler != null) handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
