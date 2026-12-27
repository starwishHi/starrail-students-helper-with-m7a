package com.m7auto.timer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;

public final class Notifier {
    public static final String CH_RUNNING = "ch_running";
    public static final String CH_RESULT = "ch_result";
    public static final String CH_WAKEUP = "ch_wakeup";

    public static final int ID_RUNNING = 1001;
    public static final int ID_RESULT = 1002;
    public static final int ID_WAKEUP = 1003;

    private Notifier() {}

    public static void ensureChannels(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel running = new NotificationChannel(CH_RUNNING, "定时执行状态", NotificationManager.IMPORTANCE_LOW);
        running.setDescription("显示正在执行自动打开与点击任务");
        NotificationChannel result = new NotificationChannel(CH_RESULT, "执行结果通知", NotificationManager.IMPORTANCE_HIGH);
        result.setDescription("每日自动点击成功或失败的通知");
        NotificationChannel wakeup = new NotificationChannel(CH_WAKEUP, "唤醒启动通知", NotificationManager.IMPORTANCE_HIGH);
        wakeup.enableVibration(true);
        nm.createNotificationChannel(running);
        nm.createNotificationChannel(result);
        nm.createNotificationChannel(wakeup);
    }

    private static PendingIntent mainPi(Context c) {
        Intent i = new Intent(c, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, 10, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static Notification buildRunning(Context c, String text) {
        ensureChannels(c);
        return new Notification.Builder(c, CH_RUNNING)
                .setSmallIcon(R.drawable.ic_stat_clock)
                .setContentTitle("崩铁住校生救星")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(mainPi(c))
                .setOngoing(true)
                .setColor(Color.parseColor("#F06292"))
                .build();
    }

    public static void updateRunning(Context c, String text) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(ID_RUNNING, buildRunning(c, text));
    }

    public static void postResult(Context c, boolean ok, String text) {
        ensureChannels(c);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Notification n = new Notification.Builder(c, CH_RESULT)
                .setSmallIcon(R.drawable.ic_stat_clock)
                .setContentTitle(ok ? "每日任务已触发成功" : "定时自动点击未完成")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(mainPi(c))
                .setAutoCancel(true)
                .setColor(Color.parseColor(ok ? "#43A047" : "#E53935"))
                .build();
        nm.notify(ID_RESULT, n);
    }

    public static void postWakeupFsi(Context c) {
        ensureChannels(c);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Intent ti = new Intent(c, TrampolineActivity.class);
        ti.putExtra("target_package", Prefs.getTargetPackage(c));
        ti.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 20, ti,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(c, CH_WAKEUP)
                .setSmallIcon(R.drawable.ic_stat_clock)
                .setContentTitle("正在启动每日任务")
                .setContentText("正在唤醒并打开三月七小助手…")
                .setCategory(Notification.CATEGORY_ALARM)
                .setPriority(Notification.PRIORITY_MAX)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setFullScreenIntent(pi, true)
                .setContentIntent(pi)
                .setTimeoutAfter(20_000L)
                .setAutoCancel(true)
                .build();
        nm.notify(ID_WAKEUP, n);
    }

    public static void cancelWakeupFsi(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(ID_WAKEUP);
    }
}
