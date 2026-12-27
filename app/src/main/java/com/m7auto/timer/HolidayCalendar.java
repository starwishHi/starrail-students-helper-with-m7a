package com.m7auto.timer;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * 国内法定节假日与调休日判断。
 * 数据来源：国务院历年节假日安排（整理自开源数据 NateScarlet/holiday-cn，MIT License）。
 * 内置 2026 与 2027 年完整放假与调休补班安排（断网兜底）；支持联网自动拉取最新年度安排，或手动导入 JSON。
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

    /** 优先级：内置表 < 联网更新表 < 手动导入表（手动导入可覆盖一切）。 */
    private static Map<String, String[]> mergedMap(Context c) {
        Map<String, String[]> merged = new HashMap<>(BUILTIN);
        merged.putAll(parseRaw(Prefs.sp(c).getString(Prefs.KEY_ONLINE_HOLIDAYS, "")));
        merged.putAll(parseRaw(Prefs.sp(c).getString(Prefs.KEY_CUSTOM_HOLIDAYS, "")));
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

    private static final String[] MIRROR_BASES = {
            "https://cdn.jsdelivr.net/gh/NateScarlet/holiday-cn@master/",
            "https://fastly.jsdelivr.net/gh/NateScarlet/holiday-cn@master/",
            "https://raw.githubusercontent.com/NateScarlet/holiday-cn/master/"
    };

    /** 当前节假日合并表覆盖了哪些年份（如 "2026、2027"）。 */
    public static String coveredYearsText(Context c) {
        TreeSet<String> years = new TreeSet<>();
        for (String k : mergedMap(c).keySet()) {
            if (k.length() >= 4) years.add(k.substring(0, 4));
        }
        return String.join("、", years);
    }

    /**
     * 联网拉取今年与明年的最新官方放假/调休安排（同步阻塞，请在子线程调用）。
     * 多个镜像依次回退；404 视为「官方尚未公布该年份」，自动跳过而不报错。
     * 至少成功一年即写入配置并重排闹钟；全部失败时抛异常且不改动原数据。
     */
    public static String updateFromNetwork(Context c) throws Exception {
        int thisYear = Calendar.getInstance().get(Calendar.YEAR);
        int[] years = {thisYear, thisYear + 1};
        Map<String, String[]> existingOnline = parseRaw(
                Prefs.sp(c).getString(Prefs.KEY_ONLINE_HOLIDAYS, ""));
        Map<String, String[]> pending = new HashMap<>();

        List<String> okNotes = new ArrayList<>();
        List<String> unpublished = new ArrayList<>();
        List<String> failNotes = new ArrayList<>();
        int successCount = 0;

        for (int year : years) {
            StringBuilder errDetail = new StringBuilder();
            boolean publishedNotFound = false;
            for (String base : MIRROR_BASES) {
                HttpURLConnection conn = null;
                try {
                    URL url = new URL(base + year + ".json");
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(8000);
                    conn.setRequestProperty("User-Agent", "BengtieRescue-App");
                    conn.setRequestProperty("Accept", "application/json");
                    conn.setInstanceFollowRedirects(true);
                    int code = conn.getResponseCode();
                    if (code == 404) {
                        publishedNotFound = true;
                        break; // 上游尚未发布该年度文件，换镜像也没用
                    }
                    if (code != 200) {
                        errDetail.append(code).append(' ');
                        continue;
                    }
                    String body = readUtf8(conn.getInputStream(), 1024 * 1024);
                    Map<String, String[]> parsed = parseDaysJsonToMap(body);
                    // 清掉该年份旧的联网记录，用最新官方结果整年替换（防止上游删改日期后残留）
                    String prefix = year + "-";
                    for (String key : new ArrayList<>(existingOnline.keySet())) {
                        if (key.startsWith(prefix)) existingOnline.remove(key);
                    }
                    for (Map.Entry<String, String[]> e : parsed.entrySet()) {
                        if (e.getKey().startsWith(prefix)) pending.put(e.getKey(), e.getValue());
                    }
                    okNotes.add(year + " 年（" + parsed.size() + " 条）");
                    successCount++;
                    break;
                } catch (Throwable t) {
                    errDetail.append(t.getClass().getSimpleName()).append(' ');
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
            if (publishedNotFound) {
                unpublished.add(String.valueOf(year));
            } else if (okNotes.isEmpty() || !okNotes.get(okNotes.size() - 1).startsWith(year + " ")) {
                failNotes.add(year + " 年连接失败");
            }
        }

        if (successCount > 0) {
            // 合并进原有联网缓存（这样若只拉到了今年、明年失败也不会丢明年的缓存）
            Map<String, String[]> mergedOnline = new HashMap<>(existingOnline);
            mergedOnline.putAll(pending);
            Prefs.sp(c).edit()
                    .putString(Prefs.KEY_ONLINE_HOLIDAYS, serializeRaw(mergedOnline))
                    .putLong(Prefs.KEY_HOLIDAY_LAST_UPDATE, System.currentTimeMillis())
                    .apply();
            AlarmScheduler.schedule(c);
        }

        StringBuilder msg = new StringBuilder();
        if (okNotes.isEmpty() && unpublished.size() == years.length) {
            throw new IllegalStateException("节假日数据源暂无可用的年度文件，请稍后再试");
        }
        if (okNotes.isEmpty()) {
            throw new IllegalStateException("联网获取失败（请检查网络或稍后重试）：" + String.join("、", failNotes));
        }
        msg.append("联网更新成功：已更新 ").append(String.join("、", okNotes));
        if (!unpublished.isEmpty()) {
            msg.append("；").append(String.join("、", unpublished)).append(" 年官方尚未公布（年底会自动重试）");
        }
        if (!failNotes.isEmpty()) {
            msg.append("；另注：").append(String.join("、", failNotes)).append("，保留了原有缓存");
        }
        return msg.toString();
    }

    private static String serializeRaw(Map<String, String[]> map) {
        StringBuilder sb = new StringBuilder();
        List<String> keys = new ArrayList<>(map.keySet());
        Collections.sort(keys);
        for (String k : keys) {
            String[] v = map.get(k);
            if (sb.length() > 0) sb.append(';');
            sb.append(k).append('|').append(v[0]).append('|').append(v[1]);
        }
        return sb.toString();
    }

    private static Map<String, String[]> parseDaysJsonToMap(String jsonText) throws Exception {
        JSONObject root = new JSONObject(jsonText.trim());
        JSONArray days = root.getJSONArray("days");
        Map<String, String[]> out = new HashMap<>();
        SimpleDateFormat strict = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        strict.setLenient(false);
        for (int i = 0; i < days.length(); i++) {
            JSONObject o = days.getJSONObject(i);
            String date = o.getString("date").trim();
            Date parsed = strict.parse(date);
            Calendar cal = Calendar.getInstance();
            cal.setTime(parsed);
            int year = cal.get(Calendar.YEAR);
            if (year < 2000 || year > 2100) throw new IllegalArgumentException("日期年份异常：" + date);
            boolean off = o.optBoolean("isOffDay", true);
            String name = o.optString("name", "节假日").replace("|", "").replace(";", "").trim();
            if (name.isEmpty()) name = "节假日";
            out.put(date, new String[]{off ? "1" : "0", name});
        }
        if (out.isEmpty()) throw new IllegalArgumentException("days 数组为空");
        return out;
    }

    private static String readUtf8(InputStream is, int maxBytes) throws Exception {
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] tmp = new byte[4096];
            int n, total = 0;
            while ((n = is.read(tmp)) != -1) {
                total += n;
                if (total > maxBytes) throw new IllegalArgumentException("响应内容过大");
                buf.write(tmp, 0, n);
            }
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try { is.close(); } catch (Throwable ignored) {}
        }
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
