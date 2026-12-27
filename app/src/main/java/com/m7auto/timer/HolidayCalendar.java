package com.m7auto.timer;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 国内法定节假日与调休日离线判断（零联网权限）。
 * 数据来源：国务院历年节假日安排（整理自开源数据 NateScarlet/holiday-cn，MIT License）。
 * 内置 2026 与 2027 年完整放假与调休补班安排；超出内置年份时可手动导入 holiday-cn 格式的 JSON 更新。
 */
public final class HolidayCalendar {
    // 紧凑编码：yyyy-MM-dd|isOffDay(1=放假,0=调休补班)|名称，分号分隔
    private static final String BUILTIN_RAW =
            "2026-01-01|1|元旦;2026-01-02|1|元旦;2026-01-03|1|元旦;2026-01-04|0|元旦;2026-02-14|0|春节;" +
            "2026-02-15|1|春节;2026-02-16|1|春节;2026-02-17|1|春节;2026-02-18|1|春节;2026-02-19|1|春节;" +
            "2026-02-20|1|春节;2026-02-21|1|春节;2026-02-22|1|春节;2026-02-23|1|春节;2026-02-28|0|春节;" +
            "2026-04-04|1|清明节;2026-04-05|1|清明节;2026-04-06|1|清明节;2026-05-01|1|劳动节;2026-05-02|1|劳动节;" +
            "2026-05-03|1|劳动节;2026-05-04|1|劳动节;2026-05-05|1|劳动节;2026-05-09|0|劳动节;2026-06-19|1|端午节;" +
            "2026-06-20|1|端午节;2026-06-21|1|端午节;2026-09-20|0|国庆节;2026-09-25|1|中秋节;2026-09-26|1|中秋节;" +
            "2026-09-27|1|中秋节;2026-10-01|1|国庆节;2026-10-02|1|国庆节;2026-10-03|1|国庆节;2026-10-04|1|国庆节;" +
            "2026-10-05|1|国庆节;2026-10-06|1|国庆节;2026-10-07|1|国庆节;2026-10-10|0|国庆节;2027-01-01|1|元旦;" +
            "2027-01-02|1|元旦;2027-01-03|1|元旦;2027-01-31|0|春节;2027-02-05|1|春节;2027-02-06|1|春节;" +
            "2027-02-07|1|春节;2027-02-08|1|春节;2027-02-09|1|春节;2027-02-10|1|春节;2027-02-11|1|春节;" +
            "2027-02-12|1|春节;2027-02-13|1|春节;2027-02-14|0|春节;2027-04-03|1|清明节;2027-04-04|1|清明节;" +
            "2027-04-05|1|清明节;2027-05-01|1|劳动节;2027-05-02|1|劳动节;2027-05-03|1|劳动节;2027-05-04|1|劳动节;" +
            "2027-05-05|1|劳动节;2027-05-08|0|劳动节;2027-06-09|1|端午节;2027-09-15|1|中秋节;2027-09-26|0|国庆节;" +
            "2027-10-01|1|国庆节;2027-10-02|1|国庆节;2027-10-03|1|国庆节;2027-10-04|1|国庆节;2027-10-05|1|国庆节;" +
            "2027-10-06|1|国庆节;2027-10-07|1|国庆节;2027-10-09|0|国庆节";

    private static final Map<String, String[]> BUILTIN = parseRaw(BUILTIN_RAW);
    private static final SimpleDateFormat KEY_FMT = new SimpleDateFormat("yyyy-MM-dd", Locale.US);

    private HolidayCalendar() {}

    private static Map<String, String[]> parseRaw(String raw) {
        Map<String, String[]> map = new HashMap<>();
        if (raw == null || raw.trim().isEmpty()) return map;
        for (String item : raw.split(";")) {
            String[] parts = item.split("\\|");
            if (parts.length >= 3 && parts[0].matches("\\d{4}-\\d{2}-\\d{2}")) {
                map.put(parts[0], new String[]{parts[1], parts[2]});
            }
        }
        return map;
    }

    private static Map<String, String[]> mergedMap(Context c) {
        String customRaw = Prefs.sp(c).getString(Prefs.KEY_CUSTOM_HOLIDAYS, "");
        if (customRaw == null || customRaw.trim().isEmpty()) return BUILTIN;
        Map<String, String[]> merged = new HashMap<>(BUILTIN);
        merged.putAll(parseRaw(customRaw));
        return merged;
    }

    public static String dateKey(Calendar cal) {
        return KEY_FMT.format(cal.getTime());
    }

    /**
     * 判断给定日期是否为中国大陆官方工作日：
     * - 节假日/调休放假日（isOffDay=1）不是工作日；
     * - 调休补班的周末（isOffDay=0）是工作日；
     * - 未收录日期回退为周一至周五算工作日。
     */
    public static boolean isWorkday(Context c, Calendar dayCal) {
        String[] entry = mergedMap(c).get(dateKey(dayCal));
        if (entry != null) {
            return !"1".equals(entry[0]);
        }
        int dow = dayCal.get(Calendar.DAY_OF_WEEK);
        return dow != Calendar.SATURDAY && dow != Calendar.SUNDAY;
    }

    /** 说明某天为什么算/不算工作日（用于界面与日志展示）。 */
    public static String describeDay(Context c, Calendar dayCal) {
        String[] entry = mergedMap(c).get(dateKey(dayCal));
        int dow = dayCal.get(Calendar.DAY_OF_WEEK);
        boolean weekend = dow == Calendar.SATURDAY || dow == Calendar.SUNDAY;
        if (entry != null) {
            if ("1".equals(entry[0])) return entry[1] + "放假（非工作日）";
            return entry[1] + "调休补班（工作日）";
        }
        return weekend ? "周末" : "工作日";
    }

    /** 导入 holiday-cn 格式的年度节假日 JSON（先完整校验再合并写入），返回导入条数。 */
    public static int importHolidayJson(Context c, String jsonText) {
        try {
            JSONObject root = new JSONObject(jsonText.trim());
            JSONArray days = root.getJSONArray("days");
            StringBuilder buf = new StringBuilder();
            String existing = Prefs.sp(c).getString(Prefs.KEY_CUSTOM_HOLIDAYS, "");
            int count = 0;
            SimpleDateFormat strict = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            strict.setLenient(false);
            Map<String, String[]> additions = new HashMap<>();

            for (int i = 0; i < days.length(); i++) {
                JSONObject o = days.getJSONObject(i);
                String date = o.getString("date").trim();
                Date parsed = strict.parse(date);
                Calendar cal = Calendar.getInstance();
                cal.setTime(parsed);
                // 只接受 2000~2100 的合理日期
                int year = cal.get(Calendar.YEAR);
                if (year < 2000 || year > 2100) throw new IllegalArgumentException("日期年份超出合理范围：" + date);
                boolean off = o.optBoolean("isOffDay", true);
                String name = o.optString("name", "节假日").replace("|", "").replace(";", "").trim();
                if (name.isEmpty()) name = "节假日";
                additions.put(date, new String[]{off ? "1" : "0", name});
                count++;
            }
            if (count == 0) throw new IllegalArgumentException("JSON 的 days 数组为空，未导入任何节假日");

            Map<String, String[]> merged = new HashMap<>();
            String customRaw = Prefs.sp(c).getString(Prefs.KEY_CUSTOM_HOLIDAYS, "");
            if (customRaw != null && !customRaw.trim().isEmpty()) merged.putAll(parseRaw(customRaw));
            merged.putAll(additions);
            for (Map.Entry<String, String[]> e : merged.entrySet()) {
                if (buf.length() > 0) buf.append(';');
                buf.append(e.getKey()).append('|').append(e.getValue()[0]).append('|').append(e.getValue()[1]);
            }
            Prefs.sp(c).edit().putString(Prefs.KEY_CUSTOM_HOLIDAYS, buf.toString()).apply();
            AlarmScheduler.schedule(c);
            return count;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("节假日 JSON 解析失败：" + e.getMessage());
        }
    }
}
