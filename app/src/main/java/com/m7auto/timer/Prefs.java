package com.m7auto.timer;

import android.app.AlarmManager;
import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class Prefs {
    private static final String NAME = "m7_prefs";
    public static final String DEFAULT_PACKAGE = "top.m7a";
    public static final String DEFAULT_KEYWORDS = "开始日常,开始每日实训,开始每日";

    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_HOUR = "hour";
    public static final String KEY_MINUTE = "minute";
    public static final String KEY_PACKAGE = "target_package";
    public static final String KEY_KEYWORDS = "keywords";
    public static final String KEY_TIMEOUT = "timeout_sec";
    public static final String KEY_AUTO_HOME = "auto_home_tab";
    public static final String KEY_LAST_SUCCESS = "last_success_at";
    public static final String KEY_NEXT_TRIGGER = "next_trigger_at";
    public static final String KEY_ALARM_CLOCK_MODE = "alarm_clock_mode";

    private Prefs() {}

    public static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context c) {
        return sp(c).getBoolean(KEY_ENABLED, false);
    }

    public static int getHour(Context c) {
        return sp(c).getInt(KEY_HOUR, 4);
    }

    public static int getMinute(Context c) {
        return sp(c).getInt(KEY_MINUTE, 10);
    }

    public static String getTimeText(Context c) {
        return String.format(Locale.getDefault(), "%02d:%02d", getHour(c), getMinute(c));
    }

    public static String getTargetPackage(Context c) {
        String p = sp(c).getString(KEY_PACKAGE, DEFAULT_PACKAGE);
        if (p == null || p.trim().isEmpty()) return DEFAULT_PACKAGE;
        return p.trim();
    }

    public static String getKeywordsRaw(Context c) {
        String s = sp(c).getString(KEY_KEYWORDS, DEFAULT_KEYWORDS);
        if (s == null || s.trim().isEmpty()) return DEFAULT_KEYWORDS;
        return s;
    }

    public static List<String> getKeywordList(Context c) {
        List<String> out = new ArrayList<>();
        String[] parts = getKeywordsRaw(c).split("[,，、\\n\\r]+");
        for (String p : parts) {
            String t = p.trim();
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
        }
        if (out.isEmpty()) {
            out.add("开始日常");
            out.add("开始每日实训");
        }
        return out;
    }

    public static int getTimeoutSec(Context c) {
        int v = sp(c).getInt(KEY_TIMEOUT, 60);
        return Math.max(15, Math.min(180, v));
    }

    public static boolean isAutoHomeTab(Context c) {
        return sp(c).getBoolean(KEY_AUTO_HOME, true);
    }

    public static long getLastSuccess(Context c) {
        return sp(c).getLong(KEY_LAST_SUCCESS, 0L);
    }

    public static void setLastSuccess(Context c, long time) {
        sp(c).edit().putLong(KEY_LAST_SUCCESS, time).apply();
    }

    public static boolean canExactAlarm(Context c) {
        if (android.os.Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    /** 计算下一次触发时间；如果今天时间已过则算明天。 */
    public static long computeNextTrigger(Context c) {
        Calendar now = Calendar.getInstance();
        Calendar next = (Calendar) now.clone();
        next.set(Calendar.HOUR_OF_DAY, getHour(c));
        next.set(Calendar.MINUTE, getMinute(c));
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        if (next.getTimeInMillis() <= now.getTimeInMillis() + 10_000L) {
            next.add(Calendar.DAY_OF_MONTH, 1);
        }
        return next.getTimeInMillis();
    }

    public static String formatDateTime(long millis) {
        if (millis <= 0) return "--";
        return new SimpleDateFormat("MM月dd日 HH:mm", Locale.getDefault()).format(new Date(millis));
    }
}
