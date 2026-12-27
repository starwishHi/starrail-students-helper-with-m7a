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
            // 先链式排好明天的闹钟，再执行今天的任务。
            long next = Prefs.isEnabled(context) ? AlarmScheduler.schedule(context) : 0L;
            try {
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
