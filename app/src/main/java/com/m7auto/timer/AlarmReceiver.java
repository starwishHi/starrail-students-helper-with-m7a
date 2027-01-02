package com.m7auto.timer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? "" : String.valueOf(intent.getAction());
        Notifier.ensureChannels(context);

        // 自动 OLED 护屏：到点前自动开启常亮等待（无需用户手动开关，任何机型通用）
        if (AlarmScheduler.ACTION_PRE_GUARD.equals(action)) {
            handlePreGuard(context);
            return;
        }

        if (AlarmScheduler.ACTION_DAILY.equals(action)) {
            // 二次校验：确保今天确实是被选中的星期/工作日（防止改设置后旧闹钟残留触发）。
            boolean todayOk = Prefs.hasAnyDayRuleSelected(context)
                    && Prefs.isDaySelected(context, java.util.Calendar.getInstance());
            // 先链式排好下一次闹钟，再执行今天的任务。
            long next = Prefs.isEnabled(context) ? AlarmScheduler.schedule(context) : 0L;
            if (!todayOk) {
                String why = Prefs.isWorkdayOnly(context)
                        ? HolidayCalendar.describeDay(context, java.util.Calendar.getInstance())
                        : "未勾选的星期（" + Prefs.dayFilterSummary(context) + "）";
                LogStore.add(context, "今天属于「" + why + "」，按日期规则跳过本次执行。下次：" + Prefs.formatDateTime(next));
                return;
            }
            try {
                // 定时到点：常亮等待使命完成，先结束等待模式（恢复系统亮度、撤掉护屏层），再走正常任务流程
                StayAwakeService.terminateIfRunning(context, "定时任务到点，常亮等待自动结束");
                Intent svc = new Intent(context, RunForegroundService.class)
                        .setAction(RunForegroundService.ACTION_RUN);
                context.startForegroundService(svc);
                LogStore.add(context, "闹钟到点触发，已启动自动执行任务（下次："
                        + Prefs.formatDateTime(next) + "）");
            } catch (Throwable t) {
                LogStore.add(context, "后台启动服务失败：" + t.getMessage());
                Notifier.postResult(context, false, "系统拦截了后台启动，请点按通知后立即运行，或检查自启动/省电权限。");
            }
            return;
        }

        // 开机、修改时间/时区、应用更新后重新排定闹钟。
        // 重启/应用更新后进程已不在，常亮等待状态作废，清掉残留标记（避免界面误显示为开启）。
        if (action.contains("BOOT_COMPLETED") || action.contains("MY_PACKAGE_REPLACED")) {
            Prefs.setStayAwakeOn(context, false);
        }
        if (Prefs.isEnabled(context)) {
            long next = AlarmScheduler.schedule(context);
            LogStore.add(context, "系统事件(" + shortAction(action) + ")后已重新排定闹钟：" + Prefs.formatDateTime(next));
        }
    }

    /** 提前自动进入 OLED 护屏：校验开关/定时/权限后启动前台护屏服务。 */
    private void handlePreGuard(Context context) {
        try {
            if (!Prefs.isAutoOledGuard(context) || !Prefs.isEnabled(context)) return;
            long next = Prefs.computeNextTrigger(context);
            long now = System.currentTimeMillis();
            if (next <= now + 60_000L) {
                // 快到点了，直接交给正常定时任务；同时确保下一次提前闹钟存在
                AlarmScheduler.schedule(context);
                return;
            }
            if (Prefs.getOledGuardSuppressNext(context) == next) return;
            if (StayAwakeService.isRunning()) {
                AlarmScheduler.schedule(context);
                return;
            }
            if (!android.provider.Settings.canDrawOverlays(context)) {
                LogStore.add(context, "自动 OLED 护屏未能开启：缺少悬浮窗权限，请打开应用授权");
                Notifier.postResult(context, false, "自动 OLED 护屏需要悬浮窗权限，点按打开应用后按提示授权");
                return;
            }
            try {
                StayAwakeService.start(context, "到点前自动开启 OLED 护屏");
                LogStore.add(context, "已按设置自动开启 OLED 护屏（距离下次执行还剩 "
                        + StayAwakeService.formatRemain(next - now) + "）");
            } catch (Throwable t) {
                LogStore.add(context, "自动开启 OLED 护屏被系统拦截：" + t.getMessage() + "（打开应用时会自动补上）");
                Notifier.postResult(context, false, "系统拦截了自动开启护屏，请点按打开应用（进入后会自动开启）");
            }
        } catch (Throwable t) {
            LogStore.add(context, "处理自动 OLED 护屏闹钟异常：" + t.getMessage());
        }
    }

    private static String shortAction(String action) {
        int idx = action.lastIndexOf('.');
        return idx >= 0 ? action.substring(idx + 1) : action;
    }
}
