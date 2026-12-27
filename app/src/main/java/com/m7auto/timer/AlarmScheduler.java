package com.m7auto.timer;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class AlarmScheduler {
    public static final String ACTION_DAILY = "com.m7auto.timer.ACTION_DAILY";
    private static final int REQ_BASE = 1001;

    private AlarmScheduler() {}

    private static PendingIntent alarmPi(Context c, int requestCode, int flags) {
        Intent i = new Intent(c, AlarmReceiver.class).setAction(ACTION_DAILY);
        return PendingIntent.getBroadcast(c, requestCode, i, flags);
    }

    private static void cancelSlot(AlarmManager am, Context c, int requestCode) {
        PendingIntent pi = alarmPi(c, requestCode, PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (pi != null) {
            am.cancel(pi);
            pi.cancel();
        }
    }

    /** 取消并重新排定全部时间点，返回最近一次的触发时间。 */
    public static long schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return 0L;

        for (int i = 0; i < Prefs.MAX_SLOTS; i++) {
            cancelSlot(am, c, REQ_BASE + i);
        }

        List<Prefs.ScheduleSlot> slots = Prefs.getScheduleSlots(c);
        long best = 0L;
        boolean clockMode = false;
        Set<Long> seenTriggers = new HashSet<>();
        int used = 0;

        if (Prefs.isEnabled(c)) {
            boolean canExact = Prefs.canExactAlarm(c);
            for (Prefs.ScheduleSlot s : slots) {
                if (!s.enabled || used >= Prefs.MAX_SLOTS) continue;
                long at = Prefs.nextTriggerForSlot(c, s);
                if (at <= 0L) continue; // 当前星期/工作日规则下无可触发日期
                if (seenTriggers.contains(at)) continue; // 同一时刻去重，避免连弹两次
                seenTriggers.add(at);

                int rc = REQ_BASE + (used++);
                PendingIntent pi = alarmPi(c, rc, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                if (canExact) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                } else {
                    Intent show = new Intent(c, MainActivity.class);
                    PendingIntent showPi = PendingIntent.getActivity(c, rc, show,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                    am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, showPi), pi);
                    clockMode = true;
                }
                if (best == 0L || at < best) best = at;
            }
        }

        Prefs.sp(c).edit()
                .putLong(Prefs.KEY_NEXT_TRIGGER, best)
                .putBoolean(Prefs.KEY_ALARM_CLOCK_MODE, clockMode)
                .apply();
        return best;
    }

    public static void cancel(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) {
            for (int i = 0; i < Prefs.MAX_SLOTS; i++) {
                cancelSlot(am, c, REQ_BASE + i);
            }
        }
        Prefs.sp(c).edit().remove(Prefs.KEY_NEXT_TRIGGER).apply();
    }
}
