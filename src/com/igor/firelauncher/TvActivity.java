package com.igor.firelauncher;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.exoplayer2.DefaultLoadControl;
import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource;
import com.google.android.exoplayer2.util.MimeTypes;

import org.json.JSONArray;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

public class TvActivity extends Activity {

    private static final String EPG_URL = "https://iptv-epg.org/files/epg-it.xml.gz";
    private static final String KEY_LAST_CH_URL = "last_tv_channel_url";
    private static final String KEY_LAST_CH_INDEX = "last_tv_channel_index";
    private static final String KEY_FAV_CHANNELS = "fav_tv_channels";
    private static final Pattern TVG_ID_PATTERN = Pattern.compile("tvg-id=\"([^\"]*)\"");
    private static final Pattern TVG_CHNO_PATTERN = Pattern.compile("tvg-chno=\"(\\d+)\"");
    private static final Pattern FORCE_UA_PATTERN = Pattern.compile("forceUserAgent=([^&]+)");

    // Shared low-overhead pool for playlist & EPG loading
    private static final ExecutorService IO_POOL = Executors.newFixedThreadPool(2);

    // Static in-memory playlist cache (invalidated automatically if M3U URL changes)
    private static final List<Channel> CACHED_CHANNELS = new ArrayList<>();
    private static volatile String cachedM3uUrl = null;

    // Static in-memory EPG cache (20 min TTL, up to 8 upcoming programs per channel)
    private static final Map<String, List<ProgramInfo>> CACHED_EPG_SCHEDULE = new HashMap<>();
    private static final Map<String, String> CACHED_EPG_NAMES = new HashMap<>();
    private static volatile long epgLoadedAtMs = 0L;
    private static volatile boolean epgLoading = false;

    private static class Channel {
        String name;
        String url;
        String tvgId;
        int chno;

        Channel(String name, String url, String tvgId, int chno) {
            this.name = name;
            this.url = url;
            this.tvgId = tvgId != null ? tvgId : "";
            this.chno = chno;
        }

        String displayTitle(boolean fav) {
            String prefix = fav ? "★ " : "";
            return chno > 0 ? (prefix + chno + ".  " + name) : (prefix + name);
        }
    }

    private static class ProgramInfo {
        String title;
        String desc;
        String timeRange;
        long startMs;
        long stopMs;

        ProgramInfo(String title, String desc, String timeRange, long startMs, long stopMs) {
            this.title = title;
            this.desc = desc;
            this.timeRange = timeRange;
            this.startMs = startMs;
            this.stopMs = stopMs;
        }
    }

    private SurfaceView surfaceView;
    private ExoPlayer player;
    private DefaultHttpDataSource.Factory httpFactory;
    private ProgressBar loadingBar;
    private LinearLayout osdBanner;
    private TextView osdTitle;
    private TextView osdTech;
    private TextView osdProgram;
    private View osdProgTrack;
    private View osdProgBar;
    private TextView osdDesc;
    private TextView osdNext;
    private LinearLayout drawer;
    private EditText searchInput;
    private ListView channelListView;

    private final List<Channel> allChannels = new ArrayList<>();
    private final List<Channel> displayedChannels = new ArrayList<>();
    private final List<String> channelTitles = new ArrayList<>();
    private final Set<String> favUrls = new HashSet<>();

    private final Map<String, List<ProgramInfo>> epgSchedule = new HashMap<>();
    private final Map<String, String> epgNameToId = new HashMap<>();

    private ArrayAdapter<String> adapter;
    private Channel currentChannel = null;
    private int currentDisplayedIndex = -1;
    private int epgOffset = 0;
    private String currentFilter = "";
    private String lastTechInfo = "";
    private long sleepDeadlineMs = 0L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideBanner = new Runnable() {
        @Override
        public void run() {
            epgOffset = 0;
            if (osdBanner != null) osdBanner.setVisibility(View.GONE);
        }
    };
    private final Runnable sleepExpired = new Runnable() {
        @Override
        public void run() {
            sleepDeadlineMs = 0L;
            releasePlayer();
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (surfaceView != null) surfaceView.setKeepScreenOn(false);
            Toast.makeText(TvActivity.this, "Sleep Timer scaduto", Toast.LENGTH_SHORT).show();
            finish();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        loadFavs();
        setContentView(buildUi());
        initPlayer("Mozilla/5.0");
        loadPlaylist();
        loadEpgAsync();
        int defSleep = getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
                .getInt(MainActivity.KEY_SLEEP_TIMER_MIN, 0);
        if (defSleep > 0) {
            applySleepTimer(defSleep, false);
        }
    }

    private void applySleepTimer(int minutes, boolean notify) {
        handler.removeCallbacks(sleepExpired);
        if (minutes <= 0) {
            sleepDeadlineMs = 0L;
            if (notify) Toast.makeText(this, "Sleep Timer disattivato", Toast.LENGTH_SHORT).show();
        } else {
            sleepDeadlineMs = System.currentTimeMillis() + minutes * 60L * 1000L;
            handler.postDelayed(sleepExpired, minutes * 60L * 1000L);
            if (notify) Toast.makeText(this, "Sleep Timer: " + minutes + " min", Toast.LENGTH_SHORT).show();
        }
        if (osdBanner != null && osdBanner.getVisibility() == View.VISIBLE) {
            showBanner(4500);
        }
    }

    private void showSleepTimerDialog() {
        final String[] labels = new String[] {
                "Disattivato", "15 minuti", "30 minuti", "60 minuti", "90 minuti"
        };
        final int[] mins = new int[] { 0, 15, 30, 60, 90 };
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Sleep Timer TV Live")
                .setItems(labels, (d, which) -> applySleepTimer(mins[which], true))
                .setNegativeButton("Chiudi", null)
                .show();
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private void loadFavs() {
        favUrls.clear();
        try {
            String raw = getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_FAV_CHANNELS, "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String u = arr.optString(i, "");
                if (!u.isEmpty()) favUrls.add(u);
            }
        } catch (Exception ignored) {
        }
    }

    private void saveFavs() {
        JSONArray arr = new JSONArray();
        for (String u : favUrls) arr.put(u);
        getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_FAV_CHANNELS, arr.toString()).apply();
    }

    private void initPlayer(String userAgent) {
        releasePlayer();
        httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent(userAgent)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10000)
                .setReadTimeoutMs(12000);

        // Low-RAM, fast-zapping LoadControl for Live TV on 900 MB Fire Stick (8 MB cap, 2.5s..12s buffer)
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(2500, 12000, 1200, 2500)
                .setTargetBufferBytes(8 * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build();

        DefaultTrackSelector trackSelector = new DefaultTrackSelector(this);
        trackSelector.setParameters(trackSelector.buildUponParameters().setMaxVideoSize(1920, 1080));

        player = new ExoPlayer.Builder(this)
                .setLoadControl(loadControl)
                .setTrackSelector(trackSelector)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(httpFactory))
                .build();
        player.setVideoSurfaceView(surfaceView);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_BUFFERING) {
                    loadingBar.setVisibility(View.VISIBLE);
                } else if (state == Player.STATE_READY) {
                    loadingBar.setVisibility(View.GONE);
                    updateTechInfo();
                    showBanner(5500);
                } else if (state == Player.STATE_ENDED) {
                    loadingBar.setVisibility(View.GONE);
                }
            }

            @Override
            public void onVideoSizeChanged(com.google.android.exoplayer2.video.VideoSize videoSize) {
                updateTechInfo();
            }

            @Override
            public void onTracksChanged(com.google.android.exoplayer2.Tracks tracks) {
                updateTechInfo();
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                loadingBar.setVisibility(View.GONE);
                Toast.makeText(TvActivity.this,
                        "Errore flusso: " + (error.getErrorCodeName() != null ? error.getErrorCodeName() : "sconosciuto"),
                        Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void releasePlayer() {
        if (player != null) {
            player.release();
            player = null;
        }
    }

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        surfaceView = new SurfaceView(this);
        surfaceView.setKeepScreenOn(true);
        FrameLayout.LayoutParams vidLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER);
        root.addView(surfaceView, vidLp);

        loadingBar = new ProgressBar(this);
        FrameLayout.LayoutParams pbLp = new FrameLayout.LayoutParams(
                dp(48), dp(48), Gravity.CENTER);
        root.addView(loadingBar, pbLp);

        // Rich OSD Banner (bottom center)
        osdBanner = new LinearLayout(this);
        osdBanner.setOrientation(LinearLayout.VERTICAL);
        osdBanner.setBackgroundResource(R.drawable.osd_bg);
        osdBanner.setPadding(dp(22), dp(14), dp(22), dp(14));
        osdBanner.setVisibility(View.GONE);
        FrameLayout.LayoutParams banLp = new FrameLayout.LayoutParams(
                dp(700), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        banLp.bottomMargin = dp(28);
        root.addView(osdBanner, banLp);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        osdBanner.addView(topRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        osdTitle = new TextView(this);
        osdTitle.setTextColor(Color.WHITE);
        osdTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        osdTitle.setTypeface(Typeface.DEFAULT_BOLD);
        osdTitle.setSingleLine(true);
        topRow.addView(osdTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        osdTech = new TextView(this);
        osdTech.setTextColor(Color.parseColor("#93C5FD"));
        osdTech.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        osdTech.setTypeface(Typeface.DEFAULT_BOLD);
        osdTech.setPadding(dp(12), 0, 0, 0);
        topRow.addView(osdTech, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        osdProgram = new TextView(this);
        osdProgram.setTextColor(Color.parseColor("#E2E8F0"));
        osdProgram.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        osdProgram.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        osdProgram.setSingleLine(true);
        osdProgram.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams progLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        progLp.topMargin = dp(6);
        osdBanner.addView(osdProgram, progLp);

        // Progress bar for current program
        FrameLayout trackWrap = new FrameLayout(this);
        LinearLayout.LayoutParams twLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(4));
        twLp.topMargin = dp(5);
        twLp.bottomMargin = dp(4);
        osdProgTrack = new View(this);
        osdProgTrack.setBackgroundColor(Color.parseColor("#33FFFFFF"));
        trackWrap.addView(osdProgTrack, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        osdProgBar = new View(this);
        osdProgBar.setBackgroundColor(Color.parseColor("#38BDF8"));
        trackWrap.addView(osdProgBar, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        trackWrap.setVisibility(View.GONE);
        osdBanner.addView(trackWrap, twLp);

        osdDesc = new TextView(this);
        osdDesc.setTextColor(Color.parseColor("#94A3B8"));
        osdDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        osdDesc.setMaxLines(2);
        osdDesc.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(2);
        osdBanner.addView(osdDesc, descLp);

        osdNext = new TextView(this);
        osdNext.setTextColor(Color.parseColor("#7DD3FC"));
        osdNext.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        osdNext.setSingleLine(true);
        osdNext.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nextLp.topMargin = dp(4);
        osdNext.setVisibility(View.GONE);
        osdBanner.addView(osdNext, nextLp);

        // Channel list drawer on the left
        drawer = new LinearLayout(this);
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setBackgroundColor(Color.parseColor("#EE0A0E17"));
        drawer.setPadding(dp(16), dp(18), dp(16), dp(16));
        FrameLayout.LayoutParams drLp = new FrameLayout.LayoutParams(
                dp(330), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.LEFT);
        root.addView(drawer, drLp);

        TextView title = new TextView(this);
        title.setText("CANALI TV");
        title.setTextColor(Color.parseColor("#60A5FA"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(8), 0, dp(8), dp(4));
        drawer.addView(title);

        TextView hint = new TextView(this);
        hint.setText("MENU/Destra: cerca  •  Tieni OK: ★  •  Play: Sleep");
        hint.setTextColor(Color.parseColor("#64748B"));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        hint.setPadding(dp(8), 0, dp(8), dp(8));
        drawer.addView(hint);

        searchInput = new EditText(this);
        searchInput.setHint("Cerca canale o numero...");
        searchInput.setHintTextColor(Color.parseColor("#64748B"));
        searchInput.setTextColor(Color.WHITE);
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        searchInput.setSingleLine(true);
        searchInput.setBackgroundResource(R.drawable.pill_selector);
        searchInput.setPadding(dp(14), dp(8), dp(14), dp(8));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.bottomMargin = dp(8);
        drawer.addView(searchInput, sLp);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                currentFilter = s != null ? s.toString().trim().toLowerCase(Locale.ROOT) : "";
                rebuildChannelList();
            }
            @Override
            public void afterTextChanged(Editable s) {}
        });

        channelListView = new ListView(this);
        channelListView.setDivider(null);
        channelListView.setDividerHeight(dp(4));
        channelListView.setSelector(R.drawable.channel_selector);
        adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, channelTitles) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                String t = getItem(position);
                tv.setTextColor(t != null && t.startsWith("★") ? Color.parseColor("#FDE047") : Color.WHITE);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                tv.setSingleLine(true);
                tv.setPadding(dp(12), dp(9), dp(12), dp(9));
                return tv;
            }
        };
        channelListView.setAdapter(adapter);
        channelListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= displayedChannels.size()) return;
                Channel picked = displayedChannels.get(position);
                // Clear any active search filter so Up/Down zapping works across the full channel list
                if (!currentFilter.isEmpty()) {
                    currentFilter = "";
                    searchInput.setText("");
                    rebuildChannelList();
                }
                int fullIdx = 0;
                for (int i = 0; i < displayedChannels.size(); i++) {
                    if (picked.url.equals(displayedChannels.get(i).url)) {
                        fullIdx = i;
                        break;
                    }
                }
                playDisplayedIndex(fullIdx);
                drawer.setVisibility(View.GONE);
            }
        });
        channelListView.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= displayedChannels.size()) return false;
                Channel ch = displayedChannels.get(position);
                if (favUrls.contains(ch.url)) {
                    favUrls.remove(ch.url);
                    Toast.makeText(TvActivity.this, "Rimosso dai preferiti: " + ch.name, Toast.LENGTH_SHORT).show();
                } else {
                    favUrls.add(ch.url);
                    Toast.makeText(TvActivity.this, "★ Aggiunto ai preferiti: " + ch.name, Toast.LENGTH_SHORT).show();
                }
                saveFavs();
                rebuildChannelList();
                return true;
            }
        });
        drawer.addView(channelListView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        return root;
    }

    private void rebuildChannelList() {
        displayedChannels.clear();
        channelTitles.clear();

        List<Channel> favs = new ArrayList<>();
        List<Channel> rest = new ArrayList<>();
        for (Channel ch : allChannels) {
            if (!currentFilter.isEmpty()) {
                String hay = (ch.name + " " + (ch.chno > 0 ? ch.chno : "")).toLowerCase(Locale.ROOT);
                if (!hay.contains(currentFilter)) continue;
            }
            if (favUrls.contains(ch.url)) favs.add(ch);
            else rest.add(ch);
        }

        displayedChannels.addAll(favs);
        displayedChannels.addAll(rest);

        currentDisplayedIndex = -1;
        for (int i = 0; i < displayedChannels.size(); i++) {
            Channel ch = displayedChannels.get(i);
            channelTitles.add(ch.displayTitle(favUrls.contains(ch.url)));
            if (currentChannel != null && ch.url.equals(currentChannel.url)) {
                currentDisplayedIndex = i;
            }
        }
        adapter.notifyDataSetChanged();
    }

    private void updateTechInfo() {
        if (player == null) return;
        StringBuilder sb = new StringBuilder();
        Format vf = player.getVideoFormat();
        if (vf != null && vf.width > 0 && vf.height > 0) {
            String tag = vf.height >= 1080 ? "FHD" : (vf.height >= 720 ? "HD" : "SD");
            sb.append(vf.width).append("x").append(vf.height).append(" ").append(tag);
            if (vf.frameRate > 0) {
                sb.append(" ").append(Math.round(vf.frameRate)).append("fps");
            }
        }
        Format af = player.getAudioFormat();
        if (af != null) {
            String codec = "";
            String mime = af.sampleMimeType != null ? af.sampleMimeType : "";
            if (mime.contains("eac3")) codec = "DD+";
            else if (mime.contains("ac3")) codec = "AC3";
            else if (mime.contains("mp4a") || mime.contains("aac")) codec = "AAC";
            else if (mime.contains("mpeg")) codec = "MP2/3";
            else if (mime.contains("opus")) codec = "OPUS";

            String chStr = "";
            if (af.channelCount == 6) chStr = "5.1";
            else if (af.channelCount == 2) chStr = "2.0";
            else if (af.channelCount == 1) chStr = "1.0";

            String lang = af.language != null && !"und".equalsIgnoreCase(af.language)
                    ? af.language.toUpperCase(Locale.ROOT) : "";

            if (!codec.isEmpty() || !chStr.isEmpty() || !lang.isEmpty()) {
                if (sb.length() > 0) sb.append("  •  ");
                sb.append(codec.isEmpty() ? "Audio" : codec);
                if (!chStr.isEmpty()) sb.append(" ").append(chStr);
                if (!lang.isEmpty()) sb.append(" (").append(lang).append(")");
            }
        }
        lastTechInfo = sb.toString();
        SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
        boolean showTech = prefs.getBoolean(MainActivity.KEY_SHOW_TECH, true);
        if (osdTech != null) {
            osdTech.setText(showTech ? lastTechInfo : "");
            osdTech.setVisibility(showTech && !lastTechInfo.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private String normalizeKey(String s) {
        if (s == null) return "";
        String r = s.toLowerCase(Locale.ROOT);
        r = r.replaceFirst("^it\\s*-\\s*", "");
        r = r.replaceAll("[^a-z0-9]", "");
        return r;
    }

    private List<ProgramInfo> lookupEpgSchedule(Channel ch) {
        if (ch == null) return null;
        if (!ch.tvgId.isEmpty()) {
            List<ProgramInfo> list = epgSchedule.get(ch.tvgId.toLowerCase(Locale.ROOT));
            if (list != null && !list.isEmpty()) return list;
        }
        String norm = normalizeKey(ch.name);
        if (!norm.isEmpty()) {
            String mappedId = epgNameToId.get(norm);
            if (mappedId != null) {
                List<ProgramInfo> list = epgSchedule.get(mappedId);
                if (list != null && !list.isEmpty()) return list;
            }
            List<ProgramInfo> direct = epgSchedule.get(norm);
            if (direct != null && !direct.isEmpty()) return direct;
        }
        return null;
    }

    private List<ProgramInfo> getActiveSchedule(Channel ch, long now) {
        List<ProgramInfo> all = lookupEpgSchedule(ch);
        if (all == null || all.isEmpty()) return null;
        List<ProgramInfo> active = new ArrayList<>();
        for (ProgramInfo p : all) {
            if (p.stopMs > now) {
                active.add(p);
            }
        }
        return active;
    }

    private void showBanner(int durationMs) {
        if (currentChannel == null) return;
        String titleTxt = currentChannel.displayTitle(favUrls.contains(currentChannel.url));
        if (sleepDeadlineMs > System.currentTimeMillis()) {
            long remMin = Math.max(1L, (sleepDeadlineMs - System.currentTimeMillis() + 59999L) / 60000L);
            titleTxt = titleTxt + "   ⏱ " + remMin + "m";
        }
        osdTitle.setText(titleTxt);
        SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
        boolean showTech = prefs.getBoolean(MainActivity.KEY_SHOW_TECH, true);
        osdTech.setText(showTech ? lastTechInfo : "");
        osdTech.setVisibility(showTech && !lastTechInfo.isEmpty() ? View.VISIBLE : View.GONE);

        final View trackWrap = (View) osdProgTrack.getParent();
        long now = System.currentTimeMillis();
        List<ProgramInfo> active = getActiveSchedule(currentChannel, now);
        if (active == null || active.isEmpty()) {
            epgOffset = 0;
            if (epgLoadedAtMs > 0 && now - epgLoadedAtMs > 60L * 1000L) {
                epgLoadedAtMs = 0L;
                loadEpgAsync();
            }
            osdProgram.setText("Informazioni programma non disponibili");
            osdProgram.setVisibility(View.VISIBLE);
            trackWrap.setVisibility(View.GONE);
            osdDesc.setVisibility(View.GONE);
            osdNext.setVisibility(View.GONE);
        } else {
            if (epgOffset < 0) epgOffset = 0;
            if (epgOffset >= active.size()) epgOffset = active.size() - 1;
            ProgramInfo prog = active.get(epgOffset);
            ProgramInfo next = (epgOffset + 1 < active.size()) ? active.get(epgOffset + 1) : null;
            boolean isLiveNow = (epgOffset == 0 && prog.startMs <= now && now < prog.stopMs);

            String prefix = isLiveNow ? "" : ("▶ " + (epgOffset > 0 ? "(+" + epgOffset + ") " : ""));
            osdProgram.setText(prefix + prog.timeRange + "  •  " + prog.title);
            osdProgram.setVisibility(View.VISIBLE);

            long dur = prog.stopMs - prog.startMs;
            if (isLiveNow && dur > 0) {
                final float frac = Math.max(0f, Math.min(1f, (float) (now - prog.startMs) / (float) dur));
                trackWrap.setVisibility(View.VISIBLE);
                int measuredW = trackWrap.getWidth();
                if (measuredW > 0) {
                    FrameLayout.LayoutParams blp = (FrameLayout.LayoutParams) osdProgBar.getLayoutParams();
                    blp.width = Math.max(dp(4), Math.round(measuredW * frac));
                    osdProgBar.setLayoutParams(blp);
                } else {
                    int fallbackW = Math.max(dp(200),
                            Math.min(dp(700), getResources().getDisplayMetrics().widthPixels - dp(48)) - dp(44));
                    FrameLayout.LayoutParams blp = (FrameLayout.LayoutParams) osdProgBar.getLayoutParams();
                    blp.width = Math.max(dp(4), Math.round(fallbackW * frac));
                    osdProgBar.setLayoutParams(blp);
                    trackWrap.post(new Runnable() {
                        @Override
                        public void run() {
                            int w = trackWrap.getWidth();
                            if (w > 0) {
                                FrameLayout.LayoutParams lp2 = (FrameLayout.LayoutParams) osdProgBar.getLayoutParams();
                                lp2.width = Math.max(dp(4), Math.round(w * frac));
                                osdProgBar.setLayoutParams(lp2);
                            }
                        }
                    });
                }
            } else {
                trackWrap.setVisibility(View.GONE);
            }

            if (prog.desc != null && !prog.desc.isEmpty()) {
                osdDesc.setText(prog.desc);
                osdDesc.setVisibility(View.VISIBLE);
            } else {
                osdDesc.setVisibility(View.GONE);
            }

            if (next != null) {
                String navHint = (epgOffset > 0) ? "   ◀ ▶" : "   ▶";
                String nextLbl = (epgOffset > 0) ? "Dopo: " : "A seguire: ";
                osdNext.setText(nextLbl + next.timeRange + "  •  " + next.title + navHint);
                osdNext.setVisibility(View.VISIBLE);
            } else if (epgOffset > 0) {
                osdNext.setText("◀ Torna al programma in onda");
                osdNext.setVisibility(View.VISIBLE);
            } else {
                osdNext.setVisibility(View.GONE);
            }
        }

        osdBanner.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideBanner);
        handler.postDelayed(hideBanner, durationMs);
    }

    private void onPlaylistReady(List<Channel> parsed) {
        loadingBar.setVisibility(View.GONE);
        allChannels.clear();
        allChannels.addAll(parsed);
        rebuildChannelList();
        if (displayedChannels.isEmpty()) {
            Toast.makeText(TvActivity.this, "Nessun canale trovato nella lista", Toast.LENGTH_LONG).show();
            return;
        }
        SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
        String savedUrl = prefs.getString(KEY_LAST_CH_URL, "");
        int savedIdx = prefs.getInt(KEY_LAST_CH_INDEX, -1);
        int startIdx = 0;
        boolean hadSaved = false;
        if (!savedUrl.isEmpty()) {
            for (int i = 0; i < displayedChannels.size(); i++) {
                if (savedUrl.equals(displayedChannels.get(i).url)) {
                    startIdx = i;
                    hadSaved = true;
                    break;
                }
            }
        }
        if (!hadSaved && savedIdx >= 0 && savedIdx < displayedChannels.size()) {
            startIdx = savedIdx;
            hadSaved = true;
        }
        if (hadSaved) {
            drawer.setVisibility(View.GONE);
        } else {
            channelListView.requestFocus();
        }
        playDisplayedIndex(startIdx);
    }

    private void loadPlaylist() {
        SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
        final String m3uUrl = prefs.getString(MainActivity.KEY_M3U_URL, MainActivity.DEFAULT_M3U_URL);

        if (m3uUrl.equals(cachedM3uUrl) && !CACHED_CHANNELS.isEmpty()) {
            onPlaylistReady(new ArrayList<>(CACHED_CHANNELS));
            return;
        }

        loadingBar.setVisibility(View.VISIBLE);
        IO_POOL.execute(new Runnable() {
            @Override
            public void run() {
                final List<Channel> parsed = new ArrayList<>();
                HttpURLConnection conn = null;
                BufferedReader br = null;
                try {
                    if ("builtin://italy".equals(m3uUrl)) {
                        br = new BufferedReader(new InputStreamReader(
                                getResources().openRawResource(R.raw.italy_clean), "UTF-8"));
                    } else {
                        conn = (HttpURLConnection) new URL(m3uUrl).openConnection();
                        conn.setConnectTimeout(10000);
                        conn.setReadTimeout(12000);
                        conn.setRequestProperty("User-Agent", MainActivity.USER_AGENT);
                        br = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                    }
                    String line;
                    String currentName = null;
                    String currentTvgId = "";
                    int currentChno = 0;
                    while ((line = br.readLine()) != null) {
                        line = line.trim();
                        if (line.startsWith("#EXTINF")) {
                            Matcher m = TVG_ID_PATTERN.matcher(line);
                            currentTvgId = m.find() ? m.group(1) : "";
                            Matcher mNo = TVG_CHNO_PATTERN.matcher(line);
                            currentChno = mNo.find() ? Integer.parseInt(mNo.group(1)) : 0;
                            int comma = line.lastIndexOf(',');
                            if (comma >= 0 && comma + 1 < line.length()) {
                                currentName = line.substring(comma + 1).trim();
                            } else {
                                currentName = "Canale " + (parsed.size() + 1);
                            }
                        } else if (!line.isEmpty() && !line.startsWith("#")) {
                            String lower = line.toLowerCase(Locale.ROOT);
                            if (!lower.startsWith("plugin://")) {
                                String name = currentName != null ? currentName : ("Canale " + (parsed.size() + 1));
                                parsed.add(new Channel(name, line, currentTvgId, currentChno));
                            }
                            currentName = null;
                            currentTvgId = "";
                            currentChno = 0;
                        }
                    }
                } catch (final Exception e) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            loadingBar.setVisibility(View.GONE);
                            Toast.makeText(TvActivity.this, "Errore caricamento lista M3U", Toast.LENGTH_LONG).show();
                        }
                    });
                    return;
                } finally {
                    try { if (br != null) br.close(); } catch (Exception ignored) {}
                    if (conn != null) conn.disconnect();
                }

                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!parsed.isEmpty()) {
                            CACHED_CHANNELS.clear();
                            CACHED_CHANNELS.addAll(parsed);
                            cachedM3uUrl = m3uUrl;
                        }
                        onPlaylistReady(parsed);
                    }
                });
            }
        });
    }

    private void loadEpgAsync() {
        long nowCheck = System.currentTimeMillis();
        if (!CACHED_EPG_SCHEDULE.isEmpty() && nowCheck - epgLoadedAtMs < 20L * 60L * 1000L) {
            epgNameToId.clear();
            epgNameToId.putAll(CACHED_EPG_NAMES);
            epgSchedule.clear();
            epgSchedule.putAll(CACHED_EPG_SCHEDULE);
            if (osdBanner != null && osdBanner.getVisibility() == View.VISIBLE) {
                showBanner(5000);
            }
            return;
        }
        if (epgLoading) return;
        epgLoading = true;
        IO_POOL.execute(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                InputStream is = null;
                try {
                    conn = (HttpURLConnection) new URL(EPG_URL).openConnection();
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(20000);
                    conn.setRequestProperty("User-Agent", MainActivity.USER_AGENT);
                    is = new GZIPInputStream(conn.getInputStream());

                    XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
                    XmlPullParser xpp = factory.newPullParser();
                    xpp.setInput(is, "UTF-8");

                    SimpleDateFormat xmlDf = new SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT);
                    SimpleDateFormat dayDf = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
                    SimpleDateFormat outDf = new SimpleDateFormat("HH:mm", Locale.ITALIAN);
                    long now = System.currentTimeMillis();
                    long horizon = now + 12L * 3600L * 1000L;
                    // Fast string-prefix window (±1 day around now) to skip 85%+ of multi-day XMLTV entries before Date parsing
                    String minDay = dayDf.format(new Date(now - 24L * 3600L * 1000L));
                    String maxDay = dayDf.format(new Date(horizon + 24L * 3600L * 1000L));

                    final Map<String, List<ProgramInfo>> loadedSchedule = new HashMap<>();
                    final Map<String, String> loadedNames = new HashMap<>();

                    String curChId = null;
                    String curProgCh = null;
                    long curStart = 0;
                    long curStop = 0;
                    boolean keepProg = false;
                    String curTitle = null;
                    String curDesc = null;
                    String curTag = null;

                    int event = xpp.getEventType();
                    while (event != XmlPullParser.END_DOCUMENT) {
                        if (event == XmlPullParser.START_TAG) {
                            curTag = xpp.getName();
                            if ("channel".equals(curTag)) {
                                curChId = xpp.getAttributeValue(null, "id");
                                if (curChId != null) curChId = curChId.toLowerCase(Locale.ROOT);
                            } else if ("programme".equals(curTag)) {
                                String s = xpp.getAttributeValue(null, "start");
                                String e = xpp.getAttributeValue(null, "stop");
                                curProgCh = xpp.getAttributeValue(null, "channel");
                                keepProg = false;
                                if (s != null && e != null && curProgCh != null && s.length() >= 8 && e.length() >= 8) {
                                    String sDay = s.substring(0, 8);
                                    String eDay = e.substring(0, 8);
                                    if (eDay.compareTo(minDay) >= 0 && sDay.compareTo(maxDay) <= 0) {
                                        try {
                                            Date ds = xmlDf.parse(s);
                                            Date de = xmlDf.parse(e);
                                            if (ds != null && de != null) {
                                                curStart = ds.getTime();
                                                curStop = de.getTime();
                                                if (curStop > now && curStart < horizon) {
                                                    curProgCh = curProgCh.toLowerCase(Locale.ROOT);
                                                    keepProg = true;
                                                    curTitle = "";
                                                    curDesc = "";
                                                }
                                            }
                                        } catch (Exception ignored) {}
                                    }
                                }
                            }
                        } else if (event == XmlPullParser.TEXT) {
                            String txt = xpp.getText();
                            if (txt != null) {
                                if ("display-name".equals(curTag) && curChId != null) {
                                    String norm = normalizeKey(txt);
                                    if (!norm.isEmpty()) loadedNames.put(norm, curChId);
                                } else if (keepProg && "title".equals(curTag)) {
                                    curTitle = txt.trim();
                                } else if (keepProg && "desc".equals(curTag)) {
                                    curDesc = txt.trim();
                                }
                            }
                        } else if (event == XmlPullParser.END_TAG) {
                            String name = xpp.getName();
                            if ("channel".equals(name)) {
                                curChId = null;
                            } else if ("programme".equals(name)) {
                                if (keepProg && curProgCh != null && curTitle != null && !curTitle.isEmpty()) {
                                    String tr = outDf.format(new Date(curStart)) + "–" + outDf.format(new Date(curStop));
                                    ProgramInfo pi = new ProgramInfo(curTitle, curDesc != null ? curDesc : "", tr, curStart, curStop);
                                    List<ProgramInfo> list = loadedSchedule.get(curProgCh);
                                    if (list == null) {
                                        list = new ArrayList<>(6);
                                        loadedSchedule.put(curProgCh, list);
                                    }
                                    if (list.size() < 8) {
                                        list.add(pi);
                                    }
                                }
                                keepProg = false;
                                curProgCh = null;
                            }
                            curTag = null;
                        }
                        event = xpp.next();
                    }

                    // Sort each channel's upcoming schedule by start time
                    for (List<ProgramInfo> list : loadedSchedule.values()) {
                        java.util.Collections.sort(list, new java.util.Comparator<ProgramInfo>() {
                            @Override
                            public int compare(ProgramInfo a, ProgramInfo b) {
                                return Long.compare(a.startMs, b.startMs);
                            }
                        });
                    }

                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            CACHED_EPG_NAMES.clear();
                            CACHED_EPG_NAMES.putAll(loadedNames);
                            CACHED_EPG_SCHEDULE.clear();
                            CACHED_EPG_SCHEDULE.putAll(loadedSchedule);
                            epgLoadedAtMs = System.currentTimeMillis();

                            epgNameToId.clear();
                            epgNameToId.putAll(loadedNames);
                            epgSchedule.clear();
                            epgSchedule.putAll(loadedSchedule);
                            if (osdBanner != null && osdBanner.getVisibility() == View.VISIBLE) {
                                showBanner(5000);
                            }
                        }
                    });
                } catch (Exception ignored) {
                } finally {
                    epgLoading = false;
                    try { if (is != null) is.close(); } catch (Exception ignored) {}
                    if (conn != null) conn.disconnect();
                }
            }
        });
    }

    private void playDisplayedIndex(int index) {
        if (displayedChannels.isEmpty()) return;
        if (index < 0) index = displayedChannels.size() - 1;
        if (index >= displayedChannels.size()) index = 0;
        currentDisplayedIndex = index;
        currentChannel = displayedChannels.get(index);
        getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_CH_URL, currentChannel.url)
                .putInt(KEY_LAST_CH_INDEX, index)
                .apply();
        lastTechInfo = "";
        epgOffset = 0;
        loadingBar.setVisibility(View.VISIBLE);
        showBanner(5500);

        String ua = "Mozilla/5.0";
        Matcher uaMatcher = FORCE_UA_PATTERN.matcher(currentChannel.url);
        if (uaMatcher.find()) {
            ua = uaMatcher.group(1);
        } else if (currentChannel.url.toLowerCase(Locale.ROOT).contains("rai.it")) {
            ua = "rainet/4.0.5";
        }
        if (player == null) {
            initPlayer(ua);
        } else if (httpFactory != null) {
            httpFactory.setUserAgent(ua);
        }
        MediaItem.Builder mb = new MediaItem.Builder().setUri(Uri.parse(currentChannel.url));
        if (currentChannel.url.toLowerCase(Locale.ROOT).contains(".mpd")) {
            mb.setMimeType(MimeTypes.APPLICATION_MPD);
        } else {
            mb.setMimeType(MimeTypes.APPLICATION_M3U8);
        }
        MediaItem item = mb.build();
        player.setMediaItem(item);
        player.prepare();
        player.setPlayWhenReady(true);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (drawer.getVisibility() == View.GONE) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_CHANNEL_UP) {
                playDisplayedIndex(currentDisplayedIndex - 1);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) {
                playDisplayedIndex(currentDisplayedIndex + 1);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_INFO) {
                if (osdBanner != null && osdBanner.getVisibility() == View.VISIBLE) {
                    epgOffset++;
                    showBanner(6500);
                } else {
                    epgOffset = 0;
                    showBanner(6000);
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY) {
                showSleepTimerDialog();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SEARCH) {
                drawer.setVisibility(View.VISIBLE);
                searchInput.requestFocus();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                    && osdBanner != null && osdBanner.getVisibility() == View.VISIBLE && epgOffset > 0) {
                epgOffset--;
                showBanner(6500);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                drawer.setVisibility(View.VISIBLE);
                if (currentDisplayedIndex >= 0) channelListView.setSelection(currentDisplayedIndex);
                channelListView.requestFocus();
                return true;
            }
        } else {
            if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SEARCH
                    || (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && !searchInput.hasFocus())) {
                searchInput.requestFocus();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_BACK && currentChannel != null) {
                drawer.setVisibility(View.GONE);
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(hideBanner);
        handler.removeCallbacks(sleepExpired);
        releasePlayer();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (HomeInterceptorService.instance != null) {
            HomeInterceptorService.instance.removeShield();
        }
        if (sleepDeadlineMs > 0L) {
            long rem = sleepDeadlineMs - System.currentTimeMillis();
            if (rem <= 0L) {
                sleepExpired.run();
                return;
            }
            handler.removeCallbacks(sleepExpired);
            handler.postDelayed(sleepExpired, rem);
        }
        if (player == null && currentChannel != null && currentDisplayedIndex >= 0) {
            playDisplayedIndex(currentDisplayedIndex);
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_CRITICAL) {
            CACHED_EPG_SCHEDULE.clear();
            CACHED_EPG_NAMES.clear();
            epgLoadedAtMs = 0L;
            CACHED_CHANNELS.clear();
            cachedM3uUrl = null;
        }
    }
}
