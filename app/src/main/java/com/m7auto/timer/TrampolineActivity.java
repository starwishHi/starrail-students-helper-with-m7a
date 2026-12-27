package com.m7auto.timer;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 透明中转 Activity：在息屏/锁屏或后台拉起受限时，帮助本应用短暂获得前台身份，
 * 点亮屏幕、请求解除锁屏并拉起目标应用（如三月七小助手 top.m7a），随后关闭自身。
 * 传入 extra "only_unlock" = true 时，仅负责解锁不拉起目标应用。
 */
public class TrampolineActivity extends Activity {
    private final AtomicBoolean launched = new AtomicBoolean(false);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String targetPackage;
    private boolean onlyUnlock = false;
    private int unlockPollCount = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        onlyUnlock = getIntent() != null && getIntent().getBooleanExtra("only_unlock", false);
        String extra = getIntent() != null ? getIntent().getStringExtra("target_package") : null;
        targetPackage = (extra != null && !extra.trim().isEmpty()) ? extra.trim() : Prefs.getTargetPackage(this);

        try {
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && km.isKeyguardLocked()) {
                km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
                    @Override public void onDismissSucceeded() { onUnlockDone(); }
                    @Override public void onDismissCancelled() { onUnlockDone(); }
                    @Override public void onDismissError() { onUnlockDone(); }
                });
            }
        } catch (Throwable ignored) {}

        if (onlyUnlock) {
            // 仅解锁模式：轮询等待锁屏解除，最长 2.5 秒自动退出，绝不拉起目标应用
            handler.postDelayed(this::checkOnlyUnlockDone, 250L);
        } else {
            handler.postDelayed(this::launchAndFinish, 1200L);
            if (!isKeyguardLocked()) handler.postDelayed(this::launchAndFinish, 200L);
        }
    }

    private boolean isKeyguardLocked() {
        try {
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            return km != null && km.isKeyguardLocked();
        } catch (Throwable t) {
            return false;
        }
    }

    private void checkOnlyUnlockDone() {
        unlockPollCount++;
        if (!isKeyguardLocked() || unlockPollCount >= 10) {
            finish();
            overridePendingTransition(0, 0);
        } else {
            handler.postDelayed(this::checkOnlyUnlockDone, 250L);
        }
    }

    private void onUnlockDone() {
        if (onlyUnlock) {
            handler.postDelayed(this::checkOnlyUnlockDone, 100L);
        } else {
            handler.postDelayed(this::launchAndFinish, 350L);
        }
    }

    private void launchAndFinish() {
        if (!launched.compareAndSet(false, true)) return;
        boolean ok = RunForegroundService.launchTargetDirect(this, targetPackage);
        if (!ok) {
            LogStore.add(this, "未能找到目标应用：" + targetPackage + "，请确认已安装包名为该值的应用");
        }
        // 延迟 800ms 再关闭透明中转页，给目标应用窗口接手前台留出时间，避免闪回锁屏/桌面
        handler.postDelayed(() -> {
            finish();
            overridePendingTransition(0, 0);
        }, 800L);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
