package com.igor.firelauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.TransitionDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    public static final String PREFS = "igor_launcher_prefs";
    public static final String KEY_M3U_URL = "m3u_url";
    public static final String KEY_SHOW_TECH = "show_tech_info";
    public static final String KEY_BG_INTERVAL = "bg_interval_sec";
    public static final String KEY_BG_SOURCE = "bg_source";
    public static final String KEY_UNSPLASH_KEY = "unsplash_key";
    public static final String KEY_UNSPLASH_QUERY = "unsplash_query";
    public static final String KEY_JF_URL = "jellyfin_url";
    public static final String KEY_JF_TOKEN = "jellyfin_token";
    public static final String KEY_JF_USER = "jellyfin_user";
    public static final String KEY_STREMIO_AUTH = "stremio_auth_key";
    public static final String KEY_USER_HIDDEN_APPS = "user_hidden_apps";
    public static final String KEY_SHOW_WEATHER = "show_weather";
    public static final String KEY_WEATHER_LAT = "weather_lat";
    public static final String KEY_WEATHER_LON = "weather_lon";
    public static final String KEY_WEATHER_TEXT = "weather_text";
    public static final String KEY_WEATHER_TS = "weather_ts";
    public static final String KEY_APP_ORDER = "custom_app_order";
    public static final String KEY_SCREENSAVER_MIN = "screensaver_min";
    public static final String KEY_HOME_STANDBY_MIN = "home_standby_min";
    public static final String KEY_SLEEP_TIMER_MIN = "default_sleep_timer_min";
    public static final String KEY_TV_MODE = "tv_live_mode"; // auto | tuner | iptv
    public static final String USER_AGENT = "LumaTV/1.4.0";
    public static final String DEFAULT_M3U_URL = "builtin://italy";
    public static final String DEFAULT_JF_URL = "";
    public static final String DEFAULT_JF_TOKEN = "";
    public static final String DEFAULT_JF_USER = "";

    private static final List<String> PINNED_PACKAGES = Arrays.asList(
            "com.amazon.firebat",
            "com.amazon.amazonvideo.livingroom",
            "com.stremio.one",
            "org.jellyfin.androidtv",
            "com.amazon.firetv.youtube",
            "com.google.android.youtube.tv",
            "com.aurora.store");

    private static final Set<String> HIDDEN_PACKAGES = new HashSet<>(Arrays.asList(
            "com.igor.firelauncher",
            "com.amazon.tv.launcher",
            "com.amazon.firehomestarter",
            "com.google.android.tvlauncher",
            "com.google.android.apps.tv.launcherx",
            "com.android.settings",
            "org.liskovsoft.androidtv.rukeyboard"));

    private boolean isFireOsDevice = false;
    private boolean hasHardwareTunerDevice = false;

    private TextView clockView;
    private TextView dateView;
    private TextView weatherView;
    private ImageView bgImageView;
    private GridLayout appGrid;
    private int appTileW;
    private int appTileH;
    private int appGridGap;
    private LinearLayout continueSection;
    private LinearLayout continueRow;
    private FrameLayout saverOverlay;
    private LinearLayout saverClockBox;
    private TextView saverClockView;
    private TextView saverDateView;
    private boolean saverActive = false;
    private final java.util.Random rng = new java.util.Random();
    private Bitmap currentBgBitmap = null;
    private Bitmap pendingRecycleBgBitmap = null;
    private Runnable pendingRecycleBgTask = null;
    private final List<Bitmap> thumbBitmaps = new ArrayList<>();
    private final ExecutorService ioPool = Executors.newFixedThreadPool(2);
    private volatile boolean isBgFetching = false;
    private volatile boolean isActive = false;
    private long lastWeatherFailMs = 0L;
    private int cwGeneration = 0;

    private static class WatchItem {
        String title;
        String subtitle;
        String imageUrl;
        int progressPct; // 0..100
        String targetPkg;
        String itemId;
        String intentUri;

        WatchItem(String title, String subtitle, String imageUrl, int progressPct,
                String targetPkg, String itemId, String intentUri) {
            this.title = title;
            this.subtitle = subtitle;
            this.imageUrl = imageUrl;
            this.progressPct = progressPct;
            this.targetPkg = targetPkg;
            this.itemId = itemId;
            this.intentUri = intentUri;
        }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            handler.postDelayed(this, 15000);
        }
    };
    private final Runnable bgTick = new Runnable() {
        @Override
        public void run() {
            if (!isActive || saverActive)
                return;
            SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            int sec = prefs.getInt(KEY_BG_INTERVAL, 300);
            if (sec > 0) {
                fetchNextWallpaper(false);
                handler.postDelayed(this, sec * 1000L);
            }
        }
    };
    private final Runnable startSaverTask = new Runnable() {
        @Override
        public void run() {
            if (isActive && !saverActive) {
                showScreensaver();
            }
        }
    };
    private final Runnable homeStandbyTask = new Runnable() {
        @Override
        public void run() {
            if (!isActive) return;
            getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (HomeInterceptorService.instance != null) {
                HomeInterceptorService.instance.sleepDevice();
            }
        }
    };
    private final Runnable moveSaverTask = new Runnable() {
        @Override
        public void run() {
            if (!saverActive || saverClockBox == null) return;
            updateClock();
            DisplayMetrics dm = getResources().getDisplayMetrics();
            int maxX = Math.max(1, (dm.widthPixels / 4));
            int maxY = Math.max(1, (dm.heightPixels / 4));
            float tx = rng.nextInt(maxX * 2) - maxX;
            float ty = rng.nextInt(maxY * 2) - maxY;
            saverClockBox.animate().translationX(tx).translationY(ty).setDuration(900).start();
            handler.postDelayed(this, 45000L);
        }
    };

    private static class AppItem {
        String label;
        String pkg;
        Drawable icon;
        Drawable banner;
        Intent launchIntent;

        AppItem(String label, String pkg, Drawable icon, Drawable banner, Intent launchIntent) {
            this.label = label;
            this.pkg = pkg;
            this.icon = icon;
            this.banner = banner;
            this.launchIntent = launchIntent;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        isFireOsDevice = detectFireOs();
        hasHardwareTunerDevice = detectHardwareTuner();
        setContentView(buildUi());
    }

    private boolean detectFireOs() {
        if ("Amazon".equalsIgnoreCase(android.os.Build.MANUFACTURER)) {
            return true;
        }
        try {
            getPackageManager().getPackageInfo("com.amazon.tv.launcher", 0);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean detectHardwareTuner() {
        try {
            android.media.tv.TvInputManager tim =
                    (android.media.tv.TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
            if (tim == null) return false;
            List<android.media.tv.TvInputInfo> inputs = tim.getTvInputList();
            if (inputs == null) return false;
            for (android.media.tv.TvInputInfo info : inputs) {
                if (info == null) continue;
                if (info.getType() == android.media.tv.TvInputInfo.TYPE_TUNER
                        && !info.isPassthroughInput()) {
                    // Require hardware/system tuner (avoid virtual preview inputs like VLC)
                    String id = info.getId();
                    if (id != null && id.contains("/HW")) {
                        return true;
                    }
                    try {
                        ApplicationInfo ai = getPackageManager()
                                .getApplicationInfo(info.getServiceInfo().packageName, 0);
                        if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) {
                            return true;
                        }
                    } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    private List<android.media.tv.TvInputInfo> getExternalInputs() {
        List<android.media.tv.TvInputInfo> out = new ArrayList<>();
        try {
            android.media.tv.TvInputManager tim =
                    (android.media.tv.TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
            if (tim == null) return out;
            List<android.media.tv.TvInputInfo> all = tim.getTvInputList();
            if (all == null) return out;
            for (android.media.tv.TvInputInfo info : all) {
                if (info != null && info.isPassthroughInput() && info.getParentId() == null) {
                    out.add(info);
                }
            }
            Collections.sort(out, new Comparator<android.media.tv.TvInputInfo>() {
                @Override
                public int compare(android.media.tv.TvInputInfo a, android.media.tv.TvInputInfo b) {
                    String la = getInputDisplayName(a);
                    String lb = getInputDisplayName(b);
                    return la.compareToIgnoreCase(lb);
                }
            });
        } catch (Exception ignored) {}
        return out;
    }

    private String getInputDisplayName(android.media.tv.TvInputInfo info) {
        if (info == null) return "";
        try {
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                CharSequence custom = info.loadCustomLabel(this);
                if (custom != null && custom.length() > 0) return custom.toString();
            }
            CharSequence lbl = info.loadLabel(this);
            if (lbl != null && lbl.length() > 0) return lbl.toString();
        } catch (Exception ignored) {}
        return info.getId();
    }

    private void showHdmiInputsDialog() {
        final List<android.media.tv.TvInputInfo> inputs = getExternalInputs();
        if (inputs.isEmpty()) {
            Toast.makeText(this, "Nessun ingresso HDMI/esterno rilevato", Toast.LENGTH_SHORT).show();
            return;
        }
        android.media.tv.TvInputManager tim =
                (android.media.tv.TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        final String[] labels = new String[inputs.size()];
        for (int i = 0; i < inputs.size(); i++) {
            android.media.tv.TvInputInfo info = inputs.get(i);
            String name = getInputDisplayName(info);
            String dot = "○ ";
            if (tim != null) {
                try {
                    int st = tim.getInputState(info.getId());
                    if (st == android.media.tv.TvInputManager.INPUT_STATE_CONNECTED) {
                        dot = "● ";
                    } else if (st == android.media.tv.TvInputManager.INPUT_STATE_CONNECTED_STANDBY) {
                        dot = "◐ ";
                    }
                } catch (Exception ignored) {}
            }
            labels[i] = dot + name;
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Ingressi HDMI / Esterni")
                .setItems(labels, (d, which) -> {
                    android.media.tv.TvInputInfo picked = inputs.get(which);
                    try {
                        android.net.Uri uri = android.media.tv.TvContract
                                .buildChannelUriForPassthroughInput(picked.getId());
                        Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(intent);
                    } catch (Exception e) {
                        Toast.makeText(MainActivity.this,
                                "Impossibile aprire " + getInputDisplayName(picked),
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Chiudi", null)
                .show();
    }

    private boolean shouldUseNativeTuner() {
        String mode = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TV_MODE, "auto");
        if ("tuner".equals(mode)) return true;
        if ("iptv".equals(mode)) return false;
        return hasHardwareTunerDevice;
    }

    private void openLiveTv() {
        if (shouldUseNativeTuner()) {
            // 1. Prefer known native TV apps via Leanback launcher intent (avoids blank-URI channel scan on Sony TVX)
            String[] nativeTvPkgs = {
                    "com.sony.dtv.tvx",
                    "com.google.android.tv",
                    "org.droidtv.playtv",
                    "com.tcl.tv",
                    "com.mediatek.wwtv.tvcenter"
            };
            PackageManager pm = getPackageManager();
            for (String pkg : nativeTvPkgs) {
                try {
                    Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
                    if (i == null) i = pm.getLaunchIntentForPackage(pkg);
                    if (i != null) {
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(i);
                        return;
                    }
                } catch (Exception ignored) {}
            }
            // 2. Generic Android TV Channels URI fallback
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, android.media.tv.TvContract.Channels.CONTENT_URI);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return;
            } catch (Exception ignored) {}
        }
        startActivity(new Intent(MainActivity.this, TvActivity.class));
    }

    @Override
    protected void onResume() {
        super.onResume();
        isActive = true;
        HomeInterceptorService.pauseUntilMs = 0L;
        if (HomeInterceptorService.instance != null) {
            HomeInterceptorService.instance.removeShield();
        }
        updateClock();
        handler.removeCallbacks(clockTick);
        handler.postDelayed(clockTick, 15000);
        scheduleWallpaper();
        loadContinueWatchingAsync();
        loadWeatherAsync();
        resetSaverTimer();
        resetHomeStandbyTimer();
    }

    @Override
    protected void onPause() {
        super.onPause();
        isActive = false;
        handler.removeCallbacks(clockTick);
        handler.removeCallbacks(bgTick);
        handler.removeCallbacks(startSaverTask);
        handler.removeCallbacks(moveSaverTask);
        handler.removeCallbacks(homeStandbyTask);
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideScreensaver(false);
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (saverActive) {
            if (event.getAction() == android.view.KeyEvent.ACTION_UP) {
                hideScreensaver(true);
            }
            return true;
        }
        if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
            resetSaverTimer();
            resetHomeStandbyTimer();
        }
        return super.dispatchKeyEvent(event);
    }

    private void resetHomeStandbyTimer() {
        handler.removeCallbacks(homeStandbyTask);
        if (!isActive) return;
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        int mins = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_HOME_STANDBY_MIN, 20);
        if (mins > 0) {
            handler.postDelayed(homeStandbyTask, mins * 60L * 1000L);
        }
    }

    private void resetSaverTimer() {
        handler.removeCallbacks(startSaverTask);
        if (!isActive || saverActive) return;
        int mins = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_SCREENSAVER_MIN, 5);
        if (mins > 0) {
            handler.postDelayed(startSaverTask, mins * 60L * 1000L);
        }
    }

    private void showScreensaver() {
        if (saverOverlay == null) return;
        saverActive = true;
        handler.removeCallbacks(bgTick);
        releaseBgBitmap();
        updateClock();
        saverClockBox.setTranslationX(0f);
        saverClockBox.setTranslationY(0f);
        saverOverlay.setAlpha(0f);
        saverOverlay.setVisibility(View.VISIBLE);
        saverOverlay.animate().alpha(1f).setDuration(600).start();
        handler.removeCallbacks(moveSaverTask);
        handler.postDelayed(moveSaverTask, 45000L);
    }

    private void hideScreensaver(boolean resumeHome) {
        if (!saverActive) return;
        saverActive = false;
        handler.removeCallbacks(moveSaverTask);
        if (saverOverlay != null) {
            saverOverlay.setVisibility(View.GONE);
        }
        if (resumeHome && isActive) {
            scheduleWallpaper();
            resetSaverTimer();
            resetHomeStandbyTimer();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Release wallpaper and thumbnails when leaving home so apps/TV get maximum RAM
        releaseBgBitmap();
        releaseThumbBitmaps();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            releaseBgBitmap();
            releaseThumbBitmaps();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        releaseBgBitmap();
        releaseThumbBitmaps();
        ioPool.shutdownNow();
    }

    @Override
    public void onBackPressed() {
        // Keep home launcher open
    }

    private void releaseThumbBitmaps() {
        cwGeneration++;
        if (continueRow != null) {
            continueRow.removeAllViews();
        }
        for (Bitmap b : thumbBitmaps) {
            if (b != null && !b.isRecycled()) {
                b.recycle();
            }
        }
        thumbBitmaps.clear();
    }

    private void releaseBgBitmap() {
        if (pendingRecycleBgTask != null) {
            handler.removeCallbacks(pendingRecycleBgTask);
            pendingRecycleBgTask = null;
        }
        if (bgImageView != null) {
            bgImageView.setImageDrawable(null);
        }
        if (pendingRecycleBgBitmap != null) {
            if (!pendingRecycleBgBitmap.isRecycled()) {
                pendingRecycleBgBitmap.recycle();
            }
            pendingRecycleBgBitmap = null;
        }
        if (currentBgBitmap != null) {
            if (!currentBgBitmap.isRecycled()) {
                currentBgBitmap.recycle();
            }
            currentBgBitmap = null;
        }
    }

    private void scheduleWallpaper() {
        handler.removeCallbacks(bgTick);
        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int sec = prefs.getInt(KEY_BG_INTERVAL, 300);
        if (sec <= 0) {
            releaseBgBitmap();
            return;
        }
        if (currentBgBitmap == null) {
            fetchNextWallpaper(false);
        }
        handler.postDelayed(bgTick, sec * 1000L);
    }

    private void fetchNextWallpaper(final boolean showToast) {
        if (isBgFetching)
            return;
        isBgFetching = true;

        final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final String source = prefs.getString(KEY_BG_SOURCE, "picsum");
        final String apiKey = prefs.getString(KEY_UNSPLASH_KEY, "").trim();
        final String query = prefs.getString(KEY_UNSPLASH_QUERY, "landscape").trim();

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int rawW = Math.max(dm.widthPixels, dm.heightPixels);
        int rawH = Math.min(dm.widthPixels, dm.heightPixels);
        // Cap at 1280x720 RGB_565 (~1.8 MB RAM, ~55% less GPU memory than 1080p behind scrim)
        final int w = Math.min(rawW > 0 ? rawW : 1280, 1280);
        final int h = Math.min(rawH > 0 ? rawH : 720, 720);

        ioPool.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap decoded = null;
                try {
                    String imgUrl;
                    if ("unsplash".equals(source) && !apiKey.isEmpty()) {
                        String q = URLEncoder.encode(query.isEmpty() ? "landscape" : query, "UTF-8");
                        String apiUrl = "https://api.unsplash.com/photos/random?orientation=landscape&query="
                                + q + "&client_id=" + URLEncoder.encode(apiKey, "UTF-8");
                        JSONObject json = new JSONObject(httpGetJson(apiUrl, null));
                        String rawUrl = json.getJSONObject("urls").getString("raw");
                        imgUrl = rawUrl + "&w=" + w + "&h=" + h + "&fit=crop&fm=jpg&q=75";
                    } else {
                        imgUrl = "https://picsum.photos/" + w + "/" + h + "?random=" + System.currentTimeMillis();
                    }

                    HttpURLConnection imgConn = null;
                    InputStream is = null;
                    try {
                        imgConn = (HttpURLConnection) new URL(imgUrl).openConnection();
                        imgConn.setInstanceFollowRedirects(true);
                        imgConn.setConnectTimeout(8000);
                        imgConn.setReadTimeout(12000);
                        imgConn.setRequestProperty("User-Agent", USER_AGENT);
                        is = imgConn.getInputStream();

                        BitmapFactory.Options opts = new BitmapFactory.Options();
                        opts.inPreferredConfig = Bitmap.Config.RGB_565; // ~1.8MB at 1280x720
                        decoded = BitmapFactory.decodeStream(is, null, opts);
                    } finally {
                        try { if (is != null) is.close(); } catch (Exception ignored) {}
                        if (imgConn != null) imgConn.disconnect();
                    }
                } catch (final Exception e) {
                    if (showToast) {
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(MainActivity.this,
                                        "Errore caricamento sfondo", Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                }

                final Bitmap newBmp = decoded;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        isBgFetching = false;
                        if (newBmp == null)
                            return;
                        if (!isActive || saverActive || bgImageView == null) {
                            newBmp.recycle();
                            return;
                        }
                        if (pendingRecycleBgTask != null) {
                            handler.removeCallbacks(pendingRecycleBgTask);
                            pendingRecycleBgTask = null;
                        }
                        final Bitmap staleBmp = pendingRecycleBgBitmap;
                        pendingRecycleBgBitmap = null;

                        final Bitmap oldBmp = currentBgBitmap;
                        currentBgBitmap = newBmp;
                        Drawable newDraw = new BitmapDrawable(getResources(), newBmp);
                        if (oldBmp != null && !oldBmp.isRecycled()) {
                            Drawable oldDraw = new BitmapDrawable(getResources(), oldBmp);
                            TransitionDrawable td = new TransitionDrawable(new Drawable[] { oldDraw, newDraw });
                            td.setCrossFadeEnabled(false);
                            bgImageView.setImageDrawable(td);
                            td.startTransition(700);
                            pendingRecycleBgBitmap = oldBmp;
                            pendingRecycleBgTask = new Runnable() {
                                @Override
                                public void run() {
                                    pendingRecycleBgTask = null;
                                    if (pendingRecycleBgBitmap == oldBmp) {
                                        pendingRecycleBgBitmap = null;
                                    }
                                    if (oldBmp != currentBgBitmap && !oldBmp.isRecycled()) {
                                        oldBmp.recycle();
                                    }
                                }
                            };
                            handler.postDelayed(pendingRecycleBgTask, 850);
                        } else {
                            bgImageView.setAlpha(0f);
                            bgImageView.setImageDrawable(newDraw);
                            bgImageView.animate().alpha(1f).setDuration(600).start();
                        }
                        if (staleBmp != null && staleBmp != currentBgBitmap && staleBmp != oldBmp
                                && !staleBmp.isRecycled()) {
                            staleBmp.recycle();
                        }
                    }
                });
            }
        });
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private void updateClock() {
        Date now = new Date();
        SimpleDateFormat tf = new SimpleDateFormat("HH:mm", Locale.ITALIAN);
        SimpleDateFormat df = new SimpleDateFormat("EEE d MMM", Locale.ITALIAN);
        String tStr = tf.format(now);
        String d = df.format(now);
        String dStr = d.substring(0, 1).toUpperCase(Locale.ITALIAN) + d.substring(1);
        if (clockView != null) clockView.setText(tStr);
        if (dateView != null) dateView.setText(dStr);
        if (saverClockView != null) saverClockView.setText(tStr);
        if (saverDateView != null) saverDateView.setText(dStr);
    }

    private View buildUi() {
        FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundResource(R.drawable.bg_main);

        // Layer 0: Dynamic wallpaper (Picsum / Unsplash)
        bgImageView = new ImageView(this);
        bgImageView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        outer.addView(bgImageView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Layer 1: Dark readability scrim
        View scrim = new View(this);
        scrim.setBackgroundResource(R.drawable.scrim_overlay);
        outer.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Layer 2: Content
        ScrollView rootScroll = new ScrollView(this);
        rootScroll.setFillViewport(true);
        rootScroll.setBackgroundColor(Color.TRANSPARENT);
        rootScroll.setVerticalScrollBarEnabled(false);
        rootScroll.setClipChildren(false);
        rootScroll.setClipToPadding(false);
        outer.addView(rootScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(32), dp(18), dp(32), dp(24));
        root.setClipChildren(false);
        root.setClipToPadding(false);
        rootScroll.addView(root);

        // Compact single-line Header bar
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        headerLp.leftMargin = dp(4);
        headerLp.rightMargin = dp(4);
        headerLp.bottomMargin = dp(16);
        root.addView(header, headerLp);

        LinearLayout clockBox = new LinearLayout(this);
        clockBox.setOrientation(LinearLayout.HORIZONTAL);
        clockBox.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(clockBox, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Always-visible sleek LumaTV logo + wordmark
        ImageView logoIv = new ImageView(this);
        logoIv.setImageResource(R.drawable.logo_luma);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(28), dp(28));
        logoLp.rightMargin = dp(9);
        clockBox.addView(logoIv, logoLp);

        TextView brandLuma = new TextView(this);
        brandLuma.setText("Luma");
        brandLuma.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        brandLuma.setTextColor(Color.WHITE);
        brandLuma.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        brandLuma.setShadowLayer(8f, 0f, 2f, Color.parseColor("#CC000000"));
        clockBox.addView(brandLuma);

        TextView brandTv = new TextView(this);
        brandTv.setText("TV");
        brandTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        brandTv.setTextColor(Color.parseColor("#7DD3FC"));
        brandTv.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        brandTv.setShadowLayer(8f, 0f, 2f, Color.parseColor("#CC000000"));
        clockBox.addView(brandTv);

        View vDiv = new View(this);
        vDiv.setBackgroundColor(Color.parseColor("#55CBD5E1"));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(dp(1), dp(18));
        divLp.leftMargin = dp(14);
        divLp.rightMargin = dp(14);
        clockBox.addView(vDiv, divLp);

        clockView = new TextView(this);
        clockView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        clockView.setTextColor(Color.parseColor("#F8FAFC"));
        clockView.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clockView.setShadowLayer(8f, 0f, 2f, Color.parseColor("#CC000000"));
        clockBox.addView(clockView);

        TextView dotSep = new TextView(this);
        dotSep.setText("  ·  ");
        dotSep.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        dotSep.setTextColor(Color.parseColor("#94A3B8"));
        dotSep.setShadowLayer(6f, 0f, 1f, Color.parseColor("#CC000000"));
        clockBox.addView(dotSep);

        dateView = new TextView(this);
        dateView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dateView.setTextColor(Color.parseColor("#E2E8F0"));
        dateView.setLetterSpacing(0.03f);
        dateView.setShadowLayer(6f, 0f, 1f, Color.parseColor("#CC000000"));
        clockBox.addView(dateView);

        weatherView = new TextView(this);
        weatherView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        weatherView.setTextColor(Color.parseColor("#BAE6FD"));
        weatherView.setShadowLayer(6f, 0f, 1f, Color.parseColor("#CC000000"));
        weatherView.setPadding(dp(12), 0, 0, 0);
        String cachedWeather = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_WEATHER_TEXT, "");
        boolean showW = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SHOW_WEATHER, true);
        if (showW && !cachedWeather.isEmpty()) {
            weatherView.setText(cachedWeather);
            weatherView.setVisibility(View.VISIBLE);
        } else {
            weatherView.setVisibility(View.GONE);
        }
        clockBox.addView(weatherView);

        // Top right quick pills (clean, compact & platform-adaptive)
        if (!getExternalInputs().isEmpty()) {
            header.addView(makePill("Ingressi", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showHdmiInputsDialog();
                }
            }));
            View spacerIn = new View(this);
            header.addView(spacerIn, new LinearLayout.LayoutParams(dp(10), 1));
        }

        header.addView(makePill("Impostazioni", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSettingsMenu();
            }
        }));

        if (isFireOsDevice) {
            View spacer2 = new View(this);
            header.addView(spacer2, new LinearLayout.LayoutParams(dp(10), 1));

            header.addView(makePill("Amazon", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openAmazonHome();
                }
            }));
        }

        if (isFireOsDevice || HomeInterceptorService.instance != null) {
            View spacer3 = new View(this);
            header.addView(spacer3, new LinearLayout.LayoutParams(dp(10), 1));

            header.addView(makeIconPill(R.drawable.ic_power, "Spegni TV", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    sleepDeviceAndTv();
                }
            }));
        }

        // Unified 6-column app grid: fits all 6 icons symmetrically, wraps extras to
        // row 2+ (each tile includes 10dp soft Gaussian glow padding; -8dp horizontal overlap keeps 12dp visual gap)
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int visualGap = dp(12);
        appGridGap = -dp(8);
        int usableW = dm.widthPixels - dp(64) - visualGap * 5 - dp(20);
        appTileW = Math.max(dp(110), usableW / 6);
        appTileH = Math.round(appTileW * 9f / 16f);

        root.addView(makeSectionTitle("APP"));

        appGrid = new GridLayout(this);
        appGrid.setColumnCount(6);
        appGrid.setPadding(dp(4), dp(4), dp(4), dp(6));
        appGrid.setClipChildren(false);
        appGrid.setClipToPadding(false);
        root.addView(appGrid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View firstTile = populateAppGrid();

        // Section: Continua a guardare (shown automatically when Jellyfin or WatchNext
        // has items)
        continueSection = new LinearLayout(this);
        continueSection.setOrientation(LinearLayout.VERTICAL);
        continueSection.setVisibility(View.GONE);
        continueSection.setClipChildren(false);
        continueSection.setClipToPadding(false);
        LinearLayout.LayoutParams csLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        csLp.topMargin = dp(18);
        root.addView(continueSection, csLp);

        continueSection.addView(makeSectionTitle("CONTINUA A GUARDARE"));

        HorizontalScrollView cwScroll = new HorizontalScrollView(this);
        cwScroll.setHorizontalScrollBarEnabled(false);
        cwScroll.setClipChildren(false);
        cwScroll.setClipToPadding(false);
        continueSection.addView(cwScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        continueRow = new LinearLayout(this);
        continueRow.setOrientation(LinearLayout.HORIZONTAL);
        continueRow.setPadding(dp(4), dp(6), dp(8), dp(8));
        continueRow.setClipChildren(false);
        continueRow.setClipToPadding(false);
        cwScroll.addView(continueRow);

        // Layer 3: Ultra-lightweight built-in Ambient Clock Screensaver (pure black, burn-in safe)
        saverOverlay = new FrameLayout(this);
        saverOverlay.setBackgroundColor(Color.BLACK);
        saverOverlay.setVisibility(View.GONE);
        saverOverlay.setClickable(true);
        saverOverlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideScreensaver(true);
            }
        });
        saverClockBox = new LinearLayout(this);
        saverClockBox.setOrientation(LinearLayout.VERTICAL);
        saverClockBox.setGravity(Gravity.CENTER);
        saverClockView = new TextView(this);
        saverClockView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 68);
        saverClockView.setTextColor(Color.parseColor("#B0E2E8F0"));
        saverClockView.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        saverClockBox.addView(saverClockView);

        saverDateView = new TextView(this);
        saverDateView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        saverDateView.setTextColor(Color.parseColor("#807DD3FC"));
        saverDateView.setLetterSpacing(0.08f);
        saverDateView.setGravity(Gravity.CENTER);
        saverClockBox.addView(saverDateView);

        saverOverlay.addView(saverClockBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        outer.addView(saverOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        updateClock();
        if (firstTile != null) firstTile.requestFocus();
        return outer;
    }

    private View populateAppGrid() {
        if (appGrid == null) return null;
        appGrid.removeAllViews();
        List<AppItem> orderedApps = getOrderedVisibleApps();

        View tvCard = makeFullBleedTile(
                getResources().getDrawable(R.drawable.banner_tv, getTheme()),
                null,
                "TV Live",
                appTileW,
                appTileH,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openLiveTv();
                    }
                });
        appGrid.addView(tvCard, makeGridParams(appGridGap));

        int col = 1;
        for (AppItem item : orderedApps) {
            View card = makeBannerTile(item, appTileW, appTileH);
            int rightGap = (col % 6 == 5) ? 0 : appGridGap;
            appGrid.addView(card, makeGridParams(rightGap));
            col++;
        }
        return tvCard;
    }

    private List<String> loadSavedOrder() {
        List<String> order = new ArrayList<>();
        try {
            String raw = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_APP_ORDER, "");
            if (raw != null && !raw.isEmpty()) {
                org.json.JSONArray arr = new org.json.JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    String p = arr.optString(i, "");
                    if (!p.isEmpty()) order.add(p);
                }
            }
        } catch (Exception ignored) {}
        return order;
    }

    private void saveCustomOrder(List<String> pkgs) {
        org.json.JSONArray arr = new org.json.JSONArray();
        for (String p : pkgs) arr.put(p);
        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_APP_ORDER, arr.toString()).apply();
    }

    private List<AppItem> getOrderedVisibleApps() {
        List<AppItem> allApps = loadInstalledApps();
        Set<String> userHidden = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(KEY_USER_HIDDEN_APPS, new HashSet<String>());
        List<String> prefOrder = loadSavedOrder();
        if (prefOrder.isEmpty()) prefOrder = PINNED_PACKAGES;

        List<AppItem> ordered = new ArrayList<>();
        Set<String> added = new HashSet<>();
        for (String pkg : prefOrder) {
            if (userHidden.contains(pkg) || added.contains(pkg)) continue;
            for (AppItem item : allApps) {
                if (item.pkg.equals(pkg)) {
                    ordered.add(item);
                    added.add(pkg);
                    break;
                }
            }
        }
        for (AppItem item : allApps) {
            if (!added.contains(item.pkg) && !HIDDEN_PACKAGES.contains(item.pkg)
                    && !userHidden.contains(item.pkg)) {
                ordered.add(item);
                added.add(item.pkg);
            }
        }
        return ordered;
    }

    private GridLayout.LayoutParams makeGridParams(int rightMargin) {
        GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
        glp.setMargins(0, 0, rightMargin, dp(12));
        return glp;
    }

    private TextView makeSectionTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTextColor(Color.parseColor("#CBD5E1"));
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setLetterSpacing(0.14f);
        tv.setShadowLayer(6f, 0f, 1f, Color.parseColor("#CC000000"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        lp.bottomMargin = dp(6);
        tv.setLayoutParams(lp);
        return tv;
    }

    private View makeIconPill(int drawableRes, String desc, View.OnClickListener listener) {
        FrameLayout btn = new FrameLayout(this);
        btn.setPadding(dp(12), dp(8), dp(12), dp(8));
        btn.setBackgroundResource(R.drawable.pill_selector);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setContentDescription(desc);
        ImageView iv = new ImageView(this);
        iv.setImageResource(drawableRes);
        btn.addView(iv, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
        btn.setOnClickListener(listener);
        btn.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                v.animate().scaleX(hasFocus ? 1.08f : 1.0f)
                        .scaleY(hasFocus ? 1.08f : 1.0f).setDuration(100).start();
            }
        });
        return btn;
    }

    private void sleepDeviceAndTv() {
        if (HomeInterceptorService.instance != null && HomeInterceptorService.instance.sleepDevice()) {
            return;
        }
        try {
            Intent qs = new Intent();
            qs.setClassName("com.amazon.tv.quicksettings.ui",
                    "com.amazon.tv.quicksettings.ui.StartQSUIActivity");
            qs.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(qs);
        } catch (Exception e) {
            Toast.makeText(this, "Attiva Accessibilità LumaTV per lo standby diretto", Toast.LENGTH_SHORT).show();
        }
    }

    private TextView makePill(String label, View.OnClickListener listener) {
        TextView btn = new TextView(this);
        btn.setText(label);
        btn.setTextColor(Color.parseColor("#F1F5F9"));
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btn.setPadding(dp(16), dp(8), dp(16), dp(8));
        btn.setBackgroundResource(R.drawable.pill_selector);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setOnClickListener(listener);
        btn.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                v.animate().scaleX(hasFocus ? 1.05f : 1.0f)
                        .scaleY(hasFocus ? 1.05f : 1.0f).setDuration(100).start();
            }
        });
        return btn;
    }

    private void applyRoundedOutline(View v, final int radiusPx) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });
        v.setClipToOutline(true);
    }

    private int sampleDominantBg(Drawable icon) {
        if (icon == null)
            return Color.parseColor("#111827");
        try {
            Bitmap bmp = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            icon.setBounds(0, 0, 12, 12);
            icon.draw(c);
            int[] samples = {
                    bmp.getPixel(1, 1), bmp.getPixel(10, 1),
                    bmp.getPixel(1, 10), bmp.getPixel(10, 10),
                    bmp.getPixel(6, 1), bmp.getPixel(6, 10)
            };
            bmp.recycle();
            long r = 0, g = 0, b = 0, n = 0;
            for (int px : samples) {
                if (Color.alpha(px) > 180) {
                    r += Color.red(px);
                    g += Color.green(px);
                    b += Color.blue(px);
                    n++;
                }
            }
            if (n > 0) {
                return Color.rgb((int) (r / n), (int) (g / n), (int) (b / n));
            }
        } catch (Exception ignored) {
        }
        return Color.parseColor("#111827");
    }

    private View makeBannerTile(final AppItem item, int w, int h) {
        return makeFullBleedTile(
                item.banner,
                item.icon,
                item.label,
                w,
                h,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        launchApp(item);
                    }
                });
    }

    private static class GlowDrawable extends Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF rect = new android.graphics.RectF();
        private final float inset;
        private final float radius;

        GlowDrawable(int color, float blurRadius, float inset, float cornerRadius) {
            this.inset = inset;
            this.radius = cornerRadius;
            paint.setColor(color);
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setMaskFilter(new android.graphics.BlurMaskFilter(blurRadius, android.graphics.BlurMaskFilter.Blur.OUTER));
        }

        @Override
        public void draw(Canvas canvas) {
            android.graphics.Rect b = getBounds();
            rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset);
            canvas.drawRoundRect(rect, radius, radius, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private View makeFullBleedTile(Drawable banner, Drawable icon, String label,
            int w, int h, View.OnClickListener onClick) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER_HORIZONTAL);
        wrap.setFocusable(true);
        wrap.setClickable(true);
        wrap.setClipChildren(false);
        wrap.setClipToPadding(false);
        int glowPad = dp(10);
        wrap.setLayoutParams(new LinearLayout.LayoutParams(w + glowPad * 2, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout glowWrap = new FrameLayout(this);
        glowWrap.setLayoutParams(new LinearLayout.LayoutParams(w + glowPad * 2, h + glowPad * 2));
        glowWrap.setClipChildren(false);
        glowWrap.setClipToPadding(false);

        final View glowView = new View(this);
        glowView.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        glowView.setBackground(new GlowDrawable(Color.parseColor("#E638BDF8"), dp(9), glowPad, dp(12)));
        glowView.setVisibility(View.INVISIBLE);
        glowWrap.addView(glowView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout tile = new FrameLayout(this);
        FrameLayout.LayoutParams tileLp = new FrameLayout.LayoutParams(w, h, Gravity.CENTER);
        tile.setLayoutParams(tileLp);
        tile.setDuplicateParentStateEnabled(true);
        applyRoundedOutline(tile, dp(12));

        ImageView iv = new ImageView(this);
        if (banner != null) {
            iv.setImageDrawable(banner);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            tile.setBackgroundColor(sampleDominantBg(icon));
            iv.setImageDrawable(icon);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        // Crisp border overlay (bright blue glow on focus, subtle edge unfocused)
        final View border = new View(this);
        border.setBackgroundResource(R.drawable.tile_stroke_selector);
        border.setDuplicateParentStateEnabled(true);
        tile.addView(border, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        glowWrap.addView(tile);
        wrap.addView(glowWrap);

        final TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.parseColor("#CBD5E1"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setSingleLine(true);
        tv.setGravity(Gravity.CENTER);
        tv.setShadowLayer(6f, 0f, 1f, Color.parseColor("#CC000000"));
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                w, ViewGroup.LayoutParams.WRAP_CONTENT);
        tvLp.topMargin = dp(2);
        wrap.addView(tv, tvLp);

        wrap.setOnClickListener(onClick);
        wrap.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View view, boolean hasFocus) {
                glowView.setVisibility(hasFocus ? View.VISIBLE : View.INVISIBLE);
                view.animate()
                        .scaleX(hasFocus ? 1.07f : 1.0f)
                        .scaleY(hasFocus ? 1.07f : 1.0f)
                        .setDuration(110)
                        .start();
                tv.setTextColor(hasFocus ? Color.WHITE : Color.parseColor("#CBD5E1"));
                tv.setTypeface(hasFocus ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
        });
        return wrap;
    }

    private void launchApp(AppItem item) {
        try {
            if (item.launchIntent != null) {
                item.launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(item.launchIntent);
            }
        } catch (Exception e) {
            Toast.makeText(this, "Impossibile aprire " + item.label, Toast.LENGTH_SHORT).show();
        }
    }

    private String formatInterval(int sec) {
        if (sec <= 0)
            return "Off";
        if (sec < 60)
            return sec + " s";
        return (sec / 60) + " min";
    }

    private void showSettingsMenu() {
        final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final boolean showTech = prefs.getBoolean(KEY_SHOW_TECH, true);
        final int bgSec = prefs.getInt(KEY_BG_INTERVAL, 300);
        final String bgSrc = prefs.getString(KEY_BG_SOURCE, "picsum");
        final String srcLabel = "unsplash".equals(bgSrc) ? "Unsplash API" : "Picsum (Unsplash)";

        final boolean showWeather = prefs.getBoolean(KEY_SHOW_WEATHER, true);
        final int saverMin = prefs.getInt(KEY_SCREENSAVER_MIN, 5);
        final int standbyMin = prefs.getInt(KEY_HOME_STANDBY_MIN, 20);
        final int sleepMin = prefs.getInt(KEY_SLEEP_TIMER_MIN, 0);
        final String tvMode = prefs.getString(KEY_TV_MODE, "auto");
        final String tvModeLabel = "tuner".equals(tvMode) ? "Tuner TV nativo"
                : ("iptv".equals(tvMode) ? "Streaming IPTV"
                        : ("Auto (" + (hasHardwareTunerDevice ? "Tuner TV" : "IPTV") + ")"));

        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();

        labels.add("Libera RAM adesso");
        actions.add(this::freeRamNow);

        if (!getExternalInputs().isEmpty()) {
            labels.add("Ingressi HDMI / Esterni");
            actions.add(this::showHdmiInputsDialog);
        }

        labels.add("Sorgente TV Live: " + tvModeLabel);
        actions.add(this::showTvModeDialog);

        labels.add("Ordina app nella Home");
        actions.add(this::showReorderAppsDialog);

        labels.add("Gestisci app nella Home (Mostra/Nascondi)");
        actions.add(this::showManageAppsDialog);

        labels.add("Salvaschermo orologio: " + (saverMin <= 0 ? "Off" : saverMin + " min"));
        actions.add(this::showScreensaverDialog);

        labels.add("Standby automatico Home: " + (standbyMin <= 0 ? "Mai" : standbyMin + " min"));
        actions.add(this::showHomeStandbyDialog);

        if (!shouldUseNativeTuner()) {
            labels.add("Sleep Timer predefinito TV: " + (sleepMin <= 0 ? "Off" : sleepMin + " min"));
            actions.add(this::showDefaultSleepTimerDialog);
        }

        labels.add("Meteo in alto: " + (showWeather ? "ON" : "OFF"));
        actions.add(() -> {
            prefs.edit().putBoolean(KEY_SHOW_WEATHER, !showWeather).apply();
            if (weatherView != null) {
                weatherView.setVisibility(!showWeather ? View.VISIBLE : View.GONE);
            }
            if (!showWeather) loadWeatherAsync();
            Toast.makeText(MainActivity.this,
                    "Meteo: " + (!showWeather ? "attivo" : "nascosto"),
                    Toast.LENGTH_SHORT).show();
        });

        labels.add("Intervallo sfondo: " + formatInterval(bgSec));
        actions.add(this::showBgIntervalDialog);

        labels.add("Sorgente sfondo: " + srcLabel);
        actions.add(this::showBgSourceDialog);

        labels.add("Cambia sfondo adesso");
        actions.add(() -> fetchNextWallpaper(true));

        labels.add("Continua a guardare (Jellyfin)");
        actions.add(this::showJellyfinConfigDialog);

        labels.add("Continua a guardare (Stremio)");
        actions.add(this::showStremioManagerDialog);

        if (!shouldUseNativeTuner()) {
            labels.add("Lista TV M3U");
            actions.add(this::showM3uDialog);

            labels.add("Info video/audio nel banner: " + (showTech ? "ON" : "OFF"));
            actions.add(() -> {
                prefs.edit().putBoolean(KEY_SHOW_TECH, !showTech).apply();
                Toast.makeText(MainActivity.this,
                        "Info video/audio: " + (!showTech ? "attive" : "nascoste"),
                        Toast.LENGTH_SHORT).show();
            });
        }

        labels.add("Stato RAM e Spazio");
        actions.add(this::showSystemStatusDialog);

        labels.add("Ricarica app installate");
        actions.add(() -> {
            View f = populateAppGrid();
            if (f != null) f.requestFocus();
            loadContinueWatchingAsync();
        });

        if (isFireOsDevice) {
            labels.add("Wi-Fi e Rete");
            actions.add(() -> openDirectSettings("com.amazon.tv.settings.v2/.tv.network.NetworkActivity"));
            labels.add("Schermo e Audio");
            actions.add(() -> openDirectSettings("com.amazon.tv.settings.v2/.tv.display_sounds.DisplayAndSoundsActivity"));
            labels.add("Telecomando e Bluetooth");
            actions.add(() -> openDirectSettings(
                    "com.amazon.tv.settings.v2/.tv.controllers_bluetooth_devices.ControllersAndBluetoothActivity"));
            labels.add("Applicazioni Fire TV");
            actions.add(() -> openDirectSettings("com.amazon.tv.settings.v2/.tv.applications.ApplicationsActivity"));
            labels.add("La mia Fire TV");
            actions.add(() -> openDirectSettings("com.amazon.tv.settings.v2/.tv.device.DeviceActivity"));
            labels.add("Accessibilità");
            actions.add(() -> openDirectSettings("com.amazon.tv.settings.v2/.tv.accessibility.AccessibilityActivity"));
            labels.add("Apri Home Amazon (5 min)");
            actions.add(this::openAmazonHome);
        } else {
            labels.add("Wi-Fi e Rete");
            actions.add(() -> openAndroidSetting(android.provider.Settings.ACTION_WIFI_SETTINGS));
            labels.add("Schermo e Audio");
            actions.add(() -> openAndroidSetting(android.provider.Settings.ACTION_DISPLAY_SETTINGS));
            labels.add("Telecomando e Bluetooth");
            actions.add(() -> openAndroidSetting(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS));
            labels.add("Applicazioni");
            actions.add(() -> openAndroidSetting(android.provider.Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
            labels.add("Accessibilità");
            actions.add(() -> openAndroidSetting(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
            labels.add("Impostazioni di sistema");
            actions.add(() -> openAndroidSetting(android.provider.Settings.ACTION_SETTINGS));
        }

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Impostazioni LumaTV" + (isFireOsDevice ? "" : " (Android TV)"))
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .setNegativeButton("Chiudi", null)
                .show();
    }

    private void showTvModeDialog() {
        final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final String[] labels = new String[] {
                "Automatica (" + (hasHardwareTunerDevice ? "Tuner TV nativo" : "Streaming IPTV") + ")",
                "Tuner TV nativo (antenna / sat)",
                "Streaming IPTV integrato (ExoPlayer + M3U)"
        };
        final String[] vals = new String[] { "auto", "tuner", "iptv" };
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Sorgente TV Live")
                .setItems(labels, (d, which) -> {
                    prefs.edit().putString(KEY_TV_MODE, vals[which]).apply();
                    Toast.makeText(MainActivity.this, "TV Live: " + labels[which], Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void openAndroidSetting(String action) {
        try {
            Intent i = new Intent(action);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            try {
                Intent fallback = new Intent(android.provider.Settings.ACTION_SETTINGS);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(fallback);
            } catch (Exception ignored) {
                Toast.makeText(this, "Impostazioni non disponibili", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void showHomeStandbyDialog() {
        final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final String[] labels = new String[] { "10 minuti", "20 minuti", "30 minuti", "60 minuti", "Mai" };
        final int[] vals = new int[] { 10, 20, 30, 60, 0 };
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Standby automatico Home")
                .setItems(labels, (d, which) -> {
                    prefs.edit().putInt(KEY_HOME_STANDBY_MIN, vals[which]).apply();
                    resetHomeStandbyTimer();
                    Toast.makeText(MainActivity.this, "Standby Home: " + labels[which], Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void showReorderAppsDialog() {
        final List<AppItem> ordered = getOrderedVisibleApps();
        if (ordered.size() < 2) {
            Toast.makeText(this, "Servono almeno 2 app per riordinare", Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] labels = new String[ordered.size() + 1];
        for (int i = 0; i < ordered.size(); i++) {
            labels[i] = (i + 1) + ".  " + ordered.get(i).label;
        }
        labels[ordered.size()] = "↺ Ripristina ordine predefinito";

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Ordina app (scegli un'app)")
                .setItems(labels, (d, which) -> {
                    if (which == ordered.size()) {
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_APP_ORDER).apply();
                        View f = populateAppGrid();
                        if (f != null) f.requestFocus();
                        Toast.makeText(MainActivity.this, "Ordine ripristinato", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    showMoveSingleAppDialog(ordered, which);
                })
                .setNegativeButton("Chiudi", null)
                .show();
    }

    private void showMoveSingleAppDialog(final List<AppItem> ordered, final int index) {
        final AppItem picked = ordered.get(index);
        final String[] actions = new String[] {
                "↑ Sposta su",
                "↓ Sposta giù",
                "★ Metti in 1ª posizione"
        };
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(picked.label)
                .setItems(actions, (d, act) -> {
                    List<String> pkgs = new ArrayList<>();
                    for (AppItem a : ordered) pkgs.add(a.pkg);
                    if (act == 0 && index > 0) {
                        Collections.swap(pkgs, index, index - 1);
                    } else if (act == 1 && index < pkgs.size() - 1) {
                        Collections.swap(pkgs, index, index + 1);
                    } else if (act == 2 && index > 0) {
                        String p = pkgs.remove(index);
                        pkgs.add(0, p);
                    }
                    saveCustomOrder(pkgs);
                    populateAppGrid();
                    showReorderAppsDialog();
                })
                .setNegativeButton("Indietro", (d, w) -> showReorderAppsDialog())
                .show();
    }

    private void showScreensaverDialog() {
        final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final String[] labels = new String[] { "Disattivato", "2 minuti", "5 minuti", "10 minuti", "Avvia ora" };
        final int[] vals = new int[] { 0, 2, 5, 10, -1 };
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Salvaschermo orologio")
                .setItems(labels, (d, which) -> {
                    if (vals[which] == -1) {
                        showScreensaver();
                    } else {
                        prefs.edit().putInt(KEY_SCREENSAVER_MIN, vals[which]).apply();
                        resetSaverTimer();
                        Toast.makeText(MainActivity.this, "Salvaschermo: " + labels[which], Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void showDefaultSleepTimerDialog() {
        final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final String[] labels = new String[] { "Disattivato", "15 minuti", "30 minuti", "60 minuti", "90 minuti" };
        final int[] vals = new int[] { 0, 15, 30, 60, 90 };
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Sleep Timer predefinito TV Live")
                .setItems(labels, (d, which) -> {
                    prefs.edit().putInt(KEY_SLEEP_TIMER_MIN, vals[which]).apply();
                    Toast.makeText(MainActivity.this, "Sleep Timer TV: " + labels[which], Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void freeRamNow() {
        android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
        long beforeMb = 0;
        if (am != null) {
            android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            beforeMb = mi.availMem / (1024 * 1024);

            // Kill background processes of non-essential user apps
            List<AppItem> apps = loadInstalledApps();
            for (AppItem item : apps) {
                try {
                    am.killBackgroundProcesses(item.pkg);
                } catch (Exception ignored) {}
            }
            try {
                am.killBackgroundProcesses("com.amazon.venezia");
                am.killBackgroundProcesses("com.amazon.adep");
            } catch (Exception ignored) {}
        }
        // Release our own wallpaper & thumbnail cache & suggest GC
        releaseBgBitmap();
        releaseThumbBitmaps();
        try {
            java.io.File cacheDir = getCacheDir();
            if (cacheDir != null && cacheDir.isDirectory()) {
                java.io.File[] files = cacheDir.listFiles();
                if (files != null) {
                    for (java.io.File f : files) f.delete();
                }
            }
        } catch (Exception ignored) {}
        System.gc();

        long afterMb = beforeMb;
        if (am != null) {
            android.app.ActivityManager.MemoryInfo mi2 = new android.app.ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi2);
            afterMb = mi2.availMem / (1024 * 1024);
        }
        if (isActive && !saverActive) {
            scheduleWallpaper();
            loadContinueWatchingAsync();
        }
        Toast.makeText(this,
                "RAM disponibile: " + afterMb + " MB (prima: " + beforeMb + " MB)",
                Toast.LENGTH_LONG).show();
    }

    private void showManageAppsDialog() {
        final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final List<AppItem> apps = loadInstalledApps();
        final Set<String> hidden = new HashSet<>(prefs.getStringSet(KEY_USER_HIDDEN_APPS, new HashSet<String>()));
        final String[] names = new String[apps.size()];
        final boolean[] checked = new boolean[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            names[i] = apps.get(i).label;
            checked[i] = !hidden.contains(apps.get(i).pkg);
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("App visibili nella Home")
                .setMultiChoiceItems(names, checked, (d, which, isChecked) -> {
                    checked[which] = isChecked;
                })
                .setPositiveButton("Salva", (d, w) -> {
                    Set<String> nextHidden = new HashSet<>();
                    for (int i = 0; i < apps.size(); i++) {
                        if (!checked[i]) nextHidden.add(apps.get(i).pkg);
                    }
                    prefs.edit().putStringSet(KEY_USER_HIDDEN_APPS, nextHidden).apply();
                    View f = populateAppGrid();
                    if (f != null) f.requestFocus();
                    Toast.makeText(MainActivity.this, "Griglia app aggiornata", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Annulla", null)
                .show();
    }

    private void loadWeatherAsync() {
        final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_SHOW_WEATHER, true)) {
            if (weatherView != null) weatherView.setVisibility(View.GONE);
            return;
        }
        long lastTs = prefs.getLong(KEY_WEATHER_TS, 0L);
        String cached = prefs.getString(KEY_WEATHER_TEXT, "");
        if (!cached.isEmpty() && System.currentTimeMillis() - lastTs < 30L * 60L * 1000L) {
            if (weatherView != null) {
                weatherView.setText(cached);
                weatherView.setVisibility(View.VISIBLE);
            }
            return;
        }

        if (System.currentTimeMillis() - lastWeatherFailMs < 10L * 60L * 1000L) {
            return;
        }

        ioPool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String lat = prefs.getString(KEY_WEATHER_LAT, "");
                    String lon = prefs.getString(KEY_WEATHER_LON, "");
                    if (lat.isEmpty() || lon.isEmpty()) {
                        try {
                            JSONObject loc = new JSONObject(httpGetJson("https://get.geojs.io/v1/ip/geo.json", null));
                            lat = loc.getString("latitude");
                            lon = loc.getString("longitude");
                        } catch (Exception firstErr) {
                            JSONObject loc = new JSONObject(httpGetJson("https://ipapi.co/json/", null));
                            lat = String.valueOf(loc.getDouble("latitude"));
                            lon = String.valueOf(loc.getDouble("longitude"));
                        }
                        prefs.edit().putString(KEY_WEATHER_LAT, lat).putString(KEY_WEATHER_LON, lon).apply();
                    }
                    String wUrl = "https://api.open-meteo.com/v1/forecast?latitude=" + lat
                            + "&longitude=" + lon + "&current_weather=true";
                    JSONObject wJson = new JSONObject(httpGetJson(wUrl, null));
                    JSONObject cw = wJson.getJSONObject("current_weather");
                    long temp = Math.round(cw.getDouble("temperature"));
                    int wcode = cw.getInt("weathercode");
                    String icon = weatherIcon(wcode);
                    final String text = "·  " + icon + " " + temp + "°C";
                    lastWeatherFailMs = 0L;
                    prefs.edit()
                            .putString(KEY_WEATHER_TEXT, text)
                            .putLong(KEY_WEATHER_TS, System.currentTimeMillis())
                            .apply();
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (weatherView != null && prefs.getBoolean(KEY_SHOW_WEATHER, true)) {
                                weatherView.setText(text);
                                weatherView.setVisibility(View.VISIBLE);
                            }
                        }
                    });
                } catch (Exception ignored) {
                    lastWeatherFailMs = System.currentTimeMillis();
                }
            }
        });
    }

    private String weatherIcon(int code) {
        if (code == 0) return "☀";
        if (code <= 3) return "⛅";
        if (code <= 48) return "☁";
        if (code <= 67 || (code >= 80 && code <= 82)) return "🌧";
        if (code <= 77 || (code >= 85 && code <= 86)) return "❄";
        return "⛈";
    }

    private void showStremioManagerDialog() {
        final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final String existingAuth = prefs.getString(KEY_STREMIO_AUTH, "").trim();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(8));

        final EditText emailInput = new EditText(this);
        emailInput.setHint("Email Stremio (la password non viene salvata)");
        emailInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        emailInput.setSingleLine(true);
        box.addView(emailInput);

        final EditText passInput = new EditText(this);
        passInput.setHint("Password Stremio");
        passInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passInput.setSingleLine(true);
        box.addView(passInput);

        final EditText authInput = new EditText(this);
        authInput.setHint("Oppure incolla direttamente authKey");
        authInput.setText(existingAuth);
        authInput.setSingleLine(true);
        box.addView(authInput);

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Continua a guardare — Stremio")
                .setMessage(existingAuth.isEmpty()
                        ? "Collega il tuo account Stremio per sincronizzare automaticamente film e serie in sospeso."
                        : "Account Stremio collegato. Inserisci nuovi dati per aggiornare oppure premi Disconnetti.")
                .setView(box)
                .setNeutralButton("Disconnetti", (d, w) -> {
                    prefs.edit().remove(KEY_STREMIO_AUTH).apply();
                    loadContinueWatchingAsync();
                    Toast.makeText(MainActivity.this, "Stremio disconnesso", Toast.LENGTH_SHORT).show();
                })
                .setPositiveButton("Salva", (d, w) -> {
                    final String email = emailInput.getText().toString().trim();
                    final String pass = passInput.getText().toString();
                    final String auth = authInput.getText().toString().trim();
                    if (!email.isEmpty() && !pass.isEmpty()) {
                        loginStremioAsync(email, pass);
                    } else if (!auth.isEmpty()) {
                        prefs.edit().putString(KEY_STREMIO_AUTH, auth).apply();
                        loadContinueWatchingAsync();
                        Toast.makeText(MainActivity.this, "Stremio authKey salvata", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(MainActivity.this, "Inserisci Email+Password o authKey", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Annulla", null)
                .show();
    }

    private void loginStremioAsync(final String email, final String password) {
        ioPool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject body = new JSONObject();
                    body.put("type", "Login");
                    body.put("email", email);
                    body.put("password", password);
                    body.put("facebook", false);
                    String resp = httpPostJson("https://api.strem.io/api/login", body.toString());
                    JSONObject json = new JSONObject(resp);
                    JSONObject res = json.optJSONObject("result");
                    final String authKey = res != null ? res.optString("authKey", "") : "";
                    if (!authKey.isEmpty()) {
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                                .edit().putString(KEY_STREMIO_AUTH, authKey).apply();
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                loadContinueWatchingAsync();
                                Toast.makeText(MainActivity.this, "Stremio collegato!", Toast.LENGTH_SHORT).show();
                            }
                        });
                    } else {
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(MainActivity.this, "Login Stremio fallito", Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                } catch (Exception e) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this, "Errore connessione Stremio", Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        });
    }

    private String httpPostJson(String urlStr, String jsonBody) throws Exception {
        HttpURLConnection conn = null;
        BufferedReader br = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("User-Agent", USER_AGENT);
            byte[] bytes = jsonBody.getBytes("UTF-8");
            conn.setFixedLengthStreamingMode(bytes.length);
            java.io.OutputStream os = conn.getOutputStream();
            try {
                os.write(bytes);
                os.flush();
            } finally {
                os.close();
            }
            br = new BufferedReader(new InputStreamReader(conn.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            return sb.toString();
        } finally {
            try { if (br != null) br.close(); } catch (Exception ignored) {}
            if (conn != null) conn.disconnect();
        }
    }

    private void showJellyfinConfigDialog() {
        final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(8));

        final EditText urlInput = new EditText(this);
        urlInput.setHint("Server URL (es. http://192.168.1.10:8096)");
        urlInput.setText(prefs.getString(KEY_JF_URL, DEFAULT_JF_URL));
        urlInput.setSingleLine(true);
        box.addView(urlInput);

        final EditText tokenInput = new EditText(this);
        tokenInput.setHint("API Key Jellyfin");
        tokenInput.setText(prefs.getString(KEY_JF_TOKEN, DEFAULT_JF_TOKEN));
        tokenInput.setSingleLine(true);
        box.addView(tokenInput);

        final EditText userInput = new EditText(this);
        userInput.setHint("User ID (opzionale, auto se vuoto)");
        userInput.setText(prefs.getString(KEY_JF_USER, DEFAULT_JF_USER));
        userInput.setSingleLine(true);
        box.addView(userInput);

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Continua a guardare — Jellyfin")
                .setView(box)
                .setNeutralButton("Disattiva", (d, w) -> {
                    prefs.edit().putString(KEY_JF_URL, "").putString(KEY_JF_TOKEN, "").putString(KEY_JF_USER, "")
                            .apply();
                    loadContinueWatchingAsync();
                })
                .setPositiveButton("Salva", (d, w) -> {
                    String u = urlInput.getText().toString().trim().replaceAll("/+$", "");
                    String t = tokenInput.getText().toString().trim();
                    String uid = userInput.getText().toString().trim();
                    prefs.edit().putString(KEY_JF_URL, u).putString(KEY_JF_TOKEN, t).putString(KEY_JF_USER, uid)
                            .apply();
                    loadContinueWatchingAsync();
                    Toast.makeText(MainActivity.this, "Jellyfin aggiornato", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Annulla", null)
                .show();
    }

    private void loadContinueWatchingAsync() {
        final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final String jfUrl = prefs.getString(KEY_JF_URL, DEFAULT_JF_URL).trim();
        final String jfToken = prefs.getString(KEY_JF_TOKEN, DEFAULT_JF_TOKEN).trim();
        final String jfUserPref = prefs.getString(KEY_JF_USER, DEFAULT_JF_USER).trim();
        final int gen = ++cwGeneration;

        ioPool.execute(new Runnable() {
            @Override
            public void run() {
                final List<WatchItem> items = new ArrayList<>();
                final Set<String> seenKeys = new HashSet<>();

                // 1. Android TV WatchNext (if any app publishes it)
                try {
                    android.net.Uri uri = android.net.Uri.parse("content://android.media.tv/watch_next_program");
                    String[] proj = { "package_name", "title", "episode_title", "poster_art_uri",
                            "intent_uri", "last_playback_position_millis", "duration_millis" };
                    android.database.Cursor c = getContentResolver().query(uri, proj, null, null, null);
                    if (c != null) {
                        while (c.moveToNext() && items.size() < 12) {
                            String pkg = c.getString(0);
                            String title = c.getString(1);
                            String ep = c.getString(2);
                            String poster = c.getString(3);
                            String intentUri = c.getString(4);
                            long pos = c.getLong(5);
                            long dur = c.getLong(6);
                            int pct = (dur > 0) ? (int) Math.min(100, (pos * 100L) / dur) : 0;
                            if (title != null && !title.isEmpty()) {
                                items.add(
                                        new WatchItem(title, ep != null ? ep : "", poster, pct, pkg, null, intentUri));
                            }
                        }
                        c.close();
                    }
                } catch (Exception ignored) {
                }

                // 2. Jellyfin Resume + NextUp (Authorization: MediaBrowser Token="..." for
                // Jellyfin 12.x)
                if (!jfUrl.isEmpty() && !jfToken.isEmpty()) {
                    try {
                        String userId = jfUserPref;
                        if (userId.isEmpty()) {
                            String usersJson = httpGetJson(jfUrl + "/Users", jfToken);
                            org.json.JSONArray arr = new org.json.JSONArray(usersJson);
                            if (arr.length() > 0) {
                                userId = arr.getJSONObject(0).getString("Id");
                            }
                        }
                        if (!userId.isEmpty()) {
                            parseJellyfinList(jfUrl, jfToken,
                                    jfUrl + "/Users/" + userId + "/Items/Resume?Limit=8&MediaTypes=Video",
                                    items, seenKeys, "In sospeso");
                            parseJellyfinList(jfUrl, jfToken,
                                    jfUrl + "/Shows/NextUp?UserId=" + userId + "&Limit=8",
                                    items, seenKeys, "Prossimo episodio");
                        }
                    } catch (Exception ignored) {
                    }
                }

                // 3. Stremio Continue Watching (automatic via Stremio Cloud API if configured)
                final String stAuth = prefs.getString(KEY_STREMIO_AUTH, "").trim();
                if (!stAuth.isEmpty()) {
                    try {
                        JSONObject body = new JSONObject();
                        body.put("authKey", stAuth);
                        body.put("collection", "libraryItem");
                        body.put("all", true);
                        String resp = httpPostJson("https://api.strem.io/api/datastoreGet", body.toString());
                        JSONObject root = new JSONObject(resp);
                        org.json.JSONArray arr = root.optJSONArray("result");
                        if (arr != null) {
                            final List<JSONObject> cands = new ArrayList<>();
                            for (int i = 0; i < arr.length(); i++) {
                                JSONObject o = arr.optJSONObject(i);
                                if (o == null) continue;
                                if (o.optBoolean("removed", false) || o.optBoolean("temp", false)) continue;
                                String type = o.optString("type", "");
                                if (!"movie".equals(type) && !"series".equals(type)) continue;
                                JSONObject st = o.optJSONObject("state");
                                if (st == null) continue;
                                String lastW = st.optString("lastWatched", "");
                                if (lastW.isEmpty()) continue;
                                long off = st.optLong("timeOffset", 0);
                                long dur = st.optLong("duration", 0);
                                int flagged = st.optInt("flaggedWatched", 0);
                                boolean inProgress = (off > 0 && (dur <= 0 || off < (dur * 92L) / 100L));
                                boolean recentSeries = ("series".equals(type) && flagged == 0);
                                if (!inProgress && !recentSeries) continue;
                                cands.add(o);
                            }
                            Collections.sort(cands, new Comparator<JSONObject>() {
                                @Override
                                public int compare(JSONObject a, JSONObject b) {
                                    String la = a.optJSONObject("state") != null ? a.optJSONObject("state").optString("lastWatched", "") : "";
                                    String lb = b.optJSONObject("state") != null ? b.optJSONObject("state").optString("lastWatched", "") : "";
                                    return lb.compareTo(la);
                                }
                            });
                            for (int i = 0; i < cands.size() && i < 8; i++) {
                                JSONObject o = cands.get(i);
                                String id = o.optString("_id", "");
                                String name = o.optString("name", "");
                                String type = o.optString("type", "series");
                                if (id.isEmpty() || name.isEmpty()) continue;
                                JSONObject st = o.optJSONObject("state");
                                long off = st != null ? st.optLong("timeOffset", 0) : 0;
                                long dur = st != null ? st.optLong("duration", 0) : 0;
                                String vid = st != null ? st.optString("video_id", "") : "";
                                int pct = (dur > 0 && off > 0) ? (int) Math.min(100, (off * 100L) / dur) : 0;
                                String sub = "Stremio";
                                if ("series".equals(type) && vid.contains(":")) {
                                    String[] parts = vid.split(":");
                                    if (parts.length >= 3) {
                                        try {
                                            int sNum = Integer.parseInt(parts[1]);
                                            int eNum = Integer.parseInt(parts[2]);
                                            sub = String.format(Locale.ROOT, "Stremio • S%02dE%02d", sNum, eNum);
                                        } catch (Exception ignored) {}
                                    }
                                }
                                String img = id.startsWith("tt")
                                        ? "https://images.metahub.space/background/medium/" + id + "/img"
                                        : o.optString("poster", "");
                                String deepUri = "stremio:///detail/" + type + "/" + id
                                        + ("series".equals(type) && !vid.isEmpty() ? "/" + vid : "");
                                items.add(new WatchItem(name, sub, img, pct, "com.stremio.one", null, deepUri));
                            }
                        }
                    } catch (Exception ignored) {}
                }

                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != cwGeneration || !isActive) return;
                        renderContinueWatching(items, jfUrl, jfToken, gen);
                    }
                });
            }
        });
    }

    private String httpGetJson(String urlStr, String jfToken) throws Exception {
        HttpURLConnection conn = null;
        BufferedReader br = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            if (jfToken != null && !jfToken.isEmpty()) {
                conn.setRequestProperty("Authorization", "MediaBrowser Token=\"" + jfToken + "\"");
            }
            br = new BufferedReader(new InputStreamReader(conn.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null)
                sb.append(line);
            return sb.toString();
        } finally {
            try { if (br != null) br.close(); } catch (Exception ignored) {}
            if (conn != null) conn.disconnect();
        }
    }

    private void parseJellyfinList(String baseUrl, String token, String endpoint,
            List<WatchItem> out, Set<String> seenKeys, String fallbackSub) {
        try {
            JSONObject obj = new JSONObject(httpGetJson(endpoint, token));
            org.json.JSONArray arr = obj.optJSONArray("Items");
            if (arr == null)
                return;
            for (int i = 0; i < arr.length() && out.size() < 16; i++) {
                JSONObject it = arr.getJSONObject(i);
                String id = it.optString("Id", "");
                if (id.isEmpty() || seenKeys.contains(id))
                    continue;
                seenKeys.add(id);

                String name = it.optString("Name", "");
                String series = it.optString("SeriesName", "");
                int sNum = it.optInt("ParentIndexNumber", -1);
                int eNum = it.optInt("IndexNumber", -1);
                String title = !series.isEmpty() ? series : name;
                String sub = !series.isEmpty()
                        ? ((sNum > 0 && eNum > 0 ? String.format(Locale.ROOT, "S%02dE%02d • ", sNum, eNum) : "") + name)
                        : fallbackSub;
                int pct = 0;
                JSONObject ud = it.optJSONObject("UserData");
                if (ud != null) {
                    pct = (int) Math.round(ud.optDouble("PlayedPercentage", 0.0));
                }
                String parentBackdrop = it.optString("ParentBackdropItemId", "");
                String img = !parentBackdrop.isEmpty()
                        ? baseUrl + "/Items/" + parentBackdrop + "/Images/Backdrop/0?maxWidth=360&quality=80"
                        : baseUrl + "/Items/" + id + "/Images/Primary?maxWidth=360&quality=80";
                out.add(new WatchItem(title, sub, img, pct, "org.jellyfin.androidtv", id, null));
            }
        } catch (Exception ignored) {
        }
    }

    private void renderContinueWatching(List<WatchItem> items, String jfUrl, String jfToken, int gen) {
        if (continueSection == null || continueRow == null)
            return;
        for (Bitmap b : thumbBitmaps) {
            if (b != null && !b.isRecycled()) b.recycle();
        }
        thumbBitmaps.clear();
        continueRow.removeAllViews();
        if (items.isEmpty()) {
            continueSection.setVisibility(View.GONE);
            return;
        }
        continueSection.setVisibility(View.VISIBLE);
        int cwW = dp(184);
        int cwH = dp(104);
        for (final WatchItem item : items) {
            LinearLayout wrap = new LinearLayout(this);
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setFocusable(true);
            wrap.setClickable(true);
            wrap.setClipChildren(false);
            wrap.setClipToPadding(false);
            int cwGlowPad = dp(10);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(cwW + cwGlowPad * 2, ViewGroup.LayoutParams.WRAP_CONTENT);
            wlp.rightMargin = -dp(4);
            wrap.setLayoutParams(wlp);

            FrameLayout glowWrap = new FrameLayout(this);
            glowWrap.setLayoutParams(new LinearLayout.LayoutParams(cwW + cwGlowPad * 2, cwH + cwGlowPad * 2));
            glowWrap.setClipChildren(false);
            glowWrap.setClipToPadding(false);

            final View cwGlowView = new View(this);
            cwGlowView.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
            cwGlowView.setBackground(new GlowDrawable(Color.parseColor("#E638BDF8"), dp(9), cwGlowPad, dp(12)));
            cwGlowView.setVisibility(View.INVISIBLE);
            glowWrap.addView(cwGlowView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            FrameLayout tile = new FrameLayout(this);
            tile.setLayoutParams(new FrameLayout.LayoutParams(cwW, cwH, Gravity.CENTER));
            tile.setDuplicateParentStateEnabled(true);
            tile.setBackgroundColor(Color.parseColor("#CC0F172A"));
            applyRoundedOutline(tile, dp(12));

            final ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            if (item.progressPct > 0) {
                View track = new View(this);
                track.setBackgroundColor(Color.parseColor("#66000000"));
                FrameLayout.LayoutParams trLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(4), Gravity.BOTTOM);
                tile.addView(track, trLp);

                View bar = new View(this);
                bar.setBackgroundColor(Color.parseColor("#3B82F6"));
                int bw = Math.max(dp(8), (cwW * Math.min(100, item.progressPct)) / 100);
                FrameLayout.LayoutParams brLp = new FrameLayout.LayoutParams(bw, dp(4), Gravity.BOTTOM | Gravity.LEFT);
                tile.addView(bar, brLp);
            }

            View border = new View(this);
            border.setBackgroundResource(R.drawable.tile_stroke_selector);
            border.setDuplicateParentStateEnabled(true);
            tile.addView(border, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            glowWrap.addView(tile);
            wrap.addView(glowWrap);

            final TextView t1 = new TextView(this);
            t1.setText(item.title);
            t1.setTextColor(Color.parseColor("#F1F5F9"));
            t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            t1.setTypeface(Typeface.DEFAULT_BOLD);
            t1.setSingleLine(true);
            t1.setShadowLayer(6f, 0f, 1f, Color.parseColor("#CC000000"));
            LinearLayout.LayoutParams t1Lp = new LinearLayout.LayoutParams(cwW, ViewGroup.LayoutParams.WRAP_CONTENT);
            t1Lp.leftMargin = cwGlowPad;
            t1Lp.topMargin = dp(2);
            wrap.addView(t1, t1Lp);

            if (item.subtitle != null && !item.subtitle.isEmpty()) {
                TextView t2 = new TextView(this);
                t2.setText(item.subtitle);
                t2.setTextColor(Color.parseColor("#CBD5E1"));
                t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
                t2.setSingleLine(true);
                t2.setShadowLayer(6f, 0f, 1f, Color.parseColor("#CC000000"));
                LinearLayout.LayoutParams t2Lp = new LinearLayout.LayoutParams(cwW, ViewGroup.LayoutParams.WRAP_CONTENT);
                t2Lp.leftMargin = cwGlowPad;
                wrap.addView(t2, t2Lp);
            }

            wrap.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openWatchItem(item);
                }
            });
            wrap.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View view, boolean hasFocus) {
                    cwGlowView.setVisibility(hasFocus ? View.VISIBLE : View.INVISIBLE);
                    view.animate().scaleX(hasFocus ? 1.06f : 1.0f).scaleY(hasFocus ? 1.06f : 1.0f).setDuration(110)
                            .start();
                    t1.setTextColor(hasFocus ? Color.WHITE : Color.parseColor("#F1F5F9"));
                }
            });
            continueRow.addView(wrap);

            if (item.imageUrl != null && !item.imageUrl.isEmpty()) {
                loadThumbAsync(item.imageUrl, iv, jfUrl, jfToken, gen);
            }
        }
    }

    private void loadThumbAsync(final String imgUrl, final ImageView iv,
            final String jfUrl, final String jfToken, final int gen) {
        ioPool.execute(new Runnable() {
            @Override
            public void run() {
                if (gen != cwGeneration || !isActive) return;
                HttpURLConnection conn = null;
                try {
                    InputStream is;
                    if (imgUrl.startsWith("http")) {
                        conn = (HttpURLConnection) new URL(imgUrl).openConnection();
                        conn.setConnectTimeout(6000);
                        conn.setReadTimeout(8000);
                        if (jfToken != null && !jfToken.isEmpty()
                                && jfUrl != null && !jfUrl.isEmpty() && imgUrl.startsWith(jfUrl)) {
                            conn.setRequestProperty("Authorization", "MediaBrowser Token=\"" + jfToken + "\"");
                        }
                        is = conn.getInputStream();
                    } else {
                        is = getContentResolver().openInputStream(android.net.Uri.parse(imgUrl));
                    }
                    if (is == null) return;
                    // Read bytes once to calculate optimal inSampleSize (~360px wide max)
                    java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
                    is.close();
                    byte[] data = baos.toByteArray();

                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
                    int sample = 1;
                    while (bounds.outWidth / (sample * 2) >= 360) sample *= 2;

                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inPreferredConfig = Bitmap.Config.RGB_565;
                    opts.inSampleSize = sample;
                    final Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
                    if (bmp != null) {
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (gen != cwGeneration || !isActive) {
                                    bmp.recycle();
                                    return;
                                }
                                thumbBitmaps.add(bmp);
                                iv.setImageBitmap(bmp);
                            }
                        });
                    }
                } catch (Exception ignored) {
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        });
    }

    private void openWatchItem(WatchItem item) {
        try {
            if (item.intentUri != null && !item.intentUri.isEmpty()) {
                Intent i;
                if (item.intentUri.startsWith("intent://")) {
                    i = Intent.parseUri(item.intentUri, Intent.URI_INTENT_SCHEME);
                } else {
                    i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(item.intentUri));
                    if (item.targetPkg != null) i.setPackage(item.targetPkg);
                }
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return;
            }
        } catch (Exception ignored) {
        }
        if ("org.jellyfin.androidtv".equals(item.targetPkg)
                && item.itemId != null && !item.itemId.isEmpty()) {
            try {
                Intent i = new Intent();
                i.setClassName("org.jellyfin.androidtv", "org.jellyfin.androidtv.ui.startup.StartupActivity");
                i.putExtra("ItemId", item.itemId);
                i.putExtra("ItemIsUserView", false);
                i.putExtra("HideSplash", true);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(i);
                return;
            } catch (Exception ignored) {
            }
        }
        if (item.targetPkg != null) {
            try {
                Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(item.targetPkg);
                if (i == null)
                    i = getPackageManager().getLaunchIntentForPackage(item.targetPkg);
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void showBgIntervalDialog() {
        final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final String[] labels = new String[] { "Disattivato", "30 secondi", "60 secondi", "2 minuti", "5 minuti" };
        final int[] vals = new int[] { 0, 30, 60, 120, 300 };
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Cambio sfondo")
                .setItems(labels, (d, which) -> {
                    prefs.edit().putInt(KEY_BG_INTERVAL, vals[which]).apply();
                    scheduleWallpaper();
                    Toast.makeText(MainActivity.this, "Sfondo: " + labels[which], Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void showBgSourceDialog() {
        final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final String[] opts = new String[] {
                "Picsum (foto Unsplash, nessuna API key)",
                "Unsplash API (con chiave e tema)"
        };
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Sorgente sfondo")
                .setItems(opts, (d, which) -> {
                    if (which == 0) {
                        prefs.edit().putString(KEY_BG_SOURCE, "picsum").apply();
                        fetchNextWallpaper(true);
                        Toast.makeText(MainActivity.this, "Sorgente: Picsum (Unsplash)", Toast.LENGTH_SHORT).show();
                    } else {
                        showUnsplashConfigDialog();
                    }
                })
                .show();
    }

    private void showUnsplashConfigDialog() {
        final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(8));

        final EditText keyInput = new EditText(this);
        keyInput.setHint("Unsplash Access Key (client_id)");
        keyInput.setText(prefs.getString(KEY_UNSPLASH_KEY, ""));
        keyInput.setSingleLine(true);
        box.addView(keyInput);

        final EditText queryInput = new EditText(this);
        queryInput.setHint("Tema (es. landscape, mountains, space, cinema)");
        queryInput.setText(prefs.getString(KEY_UNSPLASH_QUERY, "landscape"));
        queryInput.setSingleLine(true);
        box.addView(queryInput);

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Configura Unsplash API")
                .setView(box)
                .setPositiveButton("Salva", (d, w) -> {
                    String key = keyInput.getText().toString().trim();
                    String q = queryInput.getText().toString().trim();
                    if (key.isEmpty()) {
                        Toast.makeText(MainActivity.this, "Inserisci una Access Key valida", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    prefs.edit()
                            .putString(KEY_BG_SOURCE, "unsplash")
                            .putString(KEY_UNSPLASH_KEY, key)
                            .putString(KEY_UNSPLASH_QUERY, q.isEmpty() ? "landscape" : q)
                            .apply();
                    fetchNextWallpaper(true);
                })
                .setNegativeButton("Annulla", null)
                .show();
    }

    private void openDirectSettings(String component) {
        try {
            int slash = component.indexOf('/');
            String pkg = component.substring(0, slash);
            String cls = component.substring(slash + 1);
            if (cls.startsWith("."))
                cls = pkg + cls;
            Intent i = new Intent();
            i.setClassName(pkg, cls);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Sezione non disponibile", Toast.LENGTH_SHORT).show();
        }
    }

    private void showSystemStatusDialog() {
        StringBuilder sb = new StringBuilder();
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
            if (am != null) {
                am.getMemoryInfo(mi);
                long totalMb = mi.totalMem / (1024 * 1024);
                long availMb = mi.availMem / (1024 * 1024);
                sb.append("RAM disponibile: ").append(availMb).append(" MB / ").append(totalMb).append(" MB\n\n");
            }
        } catch (Exception ignored) {
        }
        try {
            android.os.StatFs stat = new android.os.StatFs(android.os.Environment.getDataDirectory().getPath());
            long availGb = stat.getAvailableBytes() / (1024 * 1024);
            long totalGb = stat.getTotalBytes() / (1024 * 1024);
            sb.append("Spazio libero: ").append(availGb).append(" MB / ").append(totalGb).append(" MB\n\n");
        } catch (Exception ignored) {
        }
        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String url = prefs.getString(KEY_M3U_URL, DEFAULT_M3U_URL);
        sb.append("Lista TV: ").append("builtin://italy".equals(url) ? "Italia LCN (integrata)" : url);

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Stato Sistema")
                .setMessage(sb.toString())
                .setPositiveButton("OK", null)
                .show();
    }

    private void openAmazonHome() {
        HomeInterceptorService.pauseUntilMs = System.currentTimeMillis() + 5 * 60 * 1000L;
        try {
            Intent i = new Intent();
            i.setClassName("com.amazon.tv.launcher", "com.amazon.tv.launcher.ui.HomeActivity_vNext");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            Toast.makeText(this, "Home Amazon attiva (torna a LumaTV per riattivare)", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            HomeInterceptorService.pauseUntilMs = 0L;
            Toast.makeText(this, "Home Amazon non disponibile", Toast.LENGTH_SHORT).show();
        }
    }

    private void showM3uDialog() {
        final SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String current = prefs.getString(KEY_M3U_URL, DEFAULT_M3U_URL);

        final EditText input = new EditText(this);
        input.setText(current);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setSingleLine(true);

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("URL Lista M3U / M3U8 diretta")
                .setMessage(
                        "Usa builtin://italy per i 296 canali LCN integrati, oppure inserisci una playlist HTTP/HTTPS.")
                .setView(input)
                .setNeutralButton("Predefinita", (d, w) -> {
                    prefs.edit().putString(KEY_M3U_URL, DEFAULT_M3U_URL).apply();
                    Toast.makeText(MainActivity.this, "Lista Italia LCN ripristinata", Toast.LENGTH_SHORT).show();
                })
                .setPositiveButton("Salva", (d, w) -> {
                    String val = input.getText().toString().trim();
                    if (!val.isEmpty()) {
                        prefs.edit().putString(KEY_M3U_URL, val).apply();
                        Toast.makeText(MainActivity.this, "Lista salvata", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Annulla", null)
                .show();
    }

    private List<AppItem> loadInstalledApps() {
        PackageManager pm = getPackageManager();
        Set<String> seen = new HashSet<>();
        List<AppItem> list = new ArrayList<>();

        String[] categories = {
                Intent.CATEGORY_LEANBACK_LAUNCHER,
                Intent.CATEGORY_LAUNCHER
        };

        for (String cat : categories) {
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(cat);
            List<ResolveInfo> resolved = pm.queryIntentActivities(main, 0);
            for (ResolveInfo ri : resolved) {
                String pkg = ri.activityInfo.packageName;
                if (seen.contains(pkg) || HIDDEN_PACKAGES.contains(pkg))
                    continue;

                boolean isSystem = (ri.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                if (isSystem && !PINNED_PACKAGES.contains(pkg))
                    continue;

                Intent launch = pm.getLeanbackLaunchIntentForPackage(pkg);
                if (launch == null)
                    launch = pm.getLaunchIntentForPackage(pkg);
                if (launch == null)
                    continue;

                seen.add(pkg);
                String label = String.valueOf(ri.loadLabel(pm));
                Drawable icon = ri.loadIcon(pm);
                Drawable banner = null;
                try {
                    banner = ri.activityInfo.loadBanner(pm);
                } catch (Exception ignored) {
                }
                if (banner == null) {
                    try {
                        banner = pm.getActivityBanner(new android.content.ComponentName(pkg, ri.activityInfo.name));
                    } catch (Exception ignored) {
                    }
                }
                if (banner == null) {
                    try {
                        banner = pm.getApplicationBanner(pkg);
                    } catch (Exception ignored) {
                    }
                }
                list.add(new AppItem(label, pkg, icon, banner, launch));
            }
        }

        Collections.sort(list, new Comparator<AppItem>() {
            @Override
            public int compare(AppItem a, AppItem b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return list;
    }
}
