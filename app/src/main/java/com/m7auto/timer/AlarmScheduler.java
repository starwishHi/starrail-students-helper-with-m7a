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
    /** 自动 OLED 护屏：提前进入常亮等待的闹钟动作 */
    public static final String ACTION_PRE_GUARD = "com.m7auto.timer.ACTION_PRE_GUARD";
    private static final int REQ_BASE = 1001;
    private static final int REQ_GUARD = 1900;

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

    private static PendingIntent guardPi(Context c, int flags) {
        Intent i = new Intent(c, AlarmReceiver.class).setAction(ACTION_PRE_GUARD);
        return PendingIntent.getBroadcast(c, REQ_GUARD, i, flags);
    }

    /**
     * 排定「下一次定时前 N 分钟」自动开启 OLED 护屏的闹钟（全机型通用：精确闹钟，兜底闹钟模式）。
     * 若当前已经处在提前窗口内（剩下时间不足 N 分钟），则不设闹钟，由界面/开机流程直接进入护屏。
     */
    private static void scheduleGuard(AlarmManager am, Context c, long nextTrigger) {
        cancelGuard(am, c);
        if (!Prefs.isAutoOledGuard(c) || !Prefs.isEnabled(c) || nextTrigger <= 0L) return;
        // 当前窗口用户手动退出过，本周期不再自动开
        if (Prefs.getOledGuardSuppressNext(c) == nextTrigger) return;
        long now = System.currentTimeMillis();
        long pre = nextTrigger - Prefs.getOledGuardLeadMin(c) * 60_000L;
        if (pre <= now + 15_000L) return; // 已到/已过提前点：由前台自动进入逻辑负责
        try {
            PendingIntent pi = guardPi(c, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            if (Prefs.canExactAlarm(c)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, pre, pi);
            } else {
                Intent show = new Intent(c, MainActivity.class);
                PendingIntent showPi = PendingIntent.getActivity(c, REQ_GUARD, show,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(pre, showPi), pi);
            }
        } catch (Throwable t) {
            LogStore.add(c, "排定自动 OLED 护屏闹钟失败：" + t.getMessage());
        }
    }

    private static void cancelGuard(AlarmManager am, Context c) {
        PendingIntent pi = guardPi(c, PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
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

        long oldNext = Prefs.sp(c).getLong(Prefs.KEY_NEXT_TRIGGER, 0L);
        // 下一次触发时刻变了：清除「本次不再自动重开」抑制标记
        if (oldNext != best) Prefs.setOledGuardSuppressNext(c, 0L);
        Prefs.sp(c).edit()
                .putLong(Prefs.KEY_NEXT_TRIGGER, best)
                .putBoolean(Prefs.KEY_ALARM_CLOCK_MODE, clockMode)
                .apply();
        try { scheduleGuard(am, c, best); } catch (Throwable ignored) {}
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
        cancelGuard(am, c);
    }
}
