package com.m7auto.timer;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 动作步骤编排引擎（在后台工作线程执行，支持随时取消）。
 * 支持的行指令：
 *   亮屏 / 回桌面 / 返回
 *   等待 秒数        （例如：等待 3 或 等待 3.5）
 *   打开应用 [包名]  （不带包名则打开默认目标应用）
 *   点击文字 内容    （仅点击成功后步骤，最多重试 8 秒）
 *   关屏 / 锁屏      （仅点击成功后步骤，需要安卓 9+ 与无障碍服务连接）
 * 以 # 开头的行视为注释，会被忽略。
 */
public final class StepRunner {
    private StepRunner() {}

    public static final String OP_WAKE = "wake";
    public static final String OP_HOME = "home";
    public static final String OP_BACK = "back";
    public static final String OP_SLEEP = "sleep";
    public static final String OP_LAUNCH = "launch";
    public static final String OP_LOCK = "lock";
    public static final String OP_CLICK_TEXT = "click_text";

    public static class Step {
        public final String op;
        public final String arg;
        public Step(String op, String arg) { this.op = op; this.arg = arg; }
    }

    public interface Progress {
        void onProgress(String text);
    }

    public static List<Step> parse(String raw, boolean post) {
        List<Step> out = new ArrayList<>();
        if (raw == null) return out;
        int lines = 0;
        for (String lineRaw : raw.split("\\r?\\n")) {
            String line = lineRaw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (++lines > 50) break; // 安全上限

            if (line.equals("亮屏") || line.equalsIgnoreCase("wakeup")) {
                out.add(new Step(OP_WAKE, ""));
            } else if (line.equals("回桌面") || line.equalsIgnoreCase("home")) {
                out.add(new Step(OP_HOME, ""));
            } else if (line.equals("返回") || line.equalsIgnoreCase("back")) {
                out.add(new Step(OP_BACK, ""));
            } else if (line.startsWith("等待") || line.toLowerCase(Locale.ROOT).startsWith("sleep")) {
                String arg = line.startsWith("等待") ? line.substring(2).trim() : line.substring(5).trim();
                double sec = parseSeconds(arg, 3.0);
                out.add(new Step(OP_SLEEP, String.valueOf(sec)));
            } else if (line.startsWith("打开应用") || line.toLowerCase(Locale.ROOT).startsWith("launch")) {
                String arg = line.startsWith("打开应用") ? line.substring(4).trim() : line.substring(6).trim();
                out.add(new Step(OP_LAUNCH, arg));
            } else if (post && (line.startsWith("点击文字") || line.toLowerCase(Locale.ROOT).startsWith("click"))) {
                String arg = line.startsWith("点击文字") ? line.substring(4).trim() : line.substring(5).trim();
                if (!arg.isEmpty()) out.add(new Step(OP_CLICK_TEXT, arg));
            } else if (post && (line.equals("关屏") || line.equals("锁屏") || line.equalsIgnoreCase("lockscreen"))) {
                out.add(new Step(OP_LOCK, ""));
            }
        }
        return out;
    }

    public static boolean hasSteps(List<Step> steps) {
        return steps != null && !steps.isEmpty();
    }

    private static double parseSeconds(String s, double def) {
        try {
            double v = Double.parseDouble(s.trim());
            if (v < 0.1) v = 0.1;
            if (v > 600) v = 600; // 单步最长等待 10 分钟
            return v;
        } catch (Throwable t) {
            return def;
        }
    }

    /** 估算步骤序列里「等待」指令的总时长（用于分配唤醒锁时长）。 */
    public static long estimateWaitMs(List<Step> steps) {
        long total = 0L;
        for (Step s : steps) {
            if (OP_SLEEP.equals(s.op)) total += (long) (Double.parseDouble(s.arg) * 1000L);
            if (OP_CLICK_TEXT.equals(s.op)) total += 8000L;
        }
        return total;
    }

    public static void runSteps(Context ctx, List<Step> steps, String defaultPkg,
                                AtomicBoolean cancel, Progress progress) {
        for (int i = 0; i < steps.size(); i++) {
            if (cancel.get()) return;
            Step s = steps.get(i);
            switch (s.op) {
                case OP_WAKE:
                    logAndProgress(ctx, progress, "步骤：点亮屏幕");
                    RunForegroundService.wakeScreenOnce(ctx);
                    break;
                case OP_HOME:
                    logAndProgress(ctx, progress, "步骤：返回桌面");
                    performHome(ctx);
                    sleepQuiet(600, cancel);
                    break;
                case OP_BACK:
                    logAndProgress(ctx, progress, "步骤：返回上一页");
                    AutoClickService svcBack = AutoClickService.instance;
                    if (svcBack != null) svcBack.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                    sleepQuiet(500, cancel);
                    break;
                case OP_SLEEP:
                    double secVal = Double.parseDouble(s.arg);
                    logAndProgress(ctx, progress, "步骤：等待 " + formatSec(secVal) + " 秒…");
                    sleepQuiet((long) (secVal * 1000L), cancel);
                    break;
                case OP_LAUNCH:
                    String pkg = s.arg.isEmpty() ? defaultPkg : s.arg;
                    logAndProgress(ctx, progress, "步骤：打开应用 " + pkg);
                    RunForegroundService.launchTargetDirect(ctx, pkg);
                    sleepQuiet(800, cancel);
                    break;
                case OP_CLICK_TEXT:
                    if (clickTextWithRetry(ctx, s.arg, 8000L, cancel)) {
                        logAndProgress(ctx, progress, "步骤：已点击文字「" + s.arg + "」");
                    } else if (!cancel.get()) {
                        logAndProgress(ctx, progress, "步骤提示：未找到文字「" + s.arg + "」的可点控件（已跳过，不影响已开始的主任务）");
                    }
                    break;
                case OP_LOCK:
                    if (Build.VERSION.SDK_INT >= 28) {
                        logAndProgress(ctx, progress, "步骤：执行关屏（锁屏）省电");
                        boolean ok = lockScreenNow();
                        LogStore.add(ctx, ok ? "已发送系统关屏指令" : "关屏指令未生效（请确认无障碍服务已开启连接）");
                    } else {
                        LogStore.add(ctx, "当前安卓版本低于 9.0，不支持无障碍一键关屏");
                    }
                    break;
                default:
                    break;
            }
        }
    }

    private static void logAndProgress(Context ctx, Progress cb, String text) {
        LogStore.add(ctx, text);
        if (cb != null) cb.onProgress(text);
    }

    private static String formatSec(double sec) {
        return sec == Math.floor(sec) ? String.valueOf((long) sec) : String.valueOf(sec);
    }

    private static boolean lockScreenNow() {
        try {
            AutoClickService svc = AutoClickService.instance;
            return svc != null && svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN);
        } catch (Throwable t) {
            return false;
        }
    }

    private static void performHome(Context ctx) {
        try {
            AutoClickService svc = AutoClickService.instance;
            if (svc != null && svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)) return;
        } catch (Throwable ignored) {}
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(home);
        } catch (Throwable ignored) {}
    }

    private static boolean clickTextWithRetry(Context ctx, String label, long timeoutMs, AtomicBoolean cancel) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline && !cancel.get()) {
            try {
                AutoClickService svc = AutoClickService.instance;
                if (svc != null && svc.clickTextOnce(ctx, label)) return true;
            } catch (Throwable ignored) {}
            if (!sleepQuiet(1000L, cancel)) return false;
        }
        return false;
    }

    private static boolean sleepQuiet(long ms, AtomicBoolean cancel) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (cancel != null && cancel.get()) return false;
            long remain = end - System.currentTimeMillis();
            try {
                Thread.sleep(Math.min(200L, Math.max(10L, remain)));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return !(cancel != null && cancel.get());
    }
}
