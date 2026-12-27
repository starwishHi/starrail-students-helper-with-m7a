package com.m7auto.timer;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 无障碍自动点击服务：仅在执行任务期间主动扫描目标包名窗口，
 * 查找「开始…」按钮并点击，绝不匹配「停止 / 暂停」按钮。
 */
public class AutoClickService extends AccessibilityService {
    public static volatile AutoClickService instance;

    public interface ClickCallback {
        void onProgress(String text);
        void onDone(boolean success, String message);
    }

    private static class Candidate {
        AccessibilityNodeInfo clickNode;
        AccessibilityNodeInfo boundsNode;
        String label;
        String compact;
        int keywordIndex;
        boolean exact;
        int top;
    }

    private Handler handler;
    private boolean active = false;
    private ClickCallback callback;
    private String targetPackage;
    private List<String> keywords = new ArrayList<>();
    private long startElapsed;
    private long timeoutMs;
    private long lastAttemptAt = 0L;
    private long verifyAfterAt = 0L;
    private long lastProgressAt = 0L;
    private int attempts = 0;
    private int homeTabClicks = 0;
    private boolean autoHomeTab = true;
    private boolean sawTargetWindow = false;
    private String firstMatchedLabel = null;
    private String lastSeenSummary = "";
    private boolean blockingHintClickedPage = false;
    private String blockReason = null;

    // 完成后自动息屏监控状态（独立于进阶动作步骤）
    private boolean doneWatchActive = false;
    private String doneWatchPkg = "";
    private List<String> doneWatchKws = new ArrayList<>();
    private long doneWatchStartElapsed = 0L;
    private int doneConfirmHits = 0;
    private long lastDoneHiddenLogAt = 0L;
    private static final long DONE_WATCH_MAX_MS = 60L * 60L * 1000L; // 最长监控 60 分钟

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        if (handler == null) handler = new Handler(Looper.getMainLooper());
        try {
            android.accessibilityservice.AccessibilityServiceInfo info = getServiceInfo();
            if (info != null) {
                info.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                        | android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
                setServiceInfo(info);
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public boolean onUnbind(Intent intent) {
        stopClickTask();
        stopDoneWatch();
        if (instance == this) instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        stopClickTask();
        stopDoneWatch();
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 使用定时轮询窗口树，不依赖事件触发，避免息屏/窗口动画丢事件。
    }

    @Override
    public void onInterrupt() {
        stopClickTask();
    }

    public static boolean isServiceEnabled(Context c) {
        try {
            AccessibilityManager am = (AccessibilityManager) c.getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (am != null) {
                List<android.accessibilityservice.AccessibilityServiceInfo> list =
                        am.getEnabledAccessibilityServiceList(
                                android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
                if (list != null) {
                    for (android.accessibilityservice.AccessibilityServiceInfo info : list) {
                        if (info.getResolveInfo() != null && info.getResolveInfo().serviceInfo != null) {
                            String pkg = info.getResolveInfo().serviceInfo.packageName;
                            String cls = info.getResolveInfo().serviceInfo.name;
                            if (c.getPackageName().equals(pkg) && AutoClickService.class.getName().equals(cls)) {
                                return true;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        // 兜底：读取安全设置字符串
        try {
            String s = android.provider.Settings.Secure.getString(
                    c.getContentResolver(), android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (s != null) {
                String shortName = c.getPackageName() + "/.AutoClickService";
                String fullName = c.getPackageName() + "/" + AutoClickService.class.getName();
                for (String item : s.split(":")) {
                    if (item.equalsIgnoreCase(fullName) || item.equalsIgnoreCase(shortName)) return true;
                }
            }
        } catch (Throwable ignored) {}
        return instance != null;
    }

    public boolean isClickTaskActive() {
        return active;
    }

    public boolean isPackageVisible(String pkg) {
        List<AccessibilityNodeInfo> roots = collectRoots(pkg);
        return !roots.isEmpty();
    }

    /** 在锁屏界面（无密码，仅需上滑）模拟手指从屏幕下方往上滑进入桌面。 */
    public boolean swipeUpToUnlock() {
        try {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            float w = dm.widthPixels > 0 ? dm.widthPixels : 1080f;
            float h = dm.heightPixels > 0 ? dm.heightPixels : 2400f;
            // 起点放在屏幕高度 80% 处，避开最底部全面屏手势条（92%~100% 易触发回桌面手势）
            float x = w * 0.5f;
            float startY = h * 0.80f;
            float endY = h * 0.24f;
            Path path = new Path();
            path.moveTo(x, startY);
            path.lineTo(x, startY - (startY - endY) * 0.5f);
            path.lineTo(x, endY);
            GestureDescription gd = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(path, 0L, 420L))
                    .build();
            return dispatchGesture(gd, null, null);
        } catch (Throwable t) {
            return false;
        }
    }

    public synchronized boolean startClickTask(String pkg, List<String> kws, int timeoutSec,
                                                boolean autoHome, boolean ignoreCooldown,
                                                ClickCallback cb) {
        if (handler == null) handler = new Handler(Looper.getMainLooper());
        stopClickTaskLocked();
        // 已移除 5 分钟冷却限制，方便用户连续测试；防重复由运行互斥与「停止」按钮状态判断保护。
        this.targetPackage = pkg;
        this.keywords = new ArrayList<>(kws);
        this.autoHomeTab = autoHome;
        this.timeoutMs = Math.max(15, Math.min(180, timeoutSec)) * 1000L;
        this.startElapsed = SystemClock.elapsedRealtime();
        this.lastAttemptAt = 0L;
        this.verifyAfterAt = 0L;
        this.lastProgressAt = 0L;
        this.attempts = 0;
        this.homeTabClicks = 0;
        this.sawTargetWindow = false;
        this.firstMatchedLabel = null;
        this.lastSeenSummary = "";
        this.blockReason = null;
        this.callback = cb;
        this.active = true;
        handler.post(tickRunnable);
        return true;
    }

    public void stopClickTask() {
        if (handler == null) return;
        handler.post(this::stopClickTaskLocked);
    }

    private synchronized void stopClickTaskLocked() {
        active = false;
        callback = null;
        if (handler != null) handler.removeCallbacks(tickRunnable);
    }

    private void finish(boolean success, String message) {
        ClickCallback cb;
        synchronized (this) {
            if (!active) return;
            active = false;
            cb = callback;
            callback = null;
        }
        if (handler != null) handler.removeCallbacks(tickRunnable);
        if (success && Prefs.isAutoScreenOffOnDone(this)) {
            final String pkgCopy = targetPackage;
            final List<String> kwsCopy = new ArrayList<>(keywords);
            if (handler != null) handler.post(() -> startDoneWatch(pkgCopy, kwsCopy));
        }
        if (cb != null) cb.onDone(success, message);
    }

    /** 启动「小助手任务完成后自动息屏」后台监控（独立于前后进阶动作步骤）。 */
    private synchronized void startDoneWatch(String pkg, List<String> kws) {
        stopDoneWatch();
        if (!Prefs.isAutoScreenOffOnDone(this) || pkg == null || pkg.isEmpty()) return;
        if (android.os.Build.VERSION.SDK_INT < 28) {
            LogStore.add(this, "已开启完成后自动息屏，但当前安卓版本低于 9.0，不支持无障碍一键关屏");
            return;
        }
        doneWatchPkg = pkg;
        doneWatchKws = kws != null ? new ArrayList<>(kws) : Prefs.getKeywordList(this);
        doneWatchStartElapsed = SystemClock.elapsedRealtime();
        doneConfirmHits = 0;
        lastDoneHiddenLogAt = 0L;
        doneWatchActive = true;
        LogStore.add(this, "完成后自动息屏：已开启后台观察，识别到小助手底部按钮从「停止」恢复为「开始…」后将自动息屏");
        if (handler != null) handler.postDelayed(doneWatchRunnable, 10_000L);
    }

    private synchronized void stopDoneWatch() {
        doneWatchActive = false;
        doneConfirmHits = 0;
        if (handler != null) handler.removeCallbacks(doneWatchRunnable);
    }

    private final Runnable doneWatchRunnable = new Runnable() {
        @Override public void run() {
            if (!doneWatchActive) return;
            try {
                doDoneWatchTick();
            } catch (Throwable t) {
                LogStore.add(AutoClickService.this, "自动息屏监控轮询异常：" + t.getMessage());
                if (doneWatchActive && handler != null) handler.postDelayed(doneWatchRunnable, 15_000L);
            }
        }
    };

    private void doDoneWatchTick() {
        if (!doneWatchActive) return;
        if (!Prefs.isAutoScreenOffOnDone(this)) {
            stopDoneWatch();
            LogStore.add(this, "完成后自动息屏开关已关闭，已停止本次后台观察");
            return;
        }
        long now = SystemClock.elapsedRealtime();
        long elapsed = now - doneWatchStartElapsed;
        if (elapsed > DONE_WATCH_MAX_MS) {
            stopDoneWatch();
            LogStore.add(this, "完成后自动息屏：已连续监控 60 分钟未识别到结束信号，已停止监控（本次不再自动息屏）");
            return;
        }
        // 屏幕若已经被手动按灭，则不需要再自动息屏，直接收尾
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) {
                stopDoneWatch();
                LogStore.add(this, "完成后自动息屏：检测到屏幕当前已是熄灭状态，本次监控结束");
                return;
            }
        } catch (Throwable ignored) {}

        List<AccessibilityNodeInfo> roots = collectRoots(doneWatchPkg);
        if (roots.isEmpty()) {
            // 后台虚拟屏模式或切到其它应用时窗口不可见：不判为完成，继续耐心观察
            doneConfirmHits = 0;
            if (now - lastDoneHiddenLogAt > 3 * 60_000L) {
                lastDoneHiddenLogAt = now;
                LogStore.add(this, "完成后自动息屏：小助手窗口当前不在前台（后台虚拟屏运行属正常），继续后台观察…");
            }
            if (doneWatchActive && handler != null) handler.postDelayed(doneWatchRunnable, 12_000L);
            return;
        }

        boolean stopVisible = hasBottomButton(roots, "停止");
        List<Candidate> startCandidates = findCandidates(roots, doneWatchKws);
        boolean startBack = !startCandidates.isEmpty() && !stopVisible;

        if (stopVisible) {
            doneConfirmHits = 0;
        } else if (startBack && elapsed >= 45_000L) {
            // 至少运行 45 秒后才允许判完成，并需连续 2 次轮询（间隔 10 秒）确认，避免界面加载抖动误判
            doneConfirmHits++;
        } else {
            doneConfirmHits = 0;
        }

        if (doneConfirmHits >= 2) {
            final String label = startCandidates.get(0).label;
            stopDoneWatch();
            LogStore.add(this, "完成后自动息屏：已确认小助手任务完成（底部恢复为「" + label + "」且「停止」已消失，连续确认 2 次），即将自动息屏");
            try { Notifier.postResult(this, true, "已识别到三月七小助手完成任务，手机即将自动息屏"); } catch (Throwable ignored) {}
            handler.postDelayed(() -> {
                try {
                    AutoClickService svc = AutoClickService.instance;
                    boolean ok = svc != null && svc.performGlobalAction(
                            android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN);
                    LogStore.add(AutoClickService.this, ok ? "已发送系统关屏指令，手机自动息屏完成"
                            : "自动息屏指令未生效（请确认无障碍服务保持开启连接）");
                } catch (Throwable t) {
                    LogStore.add(AutoClickService.this, "自动息屏执行异常：" + t.getMessage());
                }
            }, 1500L);
            return;
        }
        if (doneWatchActive && handler != null) handler.postDelayed(doneWatchRunnable, 10_000L);
    }

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!active) return;
            try {
                doTick();
            } catch (Throwable t) {
                // 单轮异常不中断整个重试周期
                scheduleNext(1800L);
            }
        }
    };

    private void scheduleNext(long delayMs) {
        if (active && handler != null) handler.postDelayed(tickRunnable, delayMs);
    }

    private void notifyProgress(String msg) {
        ClickCallback cb = callback;
        if (cb != null) cb.onProgress(msg);
    }

    private void doTick() {
        long now = SystemClock.elapsedRealtime();
        long elapsed = now - startElapsed;
        if (elapsed > timeoutMs) {
            String msg;
            if (!sawTargetWindow) {
                msg = "等待超时：目标应用窗口一直未出现在前台（包名 " + targetPackage + "）。可能被系统拦截了后台弹出界面，或屏幕仍处于密码锁屏状态。";
            } else if (blockReason != null) {
                msg = blockReason;
            } else {
                msg = "超时未找到或未能点击开始按钮。当前页面可见文字：" + (lastSeenSummary.isEmpty() ? "（无）" : lastSeenSummary)
                        + "。请确认小助手停留在首页且已选好首页任务。";
            }
            finish(false, msg);
            return;
        }

        List<AccessibilityNodeInfo> roots = collectRoots(targetPackage);
        if (roots.isEmpty()) {
            if (now - lastProgressAt > 9000L) {
                lastProgressAt = now;
                notifyProgress("正在等待小助手界面加载（包名 " + targetPackage + "）…");
            }
            scheduleNext(1500L);
            return;
        }
        sawTargetWindow = true;

        // 检查前置阻断状态（未选首页任务 / 权限未就绪）
        updateBlockState(roots);

        List<Candidate> candidates = findCandidates(roots, keywords);
        if (!candidates.isEmpty()) {
            // 若刚点击过，先等待界面响应，不要连续猛点
            if (lastAttemptAt > 0L && now < verifyAfterAt) {
                scheduleNext(800L);
                return;
            }
            if (attempts >= 3) {
                finish(false, "已尝试点击「" + firstMatchedLabel + "」3 次但按钮状态未变化，可能被系统弹窗/悬浮窗遮挡，请打开小助手检查。");
                return;
            }
            Candidate best = candidates.get(0);
            if (firstMatchedLabel == null) firstMatchedLabel = best.label;
            attempts++;
            lastAttemptAt = now;
            verifyAfterAt = now + 3500L;

            boolean clicked = false;
            String method;
            if (attempts == 1) {
                clicked = best.clickNode.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                method = clicked ? "无障碍动作点击" : "坐标手势兜底";
                if (!clicked) {
                    clicked = tapCandidate(best);
                }
            } else {
                // 第二次及以后优先用真实坐标手势模拟手指点击
                clicked = tapCandidate(best);
                if (!clicked) clicked = best.clickNode.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                method = "坐标手势模拟点击";
            }
            notifyProgress("第 " + attempts + " 次点击「" + best.label + "」（" + method + "），正在确认运行状态…");
            scheduleNext(3600L);
            return;
        }

        // 没有找到开始按钮：若按钮已是「停止」，说明小助手已经在运行，算成功且不重复点。
        if (elapsed >= 2500L && hasBottomButton(roots, "停止")) {
            Prefs.setLastSuccess(this, System.currentTimeMillis());
            if (attempts > 0 && firstMatchedLabel != null) {
                finish(true, "已成功点击「" + firstMatchedLabel + "」，底部按钮已变为「停止」，任务开始运行");
            } else {
                finish(true, "小助手已处于运行状态（底部大按钮为「停止」），无需重复点击");
            }
            return;
        }

        // 若首页标签页不在首页，尝试点底部「首页」标签（最多 2 次）。
        if (autoHomeTab && homeTabClicks < 2 && elapsed >= 11000L * (homeTabClicks + 1)) {
            Candidate home = findExactTextNode(roots, "首页");
            if (home != null) {
                homeTabClicks++;
                boolean ok = home.clickNode.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                if (!ok) tapCandidate(home);
                notifyProgress("未看到开始按钮，已点击底部「首页」标签返回首页…");
                scheduleNext(2000L);
                return;
            }
        }

        if (now - lastProgressAt > 10000L) {
            lastProgressAt = now;
            notifyProgress(blockReason != null ? blockReason : "已打开小助手，正在查找「" + joinKeywords() + "」按钮…");
        }
        scheduleNext(1500L);
    }

    private String joinKeywords() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < keywords.size(); i++) {
            if (i > 0) sb.append(" / ");
            sb.append(keywords.get(i));
        }
        return sb.toString();
    }

    private void updateBlockState(List<AccessibilityNodeInfo> roots) {
        lastSeenSummary = summarizeVisible(roots, 8);
        String compactSummary = compact(lastSeenSummary);
        if (compactSummary.contains("去打开要做的事")) {
            blockReason = "小助手首页还没有选定任务（显示「去打开要做的事」），请先手动打开小助手选好首页任务";
        } else if (compactSummary.contains("去完成授权")) {
            blockReason = "小助手尚未完成运行权限准备（显示「去完成授权」，如 Shizuku 未启动），请先在小助手里完成授权";
        } else {
            blockReason = null;
        }
    }

    private List<AccessibilityNodeInfo> collectRoots(String pkg) {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo w : windows) {
                    try {
                        if (w == null || w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                        AccessibilityNodeInfo r = w.getRoot();
                        if (r != null && pkg.equals(String.valueOf(r.getPackageName()))) {
                            out.add(r);
                        }
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        try {
            AccessibilityNodeInfo activeRoot = getRootInActiveWindow();
            if (activeRoot != null && pkg.equals(String.valueOf(activeRoot.getPackageName()))) {
                boolean dup = false;
                for (AccessibilityNodeInfo r : out) {
                    if (sameNode(r, activeRoot)) { dup = true; break; }
                }
                if (!dup) out.add(activeRoot);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static boolean sameNode(AccessibilityNodeInfo a, AccessibilityNodeInfo b) {
        try {
            return a.equals(b);
        } catch (Throwable t) {
            return a == b;
        }
    }

    private static String nodeText(AccessibilityNodeInfo n) {
        if (n == null) return "";
        CharSequence t = n.getText();
        CharSequence d = n.getContentDescription();
        String s1 = t == null ? "" : t.toString();
        String s2 = d == null ? "" : d.toString();
        if (s1.isEmpty()) return s2.trim();
        if (s2.isEmpty() || s1.contains(s2)) return s1.trim();
        return (s1 + " " + s2).trim();
    }

    private static String compact(String s) {
        return s == null ? "" : s.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    private List<Candidate> findCandidates(List<AccessibilityNodeInfo> roots, List<String> kws) {
        List<Candidate> all = new ArrayList<>();
        int[] counter = new int[1];
        for (AccessibilityNodeInfo r : roots) {
            walk(r, counter, new NodeVisitor() {
                @Override public void visit(AccessibilityNodeInfo n) {
                    if (!safeEnabled(n)) return;
                    String raw = nodeText(n);
                    if (raw.isEmpty()) return;
                    String c = compact(raw);
                    if (c.contains("停止") || c.contains("暂停") || c.contains("取消")) return;
                    AccessibilityNodeInfo clickable = findClickable(n, 6);
                    if (clickable == null) return;
                    for (int i = 0; i < kws.size(); i++) {
                        String k = compact(kws.get(i));
                        if (k.isEmpty()) continue;
                        boolean exact = c.equals(k);
                        boolean prefix = c.startsWith(k);
                        if (exact || prefix) {
                            Candidate cand = new Candidate();
                            cand.clickNode = clickable;
                            cand.boundsNode = n;
                            cand.label = raw;
                            cand.compact = c;
                            cand.keywordIndex = i;
                            cand.exact = exact;
                            Rect rect = new Rect();
                            n.getBoundsInScreen(rect);
                            cand.top = rect.top;
                            all.add(cand);
                            break;
                        }
                    }
                }
            });
        }
        Collections.sort(all, new Comparator<Candidate>() {
            @Override public int compare(Candidate a, Candidate b) {
                if (a.exact != b.exact) return a.exact ? -1 : 1;
                if (a.keywordIndex != b.keywordIndex) return Integer.compare(a.keywordIndex, b.keywordIndex);
                if (a.top != b.top) return Integer.compare(b.top, a.top); // 越靠底部越优先（首页大按钮固定在底部）
                return Integer.compare(a.label.length(), b.label.length());
            }
        });
        return all;
    }

    private interface NodeVisitor {
        void visit(AccessibilityNodeInfo n);
    }

    private static void walk(AccessibilityNodeInfo node, int[] counter, NodeVisitor visitor) {
        if (node == null || counter[0] >= 4000) return;
        counter[0]++;
        visitor.visit(node);
        try {
            int count = node.getChildCount();
            for (int i = 0; i < count && i < 80; i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) walk(child, counter, visitor);
            }
        } catch (Throwable ignored) {}
    }

    private static boolean safeEnabled(AccessibilityNodeInfo n) {
        try {
            return n.isEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    private static AccessibilityNodeInfo findClickable(AccessibilityNodeInfo n, int maxUp) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i <= maxUp && cur != null; i++) {
            try {
                if (cur.isClickable()) {
                    // 可点击父按钮处于 disabled（加载/检查中）时不当作可点按钮
                    return cur.isEnabled() ? cur : null;
                }
            } catch (Throwable ignored) {}
            try {
                cur = cur.getParent();
            } catch (Throwable t) {
                cur = null;
            }
        }
        return null;
    }

    private boolean tapCandidate(Candidate cand) {
        try {
            Rect r = new Rect();
            cand.boundsNode.getBoundsInScreen(r);
            if (r.width() <= 0 || r.height() <= 0) cand.clickNode.getBoundsInScreen(r);
            float x = r.exactCenterX();
            float y = r.exactCenterY();
            if (x <= 0 || y <= 0) return false;
            Path path = new Path();
            path.moveTo(x, y);
            GestureDescription gd = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(path, 0L, 90L))
                    .build();
            return dispatchGesture(gd, null, null);
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean hasBottomButton(List<AccessibilityNodeInfo> roots, String exactText) {
        Candidate c = findExactTextNode(roots, exactText);
        if (c == null) return false;
        Rect r = new Rect();
        c.boundsNode.getBoundsInScreen(r);
        // 底部大按钮一般在屏幕下半部分
        Rect first = new Rect();
        roots.get(0).getBoundsInScreen(first);
        int screenBottom = first.bottom > 0 ? first.bottom : 2000;
        return r.centerY() > screenBottom * 0.4f;
    }

    private Candidate findExactTextNode(List<AccessibilityNodeInfo> roots, String exact) {
        final String target = compact(exact);
        final Candidate[] best = new Candidate[1];
        int[] counter = new int[1];
        for (AccessibilityNodeInfo r : roots) {
            walk(r, counter, new NodeVisitor() {
                @Override public void visit(AccessibilityNodeInfo n) {
                    if (!safeEnabled(n)) return;
                    String c = compact(nodeText(n));
                    if (!c.equals(target)) return;
                    AccessibilityNodeInfo clickable = findClickable(n, 5);
                    if (clickable == null) return;
                    Rect rect = new Rect();
                    n.getBoundsInScreen(rect);
                    if (best[0] == null || rect.top > best[0].top) {
                        Candidate cand = new Candidate();
                        cand.clickNode = clickable;
                        cand.boundsNode = n;
                        cand.label = nodeText(n);
                        cand.top = rect.top;
                        best[0] = cand;
                    }
                }
            });
        }
        return best[0];
    }

    /** 供自定义「点击文字 XXX」步骤使用：在当前前台应用窗口中找一次指定文字并点击。 */
    public boolean clickTextOnce(Context ctx, String label) {
        String target = compact(label);
        if (target.isEmpty()) return false;
        List<AccessibilityNodeInfo> roots = new ArrayList<>();
        try {
            AccessibilityNodeInfo active = getRootInActiveWindow();
            if (active != null) roots.add(active);
        } catch (Throwable ignored) {}
        if (roots.isEmpty()) {
            try {
                List<AccessibilityWindowInfo> wins = getWindows();
                if (wins != null) {
                    for (AccessibilityWindowInfo w : wins) {
                        if (w != null && w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION) {
                            AccessibilityNodeInfo r = w.getRoot();
                            if (r != null && !getPackageName().equals(String.valueOf(r.getPackageName()))) {
                                roots.add(r);
                                break;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }

        final Candidate[] bestExact = new Candidate[1];
        final Candidate[] bestContains = new Candidate[1];
        int[] counter = new int[1];
        for (AccessibilityNodeInfo r : roots) {
            walk(r, counter, n -> {
                if (!safeEnabled(n)) return;
                String c = compact(nodeText(n));
                if (c.isEmpty()) return;
                boolean isExact = c.equals(target);
                boolean isContains = c.contains(target) && c.length() <= target.length() + 16;
                if (!isExact && !isContains) return;
                AccessibilityNodeInfo clickable = findClickable(n, 5);
                if (clickable == null) return;
                Rect rect = new Rect();
                n.getBoundsInScreen(rect);
                Candidate cand = new Candidate();
                cand.clickNode = clickable;
                cand.boundsNode = n;
                cand.top = rect.top;
                if (isExact) {
                    if (bestExact[0] == null || cand.top > bestExact[0].top) bestExact[0] = cand;
                } else {
                    if (bestContains[0] == null || cand.top > bestContains[0].top) bestContains[0] = cand;
                }
            });
        }
        Candidate targetNode = bestExact[0] != null ? bestExact[0] : bestContains[0];
        if (targetNode == null) return false;
        if (targetNode.clickNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        return tapCandidate(targetNode);
    }

    private String summarizeVisible(List<AccessibilityNodeInfo> roots, int maxItems) {
        List<String> items = new ArrayList<>();
        int[] counter = new int[1];
        for (AccessibilityNodeInfo r : roots) {
            walk(r, counter, new NodeVisitor() {
                @Override public void visit(AccessibilityNodeInfo n) {
                    if (items.size() >= maxItems) return;
                    String t = nodeText(n).trim();
                    if (t.isEmpty() || t.length() > 24) return;
                    for (String s : items) if (s.equals(t)) return;
                    items.add(t);
                }
            });
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append(" | ");
            sb.append(items.get(i));
        }
        return sb.toString();
    }
}
