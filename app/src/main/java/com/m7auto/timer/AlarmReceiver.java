package com.m7auto.timer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? "" : String.valueOf(intent.getAction());
        Notifier.ensureChannels(context);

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

    private static String shortAction(String action) {
        int idx = action.lastIndexOf('.');
        return idx >= 0 ? action.substring(idx + 1) : action;
    }
}
