package com.m7auto.timer;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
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
 * 点亮屏幕并拉起目标应用（如三月七小助手 top.m7a），随后立即关闭自身。
 */
public class TrampolineActivity extends Activity {
    private final AtomicBoolean launched = new AtomicBoolean(false);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String targetPackage;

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
        String extra = getIntent() != null ? getIntent().getStringExtra("target_package") : null;
        targetPackage = (extra != null && !extra.trim().isEmpty()) ? extra.trim() : Prefs.getTargetPackage(this);

        handler.postDelayed(this::launchAndFinish, 1500L);
        try {
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && km.isKeyguardLocked()) {
                km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
                    @Override public void onDismissSucceeded() { launchAndFinish(); }
                    @Override public void onDismissCancelled() { launchAndFinish(); }
                    @Override public void onDismissError() { launchAndFinish(); }
                });
            } else {
                handler.post(this::launchAndFinish);
            }
        } catch (Throwable t) {
            handler.post(this::launchAndFinish);
        }
    }

    private void launchAndFinish() {
        if (!launched.compareAndSet(false, true)) return;
        boolean ok = RunForegroundService.launchTargetDirect(this, targetPackage);
        if (!ok) {
            LogStore.add(this, "未能找到目标应用：" + targetPackage + "，请确认已安装包名为该值的应用");
        }
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
