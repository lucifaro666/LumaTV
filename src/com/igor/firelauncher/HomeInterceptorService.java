package com.igor.firelauncher;

import android.accessibilityservice.AccessibilityService;
import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

public class HomeInterceptorService extends AccessibilityService {

    public static volatile HomeInterceptorService instance = null;
    public static volatile long pauseUntilMs = 0L;
    public static volatile int mainTaskId = -1;
    private long lastRedirectMs = 0L;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private View shieldView = null;
    private WindowManager wm = null;

    private final Runnable hideShield = new Runnable() {
        @Override
        public void run() {
            removeShield();
        }
    };

    private void showShield() {
        try {
            if (wm == null)
                wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (shieldView == null) {
                android.widget.FrameLayout box = new android.widget.FrameLayout(this);
                box.setBackgroundColor(Color.parseColor("#FF05070C"));
                android.widget.LinearLayout row = new android.widget.LinearLayout(this);
                row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                android.widget.ImageView logo = new android.widget.ImageView(this);
                logo.setImageResource(R.drawable.logo_luma);
                android.widget.LinearLayout.LayoutParams lLp = new android.widget.LinearLayout.LayoutParams(
                        (int) (40 * getResources().getDisplayMetrics().density),
                        (int) (40 * getResources().getDisplayMetrics().density));
                lLp.rightMargin = (int) (12 * getResources().getDisplayMetrics().density);
                row.addView(logo, lLp);
                android.widget.TextView tv = new android.widget.TextView(this);
                tv.setText("LumaTV");
                tv.setTextColor(Color.parseColor("#F1F5F9"));
                tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 28);
                tv.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
                row.addView(tv);
                android.widget.FrameLayout.LayoutParams tlp = new android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER);
                box.addView(row, tlp);
                shieldView = box;
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                lp.setTitle("IgorShield");
                wm.addView(shieldView, lp);
            }
            handler.removeCallbacks(hideShield);
            handler.postDelayed(hideShield, 6500);
        } catch (Exception e) {
            android.util.Log.e("IgorHome", "showShield failed: " + e);
            shieldView = null;
        }
    }

    public void removeShield() {
        try {
            handler.removeCallbacks(hideShield);
            if (shieldView != null && wm != null) {
                wm.removeView(shieldView);
                shieldView = null;
            }
        } catch (Exception ignored) {
            shieldView = null;
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    private void launchIgorHome() {
        // First try moveTaskToFront (uses normal REORDER_TASKS permission and bypasses
        // Android 9's 5s APP_SWITCH_DELAY)
        if (mainTaskId != -1) {
            try {
                android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
                if (am != null) {
                    am.moveTaskToFront(mainTaskId, 0);
                }
            } catch (Exception ignored) {
            }
        }
        Intent launch = new Intent(this, MainActivity.class);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent pi = PendingIntent.getActivity(this, 0, launch, flags);
            pi.send();
        } catch (Exception e) {
            try {
                startActivity(launch);
            } catch (Exception ignored) {
            }
        }
    }

    private final Runnable openQuickSettings = new Runnable() {
        @Override
        public void run() {
            longPressedHome = true;
            try {
                Intent qs = new Intent();
                qs.setClassName("com.amazon.tv.quicksettings.ui",
                        "com.amazon.tv.quicksettings.ui.StartQSUIActivity");
                qs.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(qs);
            } catch (Exception e) {
                performGlobalAction(GLOBAL_ACTION_POWER_DIALOG);
            }
        }
    };
    private boolean longPressedHome = false;

    private void launchTvLive() {
        Intent launch = new Intent(this, TvActivity.class);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            startActivity(launch);
        } catch (Exception ignored) {
        }
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event == null)
            return super.onKeyEvent(null);
        int code = event.getKeyCode();

        // Dedicated bottom TV button -> jump straight to Igor TV Live channels
        if (code == KeyEvent.KEYCODE_GUIDE
                || code == KeyEvent.KEYCODE_TV
                || code == KeyEvent.KEYCODE_TV_INPUT
                || code == KeyEvent.KEYCODE_DVR
                || code == KeyEvent.KEYCODE_BOOKMARK) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                launchTvLive();
            }
            return true;
        }

        // Top Mic button (Alexa disabled) -> instant 0ms jump to Igor TV Home
        if (code == KeyEvent.KEYCODE_VOICE_ASSIST
                || code == KeyEvent.KEYCODE_ASSIST
                || code == KeyEvent.KEYCODE_SEARCH) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                launchIgorHome();
            }
            return true;
        }

        if (code == KeyEvent.KEYCODE_HOME) {
            long now = System.currentTimeMillis();
            if (now >= pauseUntilMs) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (event.getRepeatCount() == 0) {
                        longPressedHome = false;
                        handler.removeCallbacks(openQuickSettings);
                        handler.postDelayed(openQuickSettings, 550);
                    }
                    return true;
                }
                if (event.getAction() == KeyEvent.ACTION_UP) {
                    handler.removeCallbacks(openQuickSettings);
                    if (!longPressedHome && !event.isCanceled()) {
                        lastRedirectMs = now;
                        launchIgorHome();
                    }
                    return true;
                }
            }
        }
        return super.onKeyEvent(event);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }
        CharSequence pkgCs = event.getPackageName();
        CharSequence clsCs = event.getClassName();
        if (pkgCs == null || clsCs == null)
            return;

        String pkg = pkgCs.toString();
        String cls = clsCs.toString();

        if ("com.igor.firelauncher".equals(pkg)) {
            if (System.currentTimeMillis() - lastRedirectMs > 800L) {
                removeShield();
            }
            return;
        }

        if (!"com.amazon.tv.launcher".equals(pkg))
            return;

        // Intercept ONLY Amazon's Home screen activity, never
        // Settings/QuickSettings/Search
        if (!cls.contains("HomeActivity"))
            return;

        long now = System.currentTimeMillis();
        if (now < pauseUntilMs)
            return;
        if (now - lastRedirectMs < 350L)
            return;
        lastRedirectMs = now;

        // Cover Amazon Home with a dark splash while Android completes
        // APP_SWITCH_DELAY_TIME
        showShield();
        launchIgorHome();
    }

    @Override
    public void onInterrupt() {
        removeShield();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (instance == this)
            instance = null;
        removeShield();
    }
}
