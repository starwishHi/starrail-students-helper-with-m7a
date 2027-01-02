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
    public static final int MAX_SLOTS = 10;

    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_HOUR = "hour";            // 旧版单时间遗留字段（用于迁移）
    public static final String KEY_MINUTE = "minute";        // 旧版单时间遗留字段（用于迁移）
    public static final String KEY_SLOTS = "schedule_slots"; // 格式 h:m:1;h:m:0
    public static final String KEY_PACKAGE = "target_package";
    public static final String KEY_KEYWORDS = "keywords";
    public static final String KEY_TIMEOUT = "timeout_sec";
    public static final String KEY_AUTO_HOME = "auto_home_tab";
    public static final String KEY_AUTO_SCREEN_OFF_DONE = "auto_screen_off_on_done"; // 小助手任务完成后自动息屏（独立于进阶步骤）
    public static final String KEY_PRE_STEPS = "pre_steps";
    public static final String KEY_POST_STEPS = "post_steps";
    public static final String KEY_LAST_SUCCESS = "last_success_at";
    public static final String KEY_NEXT_TRIGGER = "next_trigger_at";
    public static final String KEY_ALARM_CLOCK_MODE = "alarm_clock_mode";
    public static final String KEY_SKIP_START_NOTICE = "skip_start_notice"; // 勾选「以后不再弹出此窗口」后存 true
    public static final String KEY_WEEK_DAYS = "week_days";                 // 周一~周日 7 个开关，如 1,1,1,1,1,0,0
    public static final String KEY_WORKDAY_ONLY = "workday_only";           // 工作日（自动跳过调休）
    public static final String KEY_CUSTOM_HOLIDAYS = "custom_holidays";     // 用户追加导入的节假日数据
    public static final String KEY_ONLINE_HOLIDAYS = "online_holidays";     // 联网拉取的最新节假日/调休数据
    public static final String KEY_HOLIDAY_LAST_UPDATE = "holiday_last_update_ms"; // 上次联网成功更新时间戳

    // 常亮等待（防自动锁屏 · 护屏）：手动开启后最低亮度常亮，直到下次定时任务开始执行后自动退出
    public static final String KEY_STAY_AWAKE_ON = "stay_awake_on";
    public static final String KEY_STAY_AWAKE_STYLE = "stay_awake_style";
    public static final String STAY_STYLE_BLACK = "black"; // 纯黑屏（最防烧屏，默认）
    public static final String STAY_STYLE_CLOCK = "clock"; // 极暗迷你时钟（慢速漂移 + 呼吸）

    // 自动 OLED 护屏（全机型默认开启）：无需手动打开开关，到点前自动进入常亮等待
    public static final String KEY_AUTO_OLED_GUARD = "auto_oled_guard_on";
    public static final String KEY_OLED_GUARD_LEAD_MIN = "oled_guard_lead_min";
    public static final String KEY_OLED_GUARD_SUPPRESS_NEXT = "oled_guard_suppress_next";

    public static class ScheduleSlot {
        public int hour;
        public int minute;
        public boolean enabled;

        public ScheduleSlot(int hour, int minute, boolean enabled) {
            this.hour = hour;
            this.minute = minute;
            this.enabled = enabled;
        }

        public String timeText() {
            return String.format(Locale.getDefault(), "%02d:%02d", hour, minute);
        }

        public long nextTriggerMillis() {
            Calendar next = Calendar.getInstance();
            next.set(Calendar.HOUR_OF_DAY, hour);
            next.set(Calendar.MINUTE, minute);
            next.set(Calendar.SECOND, 0);
            next.set(Calendar.MILLISECOND, 0);
            if (next.getTimeInMillis() <= System.currentTimeMillis() + 10_000L) {
                next.add(Calendar.DAY_OF_MONTH, 1);
            }
            return next.getTimeInMillis();
        }
    }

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

    /** 本软件仅配合三月七小助手使用，目标包名固定为 top.m7a，不允许切换。 */
    public static String getTargetPackage(Context c) {
        return DEFAULT_PACKAGE;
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

    public static boolean isAutoScreenOffOnDone(Context c) {
        return sp(c).getBoolean(KEY_AUTO_SCREEN_OFF_DONE, false);
    }

    public static boolean isStayAwakeOn(Context c) {
        return sp(c).getBoolean(KEY_STAY_AWAKE_ON, false);
    }

    public static void setStayAwakeOn(Context c, boolean v) {
        sp(c).edit().putBoolean(KEY_STAY_AWAKE_ON, v).apply();
    }

    public static String getStayAwakeStyle(Context c) {
        String s = sp(c).getString(KEY_STAY_AWAKE_STYLE, STAY_STYLE_BLACK);
        return STAY_STYLE_CLOCK.equals(s) ? STAY_STYLE_CLOCK : STAY_STYLE_BLACK;
    }

    public static void setStayAwakeStyle(Context c, String style) {
        sp(c).edit().putString(KEY_STAY_AWAKE_STYLE,
                STAY_STYLE_CLOCK.equals(style) ? STAY_STYLE_CLOCK : STAY_STYLE_BLACK).apply();
    }

    public static void setAutoScreenOffOnDone(Context c, boolean v) {
        sp(c).edit().putBoolean(KEY_AUTO_SCREEN_OFF_DONE, v).apply();
    }

    public static String getPreSteps(Context c) {
        return sp(c).getString(KEY_PRE_STEPS, "");
    }

    public static String getPostSteps(Context c) {
        return sp(c).getString(KEY_POST_STEPS, "");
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

    public static List<ScheduleSlot> getScheduleSlots(Context c) {
        String raw = sp(c).getString(KEY_SLOTS, null);
        List<ScheduleSlot> list = parseSlots(raw);
        if (!list.isEmpty()) return list;
        // 兼容 v1.0 单时间用户：首次升级自动迁移成一条时间点
        List<ScheduleSlot> migrated = new ArrayList<>();
        migrated.add(new ScheduleSlot(getHour(c), getMinute(c), true));
        return migrated;
    }

    public static void saveScheduleSlots(Context c, List<ScheduleSlot> slots) {
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (ScheduleSlot s : slots) {
            if (s.hour < 0 || s.hour > 23 || s.minute < 0 || s.minute > 59) continue;
            if (count >= MAX_SLOTS) break;
            if (count > 0) sb.append(';');
            sb.append(s.hour).append(':').append(s.minute).append(':').append(s.enabled ? 1 : 0);
            count++;
        }
        sp(c).edit().putString(KEY_SLOTS, sb.toString()).apply();
    }

    public static List<ScheduleSlot> parseSlots(String raw) {
        List<ScheduleSlot> out = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        for (String item : raw.split(";")) {
            String[] parts = item.trim().split(":");
            if (parts.length < 2) continue;
            try {
                int h = Integer.parseInt(parts[0].trim());
                int m = Integer.parseInt(parts[1].trim());
                boolean en = parts.length < 3 || !parts[2].trim().equals("0");
                if (h >= 0 && h <= 23 && m >= 0 && m <= 59) {
                    out.add(new ScheduleSlot(h, m, en));
                }
            } catch (Throwable ignored) {}
            if (out.size() >= MAX_SLOTS) break;
        }
        return out;
    }

    /** 周一~周日 7 天勾选状态，下标 0=周一 … 6=周日；默认全选（每天）。 */
    public static boolean[] getWeekDays(Context c) {
        boolean[] out = new boolean[7];
        String raw = sp(c).getString(KEY_WEEK_DAYS, null);
        if (raw == null) {
            for (int i = 0; i < 7; i++) out[i] = true;
            return out;
        }
        String[] parts = raw.split(",");
        for (int i = 0; i < 7; i++) {
            out[i] = i < parts.length && "1".equals(parts[i].trim());
        }
        return out;
    }

    public static void saveDayFilter(Context c, boolean[] days, boolean workdayOnly) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            if (i > 0) sb.append(',');
            sb.append(days != null && days[i] ? '1' : '0');
        }
        sp(c).edit()
                .putString(KEY_WEEK_DAYS, sb.toString())
                .putBoolean(KEY_WORKDAY_ONLY, workdayOnly)
                .apply();
    }

    public static boolean isWorkdayOnly(Context c) {
        return sp(c).getBoolean(KEY_WORKDAY_ONLY, false);
    }

    /** 给定日期（只看年月日）是否符合当前设置的执行日规则。 */
    public static boolean isDaySelected(Context c, Calendar dayCal) {
        if (isWorkdayOnly(c)) {
            return HolidayCalendar.isWorkday(c, dayCal);
        }
        boolean[] wd = getWeekDays(c);
        int idx = (dayCal.get(Calendar.DAY_OF_WEEK) + 5) % 7; // Calendar.MONDAY(2)->0 … SUNDAY(1)->6
        return wd[idx];
    }

    public static boolean hasAnyDayRuleSelected(Context c) {
        if (isWorkdayOnly(c)) return true;
        for (boolean b : getWeekDays(c)) if (b) return true;
        return false;
    }

    /** 某个时间点按星期/工作日过滤后的下一次触发毫秒时间，找不到返回 0。 */
    public static long nextTriggerForSlot(Context c, ScheduleSlot s) {
        if (!hasAnyDayRuleSelected(c)) return 0L;
        long now = System.currentTimeMillis();
        Calendar next = Calendar.getInstance();
        next.set(Calendar.HOUR_OF_DAY, s.hour);
        next.set(Calendar.MINUTE, s.minute);
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        // 最多向后找 62 天（覆盖春节/国庆最长连休以及普通星期循环）
        for (int i = 0; i < 62; i++) {
            if (next.getTimeInMillis() > now + 10_000L && isDaySelected(c, next)) {
                return next.getTimeInMillis();
            }
            next.add(Calendar.DAY_OF_MONTH, 1);
        }
        return 0L;
    }

    /** 简短的执行日规则描述，如「每天」「工作日」「周一、三、五」。 */
    public static String dayFilterSummary(Context c) {
        if (isWorkdayOnly(c)) return "工作日";
        boolean[] wd = getWeekDays(c);
        String[] names = {"一", "二", "三", "四", "五", "六", "日"};
        int cnt = 0;
        StringBuilder sb = new StringBuilder("周");
        for (int i = 0; i < 7; i++) {
            if (wd[i]) {
                if (cnt > 0) sb.append('、');
                sb.append(names[i]);
                cnt++;
            }
        }
        if (cnt == 0) return "未选星期";
        if (cnt == 7) return "每天";
        return sb.toString();
    }

    /** 所有已开启时间点中最早的一次触发时间；总开关关闭或无可用时间点返回 0。 */
    public static long computeNextTrigger(Context c) {
        if (!isEnabled(c)) return 0L;
        long best = 0L;
        for (ScheduleSlot s : getScheduleSlots(c)) {
            if (!s.enabled) continue;
            long t = nextTriggerForSlot(c, s);
            if (t <= 0L) continue;
            if (best == 0L || t < best) best = t;
        }
        return best;
    }

    public static String formatDateTime(long millis) {
        if (millis <= 0) return "--";
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(millis);
        String[] weekNames = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
        String w = weekNames[cal.get(Calendar.DAY_OF_WEEK) - 1];
        return new SimpleDateFormat("MM月dd日", Locale.getDefault()).format(new Date(millis))
                + " " + w + " " + new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(millis));
    }
    // ---------------- 自动 OLED 护屏（全机型默认开启） ----------------
    public static boolean isAutoOledGuard(Context c) {
        return sp(c).getBoolean(KEY_AUTO_OLED_GUARD, true);
    }

    public static void setAutoOledGuard(Context c, boolean v) {
        sp(c).edit().putBoolean(KEY_AUTO_OLED_GUARD, v).apply();
    }

    public static int getOledGuardLeadMin(Context c) {
        int m = sp(c).getInt(KEY_OLED_GUARD_LEAD_MIN, 60);
        if (m != 30 && m != 60 && m != 90 && m != 120) m = 60;
        return m;
    }

    public static void setOledGuardLeadMin(Context c, int m) {
        if (m != 30 && m != 60 && m != 90 && m != 120) m = 60;
        sp(c).edit().putInt(KEY_OLED_GUARD_LEAD_MIN, m).apply();
    }

    /** 用户对某个「下次触发时刻」手动退出了护屏，本周期内不再自动重开；下次触发时间变化后自动失效。 */
    public static long getOledGuardSuppressNext(Context c) {
        return sp(c).getLong(KEY_OLED_GUARD_SUPPRESS_NEXT, 0L);
    }

    public static void setOledGuardSuppressNext(Context c, long nextTrigger) {
        sp(c).edit().putLong(KEY_OLED_GUARD_SUPPRESS_NEXT, nextTrigger).apply();
    }
}
