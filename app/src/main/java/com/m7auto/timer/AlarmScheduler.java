package com.m7auto.timer;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

public final class AlarmScheduler {
    public static final String ACTION_DAILY = "com.m7auto.timer.ACTION_DAILY";
    private static final int REQ = 1001;

    private AlarmScheduler() {}

    private static PendingIntent alarmPi(Context c) {
        Intent i = new Intent(c, AlarmReceiver.class).setAction(ACTION_DAILY);
        return PendingIntent.getBroadcast(c, REQ, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static long schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return 0L;
        if (!Prefs.isEnabled(c)) {
            cancel(c);
            return 0L;
        }
        long at = Prefs.computeNextTrigger(c);
        boolean alarmClockMode = false;
        if (Prefs.canExactAlarm(c)) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmPi(c));
        } else {
            // 未授予精确闹钟权限时，用系统闹钟方式保证准点（状态栏会显示闹钟图标）。
            Intent show = new Intent(c, MainActivity.class);
            PendingIntent showPi = PendingIntent.getActivity(c, 1002, show,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, showPi), alarmPi(c));
            alarmClockMode = true;
        }
        Prefs.sp(c).edit()
                .putLong(Prefs.KEY_NEXT_TRIGGER, at)
                .putBoolean(Prefs.KEY_ALARM_CLOCK_MODE, alarmClockMode)
                .apply();
        return at;
    }

    public static void cancel(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(alarmPi(c));
        Prefs.sp(c).edit().remove(Prefs.KEY_NEXT_TRIGGER).apply();
    }
}
