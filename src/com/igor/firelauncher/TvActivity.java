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
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory;
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource;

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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

public class TvActivity extends Activity {

    private static final String EPG_URL = "https://iptv-epg.org/files/epg-it.xml.gz";
    private static final String KEY_LAST_CH_URL = "last_tv_channel_url";
    private static final String KEY_LAST_CH_INDEX = "last_tv_channel_index";
    private static final Pattern TVG_ID_PATTERN = Pattern.compile("tvg-id=\"([^\"]*)\"");
    private static final Pattern TVG_CHNO_PATTERN = Pattern.compile("tvg-chno=\"(\\d+)\"");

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

        String displayTitle() {
            return chno > 0 ? (chno + ".  " + name) : name;
        }
    }

    private static class ProgramInfo {
        String title;
        String desc;
        String timeRange;

        ProgramInfo(String title, String desc, String timeRange) {
            this.title = title;
            this.desc = desc;
            this.timeRange = timeRange;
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
    private TextView osdDesc;
    private LinearLayout drawer;
    private ListView channelListView;

    private final List<Channel> channels = new ArrayList<>();
    private final List<String> channelTitles = new ArrayList<>();
    private final Map<String, ProgramInfo> epgNow = new HashMap<>();
    private final Map<String, String> epgNameToId = new HashMap<>();

    private ArrayAdapter<String> adapter;
    private int currentIndex = -1;
    private String lastTechInfo = "";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideBanner = new Runnable() {
        @Override
        public void run() {
            if (osdBanner != null) osdBanner.setVisibility(View.GONE);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(buildUi());
        initPlayer("Mozilla/5.0");
        loadPlaylist();
        loadEpgAsync();
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private void initPlayer(String userAgent) {
        releasePlayer();
        httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent(userAgent)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10000)
                .setReadTimeoutMs(12000);

        player = new ExoPlayer.Builder(this)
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

        osdDesc = new TextView(this);
        osdDesc.setTextColor(Color.parseColor("#94A3B8"));
        osdDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        osdDesc.setMaxLines(2);
        osdDesc.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(3);
        osdBanner.addView(osdDesc, descLp);

        // Channel list drawer on the left
        drawer = new LinearLayout(this);
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setBackgroundColor(Color.parseColor("#EE0A0E17"));
        drawer.setPadding(dp(16), dp(20), dp(16), dp(20));
        FrameLayout.LayoutParams drLp = new FrameLayout.LayoutParams(
                dp(320), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.LEFT);
        root.addView(drawer, drLp);

        TextView title = new TextView(this);
        title.setText("CANALI TV");
        title.setTextColor(Color.parseColor("#60A5FA"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(8), 0, dp(8), dp(12));
        drawer.addView(title);

        channelListView = new ListView(this);
        channelListView.setDivider(null);
        channelListView.setDividerHeight(dp(4));
        channelListView.setSelector(R.drawable.channel_selector);
        adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, channelTitles) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTextColor(Color.WHITE);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                tv.setSingleLine(true);
                tv.setPadding(dp(12), dp(10), dp(12), dp(10));
                return tv;
            }
        };
        channelListView.setAdapter(adapter);
        channelListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                playChannel(position);
                drawer.setVisibility(View.GONE);
            }
        });
        drawer.addView(channelListView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        return root;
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
        if (osdTech != null) osdTech.setText(lastTechInfo);
    }

    private String normalizeKey(String s) {
        if (s == null) return "";
        String r = s.toLowerCase(Locale.ROOT);
        r = r.replaceFirst("^it\\s*-\\s*", "");
        r = r.replaceAll("[^a-z0-9]", "");
        return r;
    }

    private ProgramInfo findCurrentProgram(Channel ch) {
        if (ch == null) return null;
        if (!ch.tvgId.isEmpty()) {
            ProgramInfo p = epgNow.get(ch.tvgId.toLowerCase(Locale.ROOT));
            if (p != null) return p;
        }
        String norm = normalizeKey(ch.name);
        if (!norm.isEmpty()) {
            String mappedId = epgNameToId.get(norm);
            if (mappedId != null) {
                ProgramInfo p = epgNow.get(mappedId);
                if (p != null) return p;
            }
            ProgramInfo direct = epgNow.get(norm);
            if (direct != null) return direct;
        }
        return null;
    }

    private void showBanner(int durationMs) {
        if (currentIndex < 0 || currentIndex >= channels.size()) return;
        Channel ch = channels.get(currentIndex);
        osdTitle.setText(ch.displayTitle());
        SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
        boolean showTech = prefs.getBoolean(MainActivity.KEY_SHOW_TECH, true);
        osdTech.setText(showTech ? lastTechInfo : "");
        osdTech.setVisibility(showTech && !lastTechInfo.isEmpty() ? View.VISIBLE : View.GONE);

        ProgramInfo prog = findCurrentProgram(ch);
        if (prog != null) {
            osdProgram.setText(prog.timeRange + "  •  " + prog.title);
            osdProgram.setVisibility(View.VISIBLE);
            if (prog.desc != null && !prog.desc.isEmpty()) {
                osdDesc.setText(prog.desc);
                osdDesc.setVisibility(View.VISIBLE);
            } else {
                osdDesc.setVisibility(View.GONE);
            }
        } else {
            osdProgram.setText("Informazioni programma non disponibili");
            osdProgram.setVisibility(View.VISIBLE);
            osdDesc.setVisibility(View.GONE);
        }

        osdBanner.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideBanner);
        handler.postDelayed(hideBanner, durationMs);
    }

    private void loadPlaylist() {
        loadingBar.setVisibility(View.VISIBLE);
        SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
        final String m3uUrl = prefs.getString(MainActivity.KEY_M3U_URL, MainActivity.DEFAULT_M3U_URL);

        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<Channel> parsed = new ArrayList<>();
                try {
                    BufferedReader br;
                    HttpURLConnection conn = null;
                    if ("builtin://italy".equals(m3uUrl)) {
                        br = new BufferedReader(new InputStreamReader(
                                getResources().openRawResource(R.raw.italy_clean), "UTF-8"));
                    } else {
                        conn = (HttpURLConnection) new URL(m3uUrl).openConnection();
                        conn.setConnectTimeout(10000);
                        conn.setReadTimeout(12000);
                        conn.setRequestProperty("User-Agent", "Mozilla/5.0");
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
                    br.close();
                    if (conn != null) conn.disconnect();
                } catch (final Exception e) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            loadingBar.setVisibility(View.GONE);
                            Toast.makeText(TvActivity.this, "Errore caricamento lista M3U", Toast.LENGTH_LONG).show();
                        }
                    });
                    return;
                }

                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        loadingBar.setVisibility(View.GONE);
                        channels.clear();
                        channelTitles.clear();
                        channels.addAll(parsed);
                        for (int i = 0; i < channels.size(); i++) {
                            channelTitles.add(channels.get(i).displayTitle());
                        }
                        adapter.notifyDataSetChanged();
                        if (channels.isEmpty()) {
                            Toast.makeText(TvActivity.this, "Nessun canale trovato nella lista", Toast.LENGTH_LONG).show();
                        } else {
                            SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
                            String savedUrl = prefs.getString(KEY_LAST_CH_URL, "");
                            int savedIdx = prefs.getInt(KEY_LAST_CH_INDEX, -1);
                            int startIdx = 0;
                            boolean hadSaved = false;
                            if (!savedUrl.isEmpty()) {
                                for (int i = 0; i < channels.size(); i++) {
                                    if (savedUrl.equals(channels.get(i).url)) {
                                        startIdx = i;
                                        hadSaved = true;
                                        break;
                                    }
                                }
                            }
                            if (!hadSaved && savedIdx >= 0 && savedIdx < channels.size()) {
                                startIdx = savedIdx;
                                hadSaved = true;
                            }
                            if (hadSaved) {
                                drawer.setVisibility(View.GONE);
                            } else {
                                channelListView.requestFocus();
                            }
                            playChannel(startIdx);
                        }
                    }
                });
            }
        }).start();
    }

    private void loadEpgAsync() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                InputStream is = null;
                try {
                    conn = (HttpURLConnection) new URL(EPG_URL).openConnection();
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(20000);
                    conn.setRequestProperty("User-Agent", "Mozilla/5.0");
                    is = new GZIPInputStream(conn.getInputStream());

                    XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
                    XmlPullParser xpp = factory.newPullParser();
                    xpp.setInput(is, "UTF-8");

                    SimpleDateFormat xmlDf = new SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT);
                    SimpleDateFormat outDf = new SimpleDateFormat("HH:mm", Locale.ITALIAN);
                    long now = System.currentTimeMillis();

                    final Map<String, ProgramInfo> loadedPrograms = new HashMap<>();
                    final Map<String, String> loadedNames = new HashMap<>();

                    String curChId = null;
                    String curProgCh = null;
                    long curStart = 0;
                    long curStop = 0;
                    boolean isNow = false;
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
                                isNow = false;
                                if (s != null && e != null && curProgCh != null) {
                                    try {
                                        Date ds = xmlDf.parse(s);
                                        Date de = xmlDf.parse(e);
                                        if (ds != null && de != null) {
                                            curStart = ds.getTime();
                                            curStop = de.getTime();
                                            if (curStart <= now && now < curStop) {
                                                isNow = true;
                                                curProgCh = curProgCh.toLowerCase(Locale.ROOT);
                                                curTitle = "";
                                                curDesc = "";
                                            }
                                        }
                                    } catch (Exception ignored) {}
                                }
                            }
                        } else if (event == XmlPullParser.TEXT) {
                            String txt = xpp.getText();
                            if (txt != null) {
                                if ("display-name".equals(curTag) && curChId != null) {
                                    String norm = normalizeKey(txt);
                                    if (!norm.isEmpty()) loadedNames.put(norm, curChId);
                                } else if (isNow && "title".equals(curTag)) {
                                    curTitle = txt.trim();
                                } else if (isNow && "desc".equals(curTag)) {
                                    curDesc = txt.trim();
                                }
                            }
                        } else if (event == XmlPullParser.END_TAG) {
                            String name = xpp.getName();
                            if ("channel".equals(name)) {
                                curChId = null;
                            } else if ("programme".equals(name)) {
                                if (isNow && curProgCh != null && curTitle != null && !curTitle.isEmpty()) {
                                    String tr = outDf.format(new Date(curStart)) + "–" + outDf.format(new Date(curStop));
                                    loadedPrograms.put(curProgCh, new ProgramInfo(curTitle, curDesc != null ? curDesc : "", tr));
                                }
                                isNow = false;
                                curProgCh = null;
                            }
                            curTag = null;
                        }
                        event = xpp.next();
                    }

                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            epgNameToId.clear();
                            epgNameToId.putAll(loadedNames);
                            epgNow.clear();
                            epgNow.putAll(loadedPrograms);
                            if (osdBanner != null && osdBanner.getVisibility() == View.VISIBLE) {
                                showBanner(4500);
                            }
                        }
                    });
                } catch (Exception ignored) {
                } finally {
                    try { if (is != null) is.close(); } catch (Exception ignored) {}
                    if (conn != null) conn.disconnect();
                }
            }
        }).start();
    }

    private void playChannel(int index) {
        if (channels.isEmpty()) return;
        if (index < 0) index = channels.size() - 1;
        if (index >= channels.size()) index = 0;
        currentIndex = index;
        Channel ch = channels.get(index);
        getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_CH_URL, ch.url)
                .putInt(KEY_LAST_CH_INDEX, index)
                .apply();
        lastTechInfo = "";
        loadingBar.setVisibility(View.VISIBLE);
        showBanner(5500);

        String ua = "Mozilla/5.0";
        Matcher uaMatcher = Pattern.compile("forceUserAgent=([^&]+)").matcher(ch.url);
        if (uaMatcher.find()) {
            ua = uaMatcher.group(1);
        } else if (ch.url.toLowerCase(Locale.ROOT).contains("rai.it")) {
            ua = "rainet/4.0.5";
        }
        if (player == null) {
            initPlayer(ua);
        } else if (httpFactory != null) {
            httpFactory.setUserAgent(ua);
        }
        MediaItem item = MediaItem.fromUri(Uri.parse(ch.url));
        player.setMediaItem(item);
        player.prepare();
        player.setPlayWhenReady(true);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (drawer.getVisibility() == View.GONE) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_CHANNEL_UP) {
                playChannel(currentIndex - 1);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) {
                playChannel(currentIndex + 1);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_INFO) {
                showBanner(5500);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                drawer.setVisibility(View.VISIBLE);
                if (currentIndex >= 0) channelListView.setSelection(currentIndex);
                channelListView.requestFocus();
                return true;
            }
        } else {
            if (keyCode == KeyEvent.KEYCODE_BACK && currentIndex >= 0) {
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
        releasePlayer();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (player == null && !channels.isEmpty() && currentIndex >= 0) {
            playChannel(currentIndex);
        }
    }
}
