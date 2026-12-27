package com.m7auto.timer;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 规则的导入与导出（JSON 格式），先完整校验再一次性落盘，避免导入坏文件破坏现有配置。
 */
public final class ConfigCodec {
    private static final String FORMAT_TAG = "m7auto-timer-rules";

    private ConfigCodec() {}

    public static String toJson(Context c) {
        try {
            JSONObject root = new JSONObject();
            root.put("format", FORMAT_TAG);
            root.put("version", 1);
            root.put("enabled", Prefs.isEnabled(c));

            JSONArray slotsArr = new JSONArray();
            for (Prefs.ScheduleSlot s : Prefs.getScheduleSlots(c)) {
                JSONObject o = new JSONObject();
                o.put("hour", s.hour);
                o.put("minute", s.minute);
                o.put("enabled", s.enabled);
                slotsArr.put(o);
            }
            root.put("slots", slotsArr);
            root.put("packageName", Prefs.getTargetPackage(c));
            root.put("keywords", Prefs.getKeywordsRaw(c));
            root.put("timeoutSec", Prefs.getTimeoutSec(c));
            root.put("autoHomeTab", Prefs.isAutoHomeTab(c));
            root.put("autoScreenOffOnDone", Prefs.isAutoScreenOffOnDone(c));
            root.put("preSteps", Prefs.getPreSteps(c));
            root.put("postSteps", Prefs.getPostSteps(c));
            boolean[] wd = Prefs.getWeekDays(c);
            JSONArray wdArr = new JSONArray();
            for (boolean b : wd) wdArr.put(b);
            root.put("weekDays", wdArr);
            root.put("workdayOnly", Prefs.isWorkdayOnly(c));
            return root.toString(2);
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static void applyJson(Context c, String jsonText) throws IllegalArgumentException {
        try {
            if (jsonText == null || jsonText.trim().isEmpty()) {
                throw new IllegalArgumentException("规则内容为空");
            }
            JSONObject root = new JSONObject(jsonText.trim());
            if (root.has("format") && !FORMAT_TAG.equals(root.optString("format"))) {
                throw new IllegalArgumentException("这不是本应用导出的规则文件（format 标识不匹配）");
            }

            // 先校验并解析到局部变量，全部通过后再写入 Prefs
            boolean enabled = root.optBoolean("enabled", Prefs.isEnabled(c));
            String pkg = root.optString("packageName", Prefs.getTargetPackage(c)).trim();
            if (pkg.isEmpty()) pkg = Prefs.DEFAULT_PACKAGE;

            String keywords = root.optString("keywords", Prefs.getKeywordsRaw(c)).trim();
            if (keywords.isEmpty()) keywords = Prefs.DEFAULT_KEYWORDS;

            int timeout = root.optInt("timeoutSec", Prefs.getTimeoutSec(c));
            if (timeout < 15 || timeout > 180) {
                throw new IllegalArgumentException("超时秒数必须在 15～180 之间，当前为：" + timeout);
            }
            boolean autoHome = root.optBoolean("autoHomeTab", Prefs.isAutoHomeTab(c));
            boolean autoScreenOff = root.optBoolean("autoScreenOffOnDone", Prefs.isAutoScreenOffOnDone(c));
            String preSteps = root.optString("preSteps", "");
            String postSteps = root.optString("postSteps", "");

            boolean[] weekDays = Prefs.getWeekDays(c);
            if (root.has("weekDays")) {
                JSONArray wa = root.getJSONArray("weekDays");
                if (wa.length() != 7) throw new IllegalArgumentException("weekDays 必须是包含 7 个布尔值的数组（周一到周日）");
                for (int i = 0; i < 7; i++) weekDays[i] = wa.getBoolean(i);
            }
            boolean workdayOnly = root.optBoolean("workdayOnly", Prefs.isWorkdayOnly(c));

            List<Prefs.ScheduleSlot> slots = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            if (root.has("slots")) {
                Object rawSlots = root.get("slots");
                if (!(rawSlots instanceof JSONArray)) {
                    throw new IllegalArgumentException("slots 字段必须是数组");
                }
                JSONArray arr = (JSONArray) rawSlots;
                for (int i = 0; i < arr.length() && slots.size() < Prefs.MAX_SLOTS; i++) {
                    JSONObject o = arr.getJSONObject(i);
                    int h = o.getInt("hour");
                    int m = o.getInt("minute");
                    if (h < 0 || h > 23 || m < 0 || m > 59) {
                        throw new IllegalArgumentException("时间点超出有效范围：" + h + ":" + m);
                    }
                    String key = h + ":" + m;
                    if (!seen.contains(key)) {
                        seen.add(key);
                        slots.add(new Prefs.ScheduleSlot(h, m, o.optBoolean("enabled", true)));
                    }
                }
            } else if (root.has("hour") && root.has("minute")) {
                // 兼容手写简易规则
                int h = root.getInt("hour"), m = root.getInt("minute");
                if (h < 0 || h > 23 || m < 0 || m > 59) throw new IllegalArgumentException("hour/minute 超出范围");
                slots.add(new Prefs.ScheduleSlot(h, m, true));
            }

            if (slots.isEmpty()) {
                throw new IllegalArgumentException("规则中至少需要一个有效的定时时间点（slots 为空）");
            }

            c.getApplicationContext().getSharedPreferences("m7_prefs", Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(Prefs.KEY_ENABLED, enabled)
                    .putString(Prefs.KEY_SLOTS, serializeSlots(slots))
                    .putString(Prefs.KEY_PACKAGE, pkg)
                    .putString(Prefs.KEY_KEYWORDS, keywords)
                    .putInt(Prefs.KEY_TIMEOUT, timeout)
                    .putBoolean(Prefs.KEY_AUTO_HOME, autoHome)
                    .putBoolean(Prefs.KEY_AUTO_SCREEN_OFF_DONE, autoScreenOff)
                    .putString(Prefs.KEY_PRE_STEPS, preSteps)
                    .putString(Prefs.KEY_POST_STEPS, postSteps)
                    .apply();

            Prefs.saveDayFilter(c, weekDays, workdayOnly);
            AlarmScheduler.schedule(c);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("JSON 解析失败：" + e.getMessage());
        }
    }

    private static String serializeSlots(List<Prefs.ScheduleSlot> slots) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < slots.size(); i++) {
            Prefs.ScheduleSlot s = slots.get(i);
            if (i > 0) sb.append(';');
            sb.append(s.hour).append(':').append(s.minute).append(':').append(s.enabled ? 1 : 0);
        }
        return sb.toString();
    }
}
