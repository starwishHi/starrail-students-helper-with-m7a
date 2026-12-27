package com.m7auto.timer;

import android.content.Context;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class LogStore {
    private static final String KEY_LOGS = "log_lines";
    private static final int MAX_LINES = 60;

    private LogStore() {}

    public static synchronized void add(Context c, String message) {
        String stamp = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(new Date());
        String old = Prefs.sp(c).getString(KEY_LOGS, "");
        String line = stamp + "  " + message.replace("\n", " ");
        StringBuilder sb = new StringBuilder(line);
        if (old != null && !old.isEmpty()) {
            sb.append('\n').append(old);
        }
        String[] lines = sb.toString().split("\n");
        StringBuilder trimmed = new StringBuilder();
        for (int i = 0; i < lines.length && i < MAX_LINES; i++) {
            if (trimmed.length() > 16000) break;
            if (i > 0) trimmed.append('\n');
            trimmed.append(lines[i]);
        }
        Prefs.sp(c).edit().putString(KEY_LOGS, trimmed.toString()).apply();
    }

    public static synchronized String get(Context c) {
        String s = Prefs.sp(c).getString(KEY_LOGS, "");
        return s == null || s.isEmpty() ? "暂无运行记录。配置好权限后可点击「立即测试一次」验证。" : s;
    }

    public static synchronized void clear(Context c) {
        Prefs.sp(c).edit().remove(KEY_LOGS).apply();
    }
}
