package mn.mondrive.app;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentCallbacks;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.util.DisplayMetrics;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

public class MainActivity extends Activity implements LocationListener {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int BG = 0xFF10191B, PANEL = 0xFF1B282B, TEXT = 0xFFE9EEE9, AMBER = 0xFFF0A83C;
    private static final String NETFLIX = "com.netflix.mediaclient";
    private static final int REQ_LOCATION = 7;
    private static final long UPDATE_EVERY = 3 * 60 * 60 * 1000L;

    // YouTube бичлэг бүрийн хадмалыг автоматаар монгол руу орчуулна (тоглуулагчийн дотоод API).
    // Хадмалгүй бичлэгийг орчуулах боломжгүй. Бичлэг солигдох бүрт дахин тохируулна.
    private static final String CAPTION_JS =
            "(function(){if(window.__mnCCv2)return;window.__mnCCv2=1;var last='',attempt=0;function tick(){try{var p=document.querySelector('#movie_player')||document.querySelector('.html5-video-player');if(!p||!p.getOption||!p.setOption)return;var d=p.getVideoData?p.getVideoData():{},id=d.video_id||location.href;if(id!==last){last=id;attempt=0}var c=p.getOption('captions','track')||{};if(c.languageCode==='mn'||(c.translationLanguage||{}).languageCode==='mn')return;var t=p.getOption('captions','tracklist',{includeAsr:true})||[];if(!t.length){if(p.loadModule)p.loadModule('captions');return}var native=t.filter(function(x){return x.languageCode==='mn'})[0];var base=native||t.filter(function(x){return x.languageCode===c.languageCode&&x.kind===c.kind})[0]||t.filter(function(x){return x.isTranslatable!==false})[0];if(!base)return;var target={};Object.keys(base).forEach(function(k){target[k]=base[k]});if(!native)target.translationLanguage={languageCode:'mn',languageName:'Mongolian'};p.setOption('captions','track',target);attempt++;}catch(e){}}setInterval(tick,1800);document.addEventListener('yt-navigate-finish',function(){last='';setTimeout(tick,700)});tick()})()";

    private final Handler ui = new Handler(Looper.getMainLooper());

    private FrameLayout root, stage, fullscreen;
    private LinearLayout content;
    private WebView home, web;
    private Shell shell;
    private View bar, rail;
    private WindowManager wm;                  // хөвөгч цонхонд
    private WindowManager.LayoutParams wlp;
    private boolean floating;
    private VideoView video;
    private ProgressBar progress;
    private View dpad, guard, catflixDisplayButton;
    private WebChromeClient.CustomViewCallback fullscreenCallback;
    private GeolocationPermissions.Callback geoCallback;
    private String geoOrigin;
    private WebView geoWeb;
    private boolean locationPermissionPending;
    // Maps location is intentionally separate from the GPS speed/movement guard.
    private LinearLayout mapControls;
    private TextView mapStatus;
    private Button mapFollowButton, mapReturnButton;
    private LinearLayout mapRouteActions;
    private final MapRouteSession mapSession = new MapRouteSession();
    private boolean mapFollowing, mapLoading, mapUpdatesRegistered, mapAutoReload;
    private boolean mapRouteDesktop, mapRouteSwitchPending;
    private long mapRouteSwitchAt = -10000L;
    private Location mapGps, mapNetwork, mapLastCenter;
    private long mapLastCenterAt;
    private static final long MAP_MAX_AGE_MS = 15000;
    private static final long MAP_RECENTER_MS = 12000;
    private static final float MAP_RECENTER_METERS = 75f;

    private String mode = "home";     // home | youtube | tvweb | maps | zurhai | weather | valut | netflix | tv
    private String fallbackPage;
    private boolean moving;
    private boolean homeReady;
    private boolean visible;
    private long lastCheck = -UPDATE_EVERY;
    private double lastLat, lastLon;
    private boolean hasGeo;
    private int wxTemp, wxCode = -1;
    private long wxAt;
    private final Audio audio = new Audio();
    private GameServer gameServer;

    // ---------- амьдралын мөчлөг ----------

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        wm = (WindowManager) getApplicationContext().getSystemService(Context.WINDOW_SERVICE);
        gameServer = new GameServer(this);
        getApplication().registerComponentCallbacks(rotation);
        buildUi();
        RadioService.listener = new RadioService.Listener() {
            @Override public void onRadio() { pushState(); }
        };
        Updater.listener = new Updater.Listener() {
            @Override public void onUpdate() { pushState(); }
        };
        if (!hasLocation()) requestLocationAccess();
        refreshChannels();
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        if (floating) dock();
        Updater.foreground = true;
        home.onResume();
        if (web != null) web.onResume();
        startCatflixPlayerMonitor();
        if (video != null) video.start();
        startLocation();
        if (mode.equals("maps")) startMapLocation();
        if (SystemClock.elapsedRealtime() - lastCheck > UPDATE_EVERY) {
            lastCheck = SystemClock.elapsedRealtime();
            Updater.check(this);
        }
        refreshWeather();
        pushState();
    }

    @Override protected void onPause() {
        super.onPause();
        visible = false;
        Updater.foreground = false;
        CookieManager.getInstance().flush(); // нэвтрэлтийг хадгална
        if (floating) return; // цонхонд үргэлжлүүлэн ажиллана
        stopMapLocation();
        if (web != null) web.onPause();
        if (video != null) video.pause();
        home.onPause();
        ((LocationManager) getSystemService(LOCATION_SERVICE)).removeUpdates(this);
        ui.removeCallbacks(guardTimeout);
        setMoving(false);
    }

    @Override protected void onStop() {
        super.onStop();
        // Радио тоглож байхад шинэчилбэл дуу тасарна, тиймээс зөвхөн чимээгүй үед.
        if (!floating && !RadioService.active()) Updater.installInBackground(this);
    }

    @Override protected void onDestroy() {
        if (gameServer != null) gameServer.stop();
        RadioService.listener = null;
        Updater.listener = null;
        getApplication().unregisterComponentCallbacks(rotation);
        closeContent();
        if (floating) {
            dock();
            ((LocationManager) getSystemService(LOCATION_SERVICE)).removeUpdates(this);
        }
        ui.removeCallbacksAndMessages(null);
        home.destroy();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (fullscreen != null) {
            hideFullscreen();
        } else if (mode.equals("tvweb")) {
            key(KeyEvent.KEYCODE_ESCAPE);
        } else if (mode.equals("maps") && hasMapRouteUi()) {
            finishMapRoute();
        } else if (web != null && web.canGoBack()) {
            if (mode.equals("maps")) {
                mapFollowing = false;
                updateMapStatus();
            }
            web.goBack();
        } else if (!mode.equals("home")) {
            goHome();
        } else {
            home.evaluateJavascript("window.back()", new android.webkit.ValueCallback<String>() {
                @Override public void onReceiveValue(String handled) {
                    if (!"true".equals(handled) && !floating) moveTaskToBack(true);
                }
            });
        }
    }

    // ---------- дэлгэц ----------

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);

        home = new WebView(this);
        home.setBackgroundColor(BG);
        home.setOverScrollMode(View.OVER_SCROLL_NEVER);
        home.getSettings().setJavaScriptEnabled(true);
        home.getSettings().setTextZoom(100);
        home.addJavascriptInterface(new Bridge(), "App");
        home.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, String url) { return true; }
            @Override public void onPageFinished(WebView v, String url) {
                homeReady = true;
                pushChannels();
                pushState();
            }
        });
        home.loadUrl("file:///android_asset/index.html");
        root.addView(home, new FrameLayout.LayoutParams(MATCH, MATCH));

        content = new LinearLayout(this);
        content.setBackgroundColor(BG);
        content.setClickable(true);
        content.setVisibility(View.GONE);

        LinearLayout rail = new LinearLayout(this);
        this.rail = rail;
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setPadding(dp(8), dp(12), dp(8), dp(12));
        rail.addView(railButton(R.drawable.ic_home, "Нүүр", new View.OnClickListener() {
            @Override public void onClick(View v) { goHome(); }
        }));
        rail.addView(railButton(R.drawable.ic_back, "Буцах", new View.OnClickListener() {
            @Override public void onClick(View v) { onBackPressed(); }
        }));
        rail.addView(railButton(R.drawable.ic_reload, "Дахин ачаалах", new View.OnClickListener() {
            @Override public void onClick(View v) { if (web != null) web.reload(); }
        }));
        rail.addView(railButton(R.drawable.ic_float, "Цонхоор", new View.OnClickListener() {
            @Override public void onClick(View v) { startFloat(); }
        }));
        catflixDisplayButton = railButton(R.drawable.ic_size, "Catflix харагдац", new View.OnClickListener() {
            @Override public void onClick(View v) { showCatflixDisplayMenu(); }
        });
        catflixDisplayButton.setVisibility(View.GONE);
        rail.addView(catflixDisplayButton);
        content.addView(rail, new LinearLayout.LayoutParams(dp(80), MATCH));

        stage = new FrameLayout(this);
        stage.setBackgroundColor(Color.BLACK);
        content.addView(stage, new LinearLayout.LayoutParams(0, MATCH, 1f));

        progress = new ProgressBar(this);
        stage.addView(progress, new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER));
        dpad = buildDpad();
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM | Gravity.END);
        dl.setMargins(0, 0, dp(20), dp(20));
        stage.addView(dpad, dl);
        buildMapControls();
        root.addView(content, new FrameLayout.LayoutParams(MATCH, MATCH));

        guard = buildGuard();
        guard.setVisibility(View.GONE);
        root.addView(guard, new FrameLayout.LayoutParams(MATCH, MATCH));

        bar = buildBar();
        bar.setVisibility(View.GONE);
        shell = new Shell(this);
        shell.setBackgroundColor(BG);
        shell.setFitsSystemWindows(true);
        shell.addView(bar, new LinearLayout.LayoutParams(MATCH, dp(52)));
        shell.addView(root, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        setContentView(shell);
    }

    private GradientDrawable rounded(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    private ImageButton iconButton(int icon, String label, int size, View.OnClickListener l) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(icon);
        b.setContentDescription(label);
        b.setBackground(rounded(PANEL, 14));
        b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return b;
    }

    private View railButton(int icon, String label, View.OnClickListener l) {
        ImageButton b = iconButton(icon, label, 64, l);
        ((LinearLayout.LayoutParams) b.getLayoutParams()).bottomMargin = dp(12);
        return b;
    }

    private View buildDpad() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(8), dp(8), dp(8), dp(8));
        col.setBackground(rounded(0xCC10191B, 20));
        Object[][] rows = {
                {null, new int[]{R.drawable.ic_up, KeyEvent.KEYCODE_DPAD_UP}, null},
                {new int[]{R.drawable.ic_left, KeyEvent.KEYCODE_DPAD_LEFT}, new int[]{0, KeyEvent.KEYCODE_ENTER},
                        new int[]{R.drawable.ic_right, KeyEvent.KEYCODE_DPAD_RIGHT}},
                {null, new int[]{R.drawable.ic_down, KeyEvent.KEYCODE_DPAD_DOWN}, null}};
        for (Object[] r : rows) {
            LinearLayout row = new LinearLayout(this);
            for (Object cell : r) {
                View v;
                if (cell == null) {
                    v = new View(this);
                } else {
                    final int[] k = (int[]) cell;
                    View.OnClickListener l = new View.OnClickListener() {
                        @Override public void onClick(View x) { key(k[1]); }
                    };
                    if (k[0] == 0) {
                        Button ok = new Button(this);
                        ok.setText("OK");
                        ok.setTextSize(18);
                        ok.setTextColor(BG);
                        ok.setPadding(0, 0, 0, 0);
                        ok.setStateListAnimator(null);
                        ok.setBackground(rounded(AMBER, 14));
                        ok.setOnClickListener(l);
                        v = ok;
                    } else {
                        v = iconButton(k[0], "", 64, l);
                    }
                    v.setFocusable(false); // фокус WebView дээр үлдэнэ
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(64), dp(64));
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                row.addView(v, lp);
            }
            col.addView(row);
        }
        return col;
    }

    private View buildGuard() {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setGravity(Gravity.CENTER);
        g.setBackgroundColor(BG);
        g.setClickable(true);
        TextView t = new TextView(this);
        t.setText("Машин хөдөлж байна");
        t.setTextColor(TEXT);
        t.setTextSize(34);
        t.setGravity(Gravity.CENTER);
        g.addView(t);
        TextView s = new TextView(this);
        s.setText("Дуу үргэлжилнэ. Зогсоход дүрс буцаж гарна.");
        s.setTextColor(0xFFA9B8B5);
        s.setTextSize(20);
        s.setGravity(Gravity.CENTER);
        s.setPadding(dp(24), dp(10), dp(24), dp(28));
        g.addView(s);
        Button b = new Button(this);
        b.setText("Нүүр");
        b.setAllCaps(false);
        b.setTextSize(20);
        b.setTextColor(BG);
        b.setBackground(rounded(AMBER, 14));
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { goHome(); }
        });
        g.addView(b, new LinearLayout.LayoutParams(dp(180), dp(68)));
        return g;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    // ---------- хөвөгч цонх ----------

    private final ComponentCallbacks rotation = new ComponentCallbacks() {
        @Override public void onConfigurationChanged(Configuration c) {
            ui.post(new Runnable() {
                @Override public void run() { if (floating) layoutFloat(true); }
            });
        }
        @Override public void onLowMemory() {}
    };

    private SharedPreferences prefs() { return getSharedPreferences("window", MODE_PRIVATE); }

    private View buildBar() {
        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setBackgroundColor(PANEL);
        barButton(b, R.drawable.ic_home, "Нүүр", new View.OnClickListener() {
            @Override public void onClick(View v) { goHome(); }
        });
        barButton(b, R.drawable.ic_back, "Буцах", new View.OnClickListener() {
            @Override public void onClick(View v) { onBackPressed(); }
        });
        View grip = new View(this);
        GradientDrawable line = rounded(0xFF6F817E, 3);
        android.graphics.drawable.LayerDrawable g =
                new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{line});
        g.setLayerInset(0, dp(10), dp(23), dp(10), dp(23));
        grip.setBackground(g);
        grip.setContentDescription("Зөөх");
        grip.setOnTouchListener(new View.OnTouchListener() {
            float dx, dy;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (!floating) return false;
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    dx = wlp.x - e.getRawX();
                    dy = wlp.y - e.getRawY();
                } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    wlp.x = Math.round(e.getRawX() + dx);
                    wlp.y = Math.round(e.getRawY() + dy);
                    layoutFloat(false);
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    prefs().edit().putInt("x", wlp.x).putInt("y", wlp.y).apply();
                }
                return true;
            }
        });
        b.addView(grip, new LinearLayout.LayoutParams(0, MATCH, 1f));
        barButton(b, R.drawable.ic_size, "Хэмжээ солих", new View.OnClickListener() {
            @Override public void onClick(View v) {
                prefs().edit().putInt("size", (prefs().getInt("size", 0) + 1) % 3).apply();
                if (floating) layoutFloat(true);
            }
        });
        barButton(b, R.drawable.ic_full, "Бүтэн дэлгэц", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
        });
        barButton(b, R.drawable.ic_close, "Хаах", new View.OnClickListener() {
            @Override public void onClick(View v) {
                goHome();
                dock();
                stopLocation();
            }
        });
        return b;
    }

    private void barButton(LinearLayout b, int icon, String label, View.OnClickListener l) {
        ImageButton i = iconButton(icon, label, 52, l);
        i.setBackgroundColor(PANEL);
        b.addView(i);
    }

    private void startFloat() {
        if (floating) return;
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            toast("MonDrive-д бусад аппын дээр гарах зөвшөөрөл өгөөд буцаж ирнэ үү");
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                toast("Энэ машинд тохиргооны цонх алга. ADB-ээр зөвшөөрөл өгнө үү.");
            }
            return;
        }
        ViewGroup parent = (ViewGroup) shell.getParent();
        parent.removeView(shell);
        wlp = new WindowManager.LayoutParams(1, 1,
                Build.VERSION.SDK_INT >= 26 ? 2038 : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT);
        wlp.gravity = Gravity.TOP | Gravity.START;
        wlp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
        wlp.x = prefs().getInt("x", Integer.MAX_VALUE / 2); // анх баруун талд
        wlp.y = prefs().getInt("y", 0);
        floating = true;
        applyMode();
        sizeFloat();
        try {
            wm.addView(shell, wlp);
        } catch (RuntimeException e) {
            floating = false;
            applyMode();
            setContentView(shell);
            toast("Цонх нээгдсэнгүй");
            return;
        }
        shell.listener = new Shell.Listener() {
            @Override public void onTouchInside(boolean inside) { focusFloat(inside); }
            @Override public void onBack() { onBackPressed(); }
        };
        Compat.startForeground(this, new Intent(this, FloatService.class));
        pushState();
        moveTaskToBack(true);
    }

    /** Цонхыг хааж, дэлгэцийг Activity руу буцаана. */
    private void dock() {
        if (!floating) return;
        floating = false;
        shell.listener = null;
        try {
            wm.removeViewImmediate(shell);
        } catch (IllegalArgumentException ignored) {
        }
        applyMode();
        setContentView(shell);
        stopService(new Intent(this, FloatService.class));
        pushState();
    }

    private void applyMode() {
        bar.setVisibility(floating ? View.VISIBLE : View.GONE);
        rail.setVisibility(floating ? View.GONE : View.VISIBLE);
        float k = floating ? 0.72f : 1f;
        dpad.setPivotX(dp(226));
        dpad.setPivotY(dp(226));
        dpad.setScaleX(k);
        dpad.setScaleY(k);
    }

    /** Гар бичих үед л фокус авна. Бусад үед доорх апп (камер) хэвээрээ удирдагдана. */
    private void focusFloat(boolean on) {
        if (!floating) return;
        int f = on ? wlp.flags & ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                : wlp.flags | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        if (f == wlp.flags) return;
        wlp.flags = f;
        wm.updateViewLayout(shell, wlp);
    }

    private void sizeFloat() {
        DisplayMetrics m = new DisplayMetrics();
        wm.getDefaultDisplay().getMetrics(m);
        boolean wide = m.widthPixels >= m.heightPixels;
        int size = prefs().getInt("size", 0); // 0 тал, 1 гуравны нэг, 2 жижиг
        if (size == 2) {
            wlp.width = Math.round(m.widthPixels * (wide ? 0.42f : 0.66f));
            wlp.height = Math.min(m.heightPixels, Math.round(wlp.width * 9f / 16f) + dp(52));
        } else {
            float k = size == 0 ? 0.5f : 0.34f;
            wlp.width = wide ? Math.round(m.widthPixels * k) : m.widthPixels;
            wlp.height = wide ? m.heightPixels : Math.round(m.heightPixels * k);
        }
        wlp.x = Math.max(0, Math.min(wlp.x, m.widthPixels - wlp.width));
        wlp.y = Math.max(0, Math.min(wlp.y, m.heightPixels - wlp.height));
    }

    private void layoutFloat(boolean save) {
        sizeFloat();
        wm.updateViewLayout(shell, wlp);
        if (save) prefs().edit().putInt("x", wlp.x).putInt("y", wlp.y).apply();
    }

    private void stopLocation() {
        ((LocationManager) getSystemService(LOCATION_SERVICE)).removeUpdates(this);
        ui.removeCallbacks(guardTimeout);
        setMoving(false);
    }

    // ---------- агуулга ----------

    private void closeContent() {
        ui.removeCallbacks(catflixPlayerMonitor);
        catflixPlayerWasActive = false;
        catflixZoomAttempts = 0;
        ui.removeCallbacks(keepPlaying);
        stopMapLocation();
        mapFollowing = false;
        mapLoading = false;
        mapAutoReload = false;
        mapRouteDesktop = false;
        mapRouteSwitchPending = false;
        mapLastCenter = null;
        if (mapControls != null) mapControls.setVisibility(View.GONE);
        clearGeoPrompt(true);
        hideFullscreen();
        fallbackPage = null;
        if (web != null) {
            stage.removeView(web);
            web.stopLoading();
            web.destroy();
            web = null;
        }
        if (video != null) {
            video.stopPlayback();
            stage.removeView(video);
            video = null;
        }
    }

    private static boolean isPage(String m) {
        return m.equals("maps") || m.equals("zurhai") || m.equals("weather") || m.equals("valut");
    }

    private android.webkit.ValueCallback<Uri[]> gameFileCallback;
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 8192 && gameFileCallback != null) {
            gameFileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
            gameFileCallback = null;
        }
    }

    private void openGames() {
        if (gameServer == null || !gameServer.start()) {
            toast("Тоглоомын сервер эхэлж чадсангүй");
            return;
        }
        openWeb("game", "http://127.0.0.1:" + gameServer.port() + "/game.html");
    }

    private void goHome() {
        if (gameServer != null) gameServer.stop();

        mapSession.clear();
        closeContent();
        mode = "home";
        content.setVisibility(View.GONE);
        home.requestFocus();
        updateGuard();
    }

    private void showContent(String m) {
        boolean sameMap = mode.equals("maps") && m.equals("maps");
        // Preserve the latest measured GPS fix and in-memory route across mobile/desktop WebView swaps.
        Location savedGps = sameMap ? mapGps : null, savedNetwork = sameMap ? mapNetwork : null;
        if (!sameMap) mapSession.clear();
        closeContent();
        if (sameMap) {
            mapGps = savedGps;
            mapNetwork = savedNetwork;
        }
        mode = m;
        catflixDisplayButton.setVisibility(m.equals("netflix") ? View.VISIBLE : View.GONE);
        dpad.setVisibility(m.equals("tvweb") ? View.VISIBLE : View.GONE);
        progress.setVisibility(View.VISIBLE);
        content.setVisibility(View.VISIBLE);
        updateGuard();
    }

    private void openWeb(String m, String url) {
        if (!isPage(m)) RadioService.stop(this);
        showContent(m);
        final boolean routeDesktop = m.equals("maps") && isMapDirectionsPage(url);
        if (m.equals("maps")) mapRouteDesktop = routeDesktop;
        final WebView w = new WebView(this);
        web = w;
        w.setBackgroundColor(BG);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setGeolocationEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setAllowFileAccess(false);
        if (m.equals("netflix")) {
            s.setSupportZoom(true);
            s.setBuiltInZoomControls(true);
            s.setDisplayZoomControls(false);
            s.setTextZoom(100);
            // Default to the natural full-width viewport; forced phone fit is opt-in.
            s.setLoadWithOverviewMode(!"phone".equals(catflixDisplayProfile()));
            w.setInitialScale(0);
        }
        if (m.equals("zurhai")) {
            s.setTextZoom(100);
            s.setSupportZoom(true);
            s.setBuiltInZoomControls(true);
            s.setDisplayZoomControls(false);
            s.setCacheMode(WebSettings.LOAD_DEFAULT);
            w.setInitialScale(0);
        }
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        if (m.equals("tvweb")) s.setUserAgentString(Config.YOUTUBE_TV_UA);
        // Preserve the tested mobile GPS view; request desktop browser rendering only for routes.
        if (routeDesktop) s.setUserAgentString(desktopUa(s.getUserAgentString()));
        // Catflix uses the actual Android WebView/Chrome version, in mobile layout.
        // Head units sometimes report a tablet UA without the Mobile token.
        if (m.equals("netflix")) {
            String ua = s.getUserAgentString();
            if (ua != null && !ua.contains("Mobile") && ua.contains("Safari/")) {
                s.setUserAgentString(ua.replace("Safari/", "Mobile Safari/"));
            }
        }
        if (m.equals("maps")) {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            // Keep Maps in this WebView; do not create popups or dispatch APK downloads.
            s.setSupportMultipleWindows(false);
            s.setJavaScriptCanOpenWindowsAutomatically(false);
            s.setAllowContentAccess(false);
            w.setDownloadListener(new android.webkit.DownloadListener() {
                @Override public void onDownloadStart(String u, String agent, String disposition, String mime, long length) {
                    if (web == w) toast("Газрын зургийг MonDrive дотор ашиглана уу");
                }
            });
            w.setOnTouchListener(new View.OnTouchListener() {
                @Override public boolean onTouch(View v, MotionEvent event) {
                    // Never reload over a user search, pan, zoom or directions interaction.
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN && mapFollowing) {
                        mapFollowing = false;
                        updateMapStatus();
                    }
                    return false;
                }
            });
        }
        if (m.equals("spotify")) {
            s.setUserAgentString(desktopUa(s.getUserAgentString()).replace("X11; Linux x86_64", "Windows NT 10.0; Win64; x64"));
            w.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            s.setCacheMode(WebSettings.LOAD_DEFAULT);
        }
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest request) {
                if (m.equals("maps")) {
                    String target = request.getUrl().toString();
                    if (!request.isForMainFrame()) return blockMapNavigation(target);
                    return handleMapNavigation(v, target);
                }
                return shouldOverrideUrlLoading(v, request.getUrl().toString());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, String u) {
                // Maps: convert recognized route links to in-app HTTPS previews, never start another app.
                if (m.equals("maps")) return handleMapNavigation(v, u);
                // "Аппыг суулга/нээх" рүү үсрэхээс сэргийлнэ. Бүх зүйл вэбэд үлдэнэ.
                if (m.equals("spotify") && !(u.startsWith("https://") || u.startsWith("http://"))) return true;
                if (u.startsWith("market:") || u.contains("play.google.com")) return true;
                // Газрын зургийн жолоодлого апп руу үсрэхгүй, вэбэд үлдэнэ.
                if (u.startsWith("geo:") || u.startsWith("google.navigation:") || u.startsWith("comgooglemaps:")) {
                    return true;
                }
                if (u.startsWith("http://") || u.startsWith("https://")) return false;
                if (u.startsWith("intent:")) {
                    try {
                        String f = Intent.parseUri(u, Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url");
                        if (f != null && f.startsWith("https://") && !f.contains("play.google.com")) v.loadUrl(f);
                    } catch (Exception ignored) {
                    }
                }
                return true; // бусад апп руу автоматаар үсрэхгүй
            }
            @Override public void doUpdateVisitedHistory(WebView v, String u, boolean reload) {
                super.doUpdateVisitedHistory(v, u, reload);
                if (m.equals("maps") && web == v && isMapDirectionsPage(u)) {
                    mapFollowing = false;
                    if (!checkMapRouteOrigin(v, u) && !routeDesktop) queueMapRoute(v, routePreviewUrl(u));
                }
            }
            @Override public void onPageStarted(WebView v, String u, Bitmap i) {
                if (web != v) return;
                progress.setVisibility(View.VISIBLE);
                if (m.equals("maps")) {
                    if (blockMapNavigation(u)) {
                        // Defense in depth for navigations not reported to shouldOverrideUrlLoading.
                        v.stopLoading();
                        mapLoading = false;
                        mapAutoReload = false;
                        progress.setVisibility(View.GONE);
                        updateMapStatus();
                        return;
                    }
                    mapLoading = true;
                    if (!isMapPage(u) || isMapDirectionsPage(u)) mapFollowing = false;
                    updateMapStatus();
                }
            }
            @Override public void onPageFinished(WebView v, String u) {
                progress.setVisibility(View.GONE);
                if (m.equals("maps") && web == v) {
                    mapLoading = false;
                    if (isMapPage(u)) {
                        dismissAppPrompt(v);
                        if (isMapDirectionsPage(u) && !checkMapRouteOrigin(v, u) && !routeDesktop)
                            queueMapRoute(v, routePreviewUrl(u));
                        // Automatic recenter operations must not fill the back history.
                        if (mapAutoReload && mapFollowing) v.clearHistory();
                    } else mapFollowing = false;
                    mapAutoReload = false;
                    updateMapStatus();
                }
                if (m.equals("netflix") && web == v && isCatflixSite(u)) {
                    applyCatflixCompat(v);
                }
                if (m.equals("zurhai") || m.equals("weather") || m.equals("valut")) {
                    String host = Uri.parse(u).getHost();
                    if (host != null && (host.equalsIgnoreCase("gogo.mn") || host.toLowerCase(java.util.Locale.ROOT).endsWith(".gogo.mn"))) {
                        try (InputStream in = getAssets().open("gogo-compat.js")) {
                            ByteArrayOutputStream out = new ByteArrayOutputStream();
                            byte[] buf = new byte[4096]; int n;
                            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                            v.evaluateJavascript(out.toString("UTF-8"), null);
                        } catch (IOException e) { android.util.Log.w("MonDriveGoGo", "CSS compatibility", e); }
                    }
                }
                if (m.equals("spotify")) {
                    CookieManager.getInstance().flush();
                    v.evaluateJavascript("(function(){if(location.hostname!=='open.spotify.com')return 'skip';return JSON.stringify({eme:!!navigator.requestMediaKeySystemAccess,media:!!window.MediaSource})})()", new android.webkit.ValueCallback<String>() {
                        @Override public void onReceiveValue(String result) {
                            android.util.Log.i("MonDriveSpotify", "Web player capabilities: " + result);
                            if (result != null && (result.contains("eme\\\":false") || result.contains("media\\\":false"))) toast("Spotify: WebView DRM / media дэмжлэг дутуу байж болзошгүй");
                        }
                    });
                }
                if (m.equals("youtube") || m.equals("tvweb")) v.evaluateJavascript(CAPTION_JS, null);
            }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onCreateWindow(WebView v, boolean dialog, boolean userGesture, android.os.Message resultMsg) {
                if (m.equals("maps")) return false;
                return super.onCreateWindow(v, dialog, userGesture, resultMsg);
            }
            @Override public boolean onShowFileChooser(WebView v, android.webkit.ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (!m.equals("game") || floating) return false;
                if (gameFileCallback != null) gameFileCallback.onReceiveValue(null);
                gameFileCallback = cb;
                try { startActivityForResult(params.createIntent(), 8192); }
                catch (Exception e) { gameFileCallback.onReceiveValue(null); gameFileCallback = null; }
                return true;
            }
            @Override public void onProgressChanged(WebView v, int p) { if (p > 70) progress.setVisibility(View.GONE); }
            @Override public void onShowCustomView(View v, CustomViewCallback cb) { showFullscreen(v, cb); }
            @Override public void onHideCustomView() { hideFullscreen(); }
            @Override public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                if (web != w || !m.equals("maps") || !isMapOrigin(origin) || !isMapPage(w.getUrl())) {
                    cb.invoke(origin, false, false);
                } else if (hasMapPermission()) {
                    cb.invoke(origin, true, false);
                } else if (floating || Build.VERSION.SDK_INT < 23) {
                    cb.invoke(origin, false, false);
                } else {
                    clearGeoPrompt(true);
                    geoCallback = cb;
                    geoOrigin = origin;
                    geoWeb = w;
                    requestLocationAccess();
                }
            }
            @Override public void onGeolocationPermissionsHidePrompt() {
                if (geoWeb == w) clearGeoPrompt(false);
            }
            // Цонхны горимд Activity далд байгаа тул цонх нь харагдахгүй, хуудас гацахаас сэргийлнэ.
            @Override public boolean onJsAlert(WebView v, String u, String msg, JsResult r) {
                if (!floating) return false;
                toast(msg);
                r.confirm();
                return true;
            }
            @Override public boolean onJsConfirm(WebView v, String u, String msg, JsResult r) {
                if (!floating) return false;
                toast(msg);
                r.cancel();
                return true;
            }
            @Override public void onPermissionRequest(PermissionRequest r) {
                for (String x : r.getResources()) {
                    if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(x)) {
                        r.grant(new String[]{x});
                        return;
                    }
                }
                r.deny();
            }
        });
        stage.addView(w, 0, new FrameLayout.LayoutParams(MATCH, MATCH));
        if (m.equals("netflix")) {
            w.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View view, int left, int top, int right, int bottom,
                        int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    if (web == w && right - left > 0 && right - left != oldRight - oldLeft
                            && isCatflixSite(w.getUrl())) {
                        w.evaluateJavascript("if(window.__mondriveCatflixFit)window.__mondriveCatflixFit("
                                + (right - left) + ",'" + catflixDisplayProfile() + "');", null);
                    }
                }
            });
        }
        w.requestFocus();
        if (m.equals("maps")) {
            mapFollowing = !routeDesktop && hasMapPermission(); // routes must not be replaced by GPS recentering
            mapLastCenterAt = 0;
            mapLoading = true;
            mapControls.setVisibility(View.VISIBLE);
            startMapLocation();
            if (!hasMapPermission() && !floating) requestLocationAccess();
        }
        w.loadUrl(url);
    }

    private static boolean isCatflixSite(String url) {
        if (url == null) return false;
        Uri uri = Uri.parse(url);
        String host = uri.getHost();
        return "https".equalsIgnoreCase(uri.getScheme()) && host != null
                && (host.equalsIgnoreCase("catflix.mov") || host.toLowerCase(java.util.Locale.ROOT).endsWith(".catflix.mov"));
    }

    private String catflixDisplayProfile() {
        String p = prefs().getString("catflix_display_v2", "adaptive");
        return "phone".equals(p) || "original".equals(p) ? p : "adaptive";
    }

    private void showCatflixDisplayMenu() {
        if (!mode.equals("netflix") || web == null || !isCatflixSite(web.getUrl())) return;
        if (moving || floating) { toast("Зогссон үедээ үндсэн цонхонд харагдац сонгоно уу"); return; }
        final String[] profiles = new String[]{"adaptive", "phone", "original"};
        String profile = catflixDisplayProfile();
        int current = "phone".equals(profile) ? 1 : "original".equals(profile) ? 2 : 0;
        new android.app.AlertDialog.Builder(this).setTitle("Catflix харагдац")
                .setSingleChoiceItems(new String[]{"Нийцтэй — дэлгэцийн өргөн", "Утасны загвар", "Сайтын анхны харагдац"}, current,
                        new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int which) {
                                d.dismiss();
                                if (moving || !mode.equals("netflix") || web == null || !isCatflixSite(web.getUrl())) return;
                                String url = web.getUrl();
                                prefs().edit().putString("catflix_display_v2", profiles[which]).apply();
                                openWeb("netflix", url);
                            }
                        })
                .setNegativeButton("Болих", null).show();
    }

    private void applyCatflixCompat(WebView view) {
        // The original mode is an actionable fallback: do not inject or replace any site CSS.
        String profile = catflixDisplayProfile();
        if ("original".equals(profile)) return;
        try (InputStream in = getAssets().open("catflix-compat.js")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            int width = view.getWidth();
            view.evaluateJavascript(out.toString("UTF-8")
                    + "\n;if(window.__mondriveCatflixFit)window.__mondriveCatflixFit(" + width + ",'" + profile + "');", null);
        } catch (IOException e) { android.util.Log.w("MonDriveCatflix", "CSS compatibility", e); }
        try (InputStream in = getAssets().open("catflix-player-fit.js")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            view.evaluateJavascript(out.toString("UTF-8"), null);
            catflixPlayerWasActive = false;
            catflixZoomAttempts = 0;
            startCatflixPlayerMonitor();
        } catch (IOException e) { android.util.Log.w("MonDriveCatflix", "Player fit", e); }
    }

    private boolean catflixPlayerWasActive;
    private int catflixZoomAttempts;

    private void startCatflixPlayerMonitor() {
        ui.removeCallbacks(catflixPlayerMonitor);
        if (web != null && mode.equals("netflix") && isCatflixSite(web.getUrl())
                && !"original".equals(catflixDisplayProfile()) && visible) {
            ui.postDelayed(catflixPlayerMonitor, 350);
        }
    }

    // Reset an inherited WebView pinch scale only when the actual player is active.
    private final Runnable catflixPlayerMonitor = new Runnable() {
        @Override public void run() {
            final WebView v = web;
            if (v == null || !visible || !mode.equals("netflix") || !isCatflixSite(v.getUrl())
                    || "original".equals(catflixDisplayProfile())) return;
            if (!moving && !floating) {
                v.evaluateJavascript("window.__mondriveCatflixPlayerInfo?window.__mondriveCatflixPlayerInfo():null",
                        new android.webkit.ValueCallback<String>() {
                    @Override public void onReceiveValue(String result) {
                        if (web != v || !visible || moving || floating || !mode.equals("netflix")
                                || !isCatflixSite(v.getUrl()) || result == null) return;
                        try {
                            JSONObject state = new JSONObject(result);
                            boolean active = state.optBoolean("active");
                            if (active != catflixPlayerWasActive) catflixZoomAttempts = 0;
                            catflixPlayerWasActive = active;
                            double scale = state.optDouble("scale", 1);
                            if (active && scale > 0 && Math.abs(scale - 1) > 0.08
                                    && catflixZoomAttempts < 2 && Build.VERSION.SDK_INT >= 21) {
                                catflixZoomAttempts++;
                                v.zoomBy((float)Math.max(0.25, Math.min(4, 1 / scale)));
                            }
                        } catch (Exception ignored) { }
                    }
                });
            }
            ui.postDelayed(this, 900);
        }
    };

    /** Netflix утасны хөтөч дээр апп руу шилжүүлдэг тул компьютерийн хувилбарыг хүснэ. Chrome-ийн хувилбар нь жинхэнэ. */
    private static String desktopUa(String ua) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Chrome/([0-9.]+)").matcher(ua);
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"
                + (m.find() ? m.group(1) : "117.0.0.0") + " Safari/537.36";
    }

    private void openTv(JSONObject ch) {
        String stream = ch.optString("stream"), page = ch.optString("page");
        if (stream.isEmpty()) {
            openWeb("youtube", page);
            return;
        }
        RadioService.stop(this);
        showContent("tv");
        fallbackPage = page;
        final VideoView v = new VideoView(this);
        video = v;
        v.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override public void onPrepared(MediaPlayer mp) {
                progress.setVisibility(View.GONE);
                if (visible || floating) mp.start();
            }
        });
        v.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override public boolean onError(MediaPlayer mp, int what, int extra) {
                tvFailed(v);
                return true;
            }
        });
        v.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override public void onCompletion(MediaPlayer mp) { tvFailed(v); }
        });
        stage.addView(v, 0, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
        v.setVideoURI(Uri.parse(stream));
        ui.postDelayed(new Runnable() {
            @Override public void run() { if (video == v && !v.isPlaying() && (visible || floating)) tvFailed(v); }
        }, 20000);
    }

    /** Шууд урсгал ажиллахгүй бол сувгийн албан ёсны хуудсыг нээнэ. */
    private void tvFailed(final VideoView v) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (video != v) return;
                String page = fallbackPage;
                if (page == null || page.isEmpty()) {
                    toast("Суваг нээгдсэнгүй");
                    goHome();
                } else {
                    toast("Сувгийн вэб хуудсыг нээж байна");
                    openWeb("youtube", page);
                }
            }
        });
    }

    private void showFullscreen(View v, WebChromeClient.CustomViewCallback cb) {
        if (fullscreen != null) {
            cb.onCustomViewHidden();
            return;
        }
        fullscreen = new FrameLayout(this);
        fullscreen.setBackgroundColor(Color.BLACK);
        fullscreen.addView(v, new FrameLayout.LayoutParams(MATCH, MATCH));
        fullscreenCallback = cb;
        root.addView(fullscreen, root.indexOfChild(guard), new FrameLayout.LayoutParams(MATCH, MATCH));
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }

    private void hideFullscreen() {
        if (fullscreen == null) return;
        fullscreen.removeAllViews();
        root.removeView(fullscreen);
        fullscreen = null;
        WebChromeClient.CustomViewCallback cb = fullscreenCallback;
        fullscreenCallback = null;
        if (cb != null) cb.onCustomViewHidden();
        getWindow().getDecorView().setSystemUiVisibility(0);
    }

    /** "Аппаар нээх үү?" цонх гарвал "Веб дээр үзэх"-ийг нь дарж, вэбэд үлдэнэ. */
    private void dismissAppPrompt(final WebView v) {
        final String js =
                "(function(){if(location.protocol!=='https:'||['google.com','www.google.com','maps.google.com'].indexOf(location.hostname)<0)return 0;"
                + "var w=['веб дээр','вэб дээр','вэбээр үргэлжлүүлэх','web version','continue on web','continue on the web','continue in browser','continue in your browser','use web','use the web version','stay in browser','stay on web'];"
                + "var a=document.querySelectorAll('a,button,div[role=button]');"
                + "for(var i=0;i<a.length;i++){var el=a[i],t=(el.innerText||el.getAttribute('aria-label')||'').trim().toLowerCase();"
                + "if(!el.getClientRects().length||w.indexOf(t)<0)continue;"
                + "var h=el.getAttribute('href');if(h&&(/^(intent:|market:|geo:|google[.]navigation:|comgooglemaps:)/i.test(h)||/play[.]google[.]com/i.test(h)))continue;"
                + "el.click();return 1}return 0})()";
        for (int delay = 300; delay <= 3000; delay += 900) {
            ui.postDelayed(new Runnable() {
                @Override public void run() {
                    if (web == v && mode.equals("maps") && isMapPage(v.getUrl())) v.evaluateJavascript(js, null);
                }
            }, delay);
        }
    }

    private void key(int code) {
        if (web == null) return;
        web.requestFocus();
        web.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        web.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    private void openSpotify() {
        try { if (launch("com.spotify.music")) return; } catch (Exception ignored) {}
        if (floating) { toast("Spotify апп суулгах эсвэл үндсэн цонхоор Chrome нээнэ үү"); }
        else {
            new android.app.AlertDialog.Builder(this)
                .setTitle("Spotify")
                .setMessage("Дотоод WebView Spotify DRM дэмжихгүй байж болно. Албан ёсны апп эсвэл дэмжигдсэн браузер ашиглана уу.")
                .setPositiveButton("Spotify суулгах", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.spotify.music"))); }
                        catch (Exception e) { openSpotifyUrl("https://www.spotify.com/download/android/"); }
                    }
                })
                .setNeutralButton("Браузер", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) { openSpotifyUrl("https://open.spotify.com/"); }
                }).setNegativeButton("Буцах", null).show();
        }
    }

    private void openSpotifyUrl(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.setPackage("com.android.chrome");
            startActivity(i);
        } catch (Exception e) {
            try { startActivity(Intent.createChooser(new Intent(Intent.ACTION_VIEW, Uri.parse(url)), "Браузер сонгох")); }
            catch (Exception ignored) { toast("Дэмжигдсэн браузер олдсонгүй"); }
        }
    }

    private boolean launch(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return false;
        startActivity(i);
        return true;
    }

    // ---------- газрын зураг / GPS ----------
    // No ACTION_VIEW or external app launch is allowed from this mode.
    private static boolean blockMapNavigation(String value) {
        if (value == null || value.isEmpty()) return true;
        Uri uri = Uri.parse(value);
        String host = uri.getHost();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || uri.getUserInfo() != null) return true;
        host = host.toLowerCase(java.util.Locale.ROOT);
        // Block update/install storefronts, including subdomains and trailing DNS dots.
        while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        if (host.equals("play.google.com") || host.endsWith(".play.google.com")
                || host.equals("market.android.com") || host.endsWith(".market.android.com")
                || host.equals("apps.apple.com") || host.equals("itunes.apple.com")) return true;
        return false;
    }

    private static boolean isMapOrigin(String value) {
        if (value == null) return false;
        Uri uri = Uri.parse(value);
        String host = uri.getHost();
        return "https".equalsIgnoreCase(uri.getScheme()) && (uri.getPort() == -1 || uri.getPort() == 443)
                && ("www.google.com".equalsIgnoreCase(host) || "maps.google.com".equalsIgnoreCase(host)
                || "google.com".equalsIgnoreCase(host));
    }

    private static boolean isMapPage(String value) {
        if (!isMapOrigin(value)) return false;
        Uri uri = Uri.parse(value);
        String path = uri.getPath();
        return "maps.google.com".equalsIgnoreCase(uri.getHost()) || "/maps".equals(path)
                || (path != null && path.startsWith("/maps/"));
    }

    private static String mapUrl(Location location) {
        Uri.Builder url = Uri.parse("https://www.google.com/maps/@").buildUpon()
                .appendQueryParameter("api", "1").appendQueryParameter("map_action", "map")
                .appendQueryParameter("layer", "traffic").appendQueryParameter("hl", "mn");
        if (location != null) {
            url.appendQueryParameter("center", String.format(java.util.Locale.US, "%.6f,%.6f",
                    location.getLatitude(), location.getLongitude())).appendQueryParameter("zoom", "16");
        }
        return url.build().toString();
    }

    private static boolean isMapDirectionsPage(String value) {
        if (!isMapPage(value)) return false;
        Uri uri = Uri.parse(value);
        String path = uri.getPath();
        return "/maps/dir".equals(path) || (path != null && path.startsWith("/maps/dir/"))
                || uri.getQueryParameter("daddr") != null;
    }

    /** Official Maps URL; do not request native turn-by-turn navigation. */
    private static String mapCoordinates(Location fix) {
        return fix == null ? null : String.format(java.util.Locale.US, "%.6f,%.6f",
                fix.getLatitude(), fix.getLongitude());
    }

    private static String mapDirectionsUrl(Location origin, String destination) {
        return mapDirectionsUrlFrom(mapCoordinates(origin), destination);
    }

    private static String mapDirectionsUrlFrom(String origin, String destination) {
        Uri.Builder b = Uri.parse("https://www.google.com/maps/dir/").buildUpon()
                .appendQueryParameter("api", "1").appendQueryParameter("travelmode", "driving")
                .appendQueryParameter("hl", "mn");
        if (MapRouteSession.valid(origin)) b.appendQueryParameter("origin", origin);
        if (MapRouteSession.valid(destination)) b.appendQueryParameter("destination", destination.trim());
        return b.build().toString();
    }

    private String routePreviewUrl(String value) {
        if (!isMapDirectionsPage(value) || blockMapNavigation(value)) return null;
        Uri uri = Uri.parse(value);
        MapRouteSession.Parts route = MapRouteSession.parse(value);
        // Google also uses /maps/dir//destination/ with an empty starting segment.
        if (MapRouteSession.valid(route.destination) && MapRouteSession.automaticOrigin(route.origin)) {
            Location fix = bestMapFix();
            if (fix != null) return mapDirectionsUrl(fix, route.destination);
        }
        if (MapRouteSession.valid(uri.getQueryParameter("daddr"))) {
            return mapDirectionsUrlFrom(route.origin, route.destination);
        }
        Uri.Builder b = uri.buildUpon().clearQuery();
        for (String name : uri.getQueryParameterNames()) {
            if ("dir_action".equalsIgnoreCase(name)) continue;
            for (String item : uri.getQueryParameters(name)) b.appendQueryParameter(name, item);
        }
        return b.build().toString();
    }

    private boolean hasMapRouteUi() {
        return mapRouteDesktop || mapSession.waiting() || mapSession.hasJourney();
    }

    /** The Google page may open a direction form without an origin. Supply the device GPS. */
    private boolean checkMapRouteOrigin(final WebView source, String value) {
        if (web != source || !mode.equals("maps") || !isMapDirectionsPage(value)) return false;
        final MapRouteSession.Parts route = MapRouteSession.parse(value);
        if (!MapRouteSession.valid(route.destination)) return false;
        if (!MapRouteSession.automaticOrigin(route.origin)) {
            mapSession.observeExplicit(route);
            updateMapStatus();
            return false;
        }
        if (mapSession.waiting() || mapRouteSwitchPending) return true;
        if (!mapSession.mayFillAutomatically(route.destination, SystemClock.elapsedRealtime())) return false;
        mapFollowing = false;
        mapRouteSwitchPending = true;
        ui.post(new Runnable() {
            @Override public void run() {
                if (web != source || !mode.equals("maps")) return;
                mapRouteSwitchPending = false;
                requestGpsRoute(route.destination, false);
            }
        });
        return true;
    }

    private void requestGpsRoute(String destination, boolean returning) {
        if (!mode.equals("maps") || !MapRouteSession.valid(destination)) return;
        mapFollowing = false;
        mapSession.request(destination, returning, SystemClock.elapsedRealtime());
        seedMapFix();
        // Do not open a route with a missing origin; wait for a fresh device fix.
        if (!hasMapPermission()) {
            if (!floating) requestLocationAccess();
            else toast("Үндсэн цонхонд GPS зөвшөөрөл өгнө үү");
        } else if (!locationEnabled()) {
            toast("Location тохиргоог асаана уу");
        }
        startMapLocation();
        if (!startPendingMapRoute()) updateMapStatus();
    }

    private boolean startPendingMapRoute() {
        if (!mode.equals("maps") || !mapSession.waiting() || !(visible || floating)) return false;
        Location fix = bestMapFix();
        if (fix == null) return false;
        MapRouteSession.Parts route = mapSession.startPending(mapCoordinates(fix), SystemClock.elapsedRealtime());
        if (route == null) return false;
        openWeb("maps", mapDirectionsUrlFrom(route.origin, route.destination));
        return true;
    }

    private void finishMapRoute() {
        if (!mode.equals("maps")) return;
        Location fix = bestMapFix();
        mapSession.clear();
        mapRouteSwitchPending = false;
        openWeb("maps", mapUrl(fix));
        mapFollowing = false;
        updateMapStatus();
    }

    private String mapAppRoute(String value) {
        try {
            if (value == null || value.length() > 8192) return null;
            Uri uri = Uri.parse(value);
            String scheme = uri.getScheme();
            if ("intent".equalsIgnoreCase(scheme)) {
                // Parse only data; never send this Intent or allow arbitrary fallback hosts.
                Intent intent = Intent.parseUri(value, Intent.URI_INTENT_SCHEME);
                String fallback = intent.getStringExtra("browser_fallback_url");
                String safe = routePreviewUrl(fallback);
                if (safe != null) return safe;
                String data = intent.getDataString();
                if (data == null || "intent".equalsIgnoreCase(Uri.parse(data).getScheme())) return null;
                if (isMapDirectionsPage(data)) return routePreviewUrl(data);
                uri = Uri.parse(data);
                scheme = uri.getScheme();
            }
            if ("google.navigation".equalsIgnoreCase(scheme)) {
                String params = uri.getEncodedSchemeSpecificPart();
                if (params == null) return null;
                if (params.startsWith("?")) params = params.substring(1);
                String dest = Uri.parse("https://www.google.com/?" + params).getQueryParameter("q");
                return validMapDestination(dest) ? mapDirectionsUrl(bestMapFix(), dest) : null;
            }
            if ("comgooglemaps".equalsIgnoreCase(scheme) && uri.isHierarchical()) {
                String dest = uri.getQueryParameter("daddr");
                return validMapDestination(dest) ? mapDirectionsUrl(bestMapFix(), dest) : null;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static boolean validMapDestination(String dest) {
        return MapRouteSession.valid(dest);
    }

    private boolean handleMapNavigation(WebView view, String target) {
        if (web != view || !mode.equals("maps")) return true;
        if (!blockMapNavigation(target)) {
            if (isMapDirectionsPage(target)) {
                mapFollowing = false;
                updateMapStatus();
                if (checkMapRouteOrigin(view, target)) return true;
                if (!mapRouteDesktop || Uri.parse(target).getQueryParameter("dir_action") != null) {
                    queueMapRoute(view, routePreviewUrl(target));
                    return true;
                }
            }
            return false;
        }
        String route = mapAppRoute(target);
        if (route != null) queueMapRoute(view, route);
        return true; // external apps, stores and popup/download routes remain blocked
    }

    private void queueMapRoute(final WebView source, final String route) {
        if (route == null || !isMapDirectionsPage(route) || blockMapNavigation(route)
                || mapRouteSwitchPending || web != source) return;
        if (checkMapRouteOrigin(source, route)) return;
        if (mapRouteDesktop && (route.equals(source.getUrl())
                || SystemClock.elapsedRealtime() - mapRouteSwitchAt < 2500L)) return;
        mapFollowing = false;
        mapRouteSwitchPending = true;
        mapRouteSwitchAt = SystemClock.elapsedRealtime();
        updateMapStatus();
        ui.post(new Runnable() {
            @Override public void run() {
                if (web == source && mode.equals("maps")) {
                    if (mapRouteDesktop) {
                        mapRouteSwitchPending = false;
                        mapLoading = true;
                        source.loadUrl(route);
                    } else openWeb("maps", route);
                } else mapRouteSwitchPending = false;
            }
        });
    }

    private void openRouteInput() {
        if (moving) { toast("Зогссон үедээ очих газрын нэрээ оруулна уу"); return; }
        if (floating) {
            openWeb("maps", mapDirectionsUrl(bestMapFix(), null));
            return;
        }
        final android.widget.EditText destination = new android.widget.EditText(this);
        destination.setSingleLine(true);
        destination.setHint("Газрын нэр, хаяг эсвэл координат");
        destination.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        destination.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)});
        final android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setTitle("Очих газар").setMessage("Одоогийн GPS байршлаас автомашины маршрутыг харуулна.")
                .setView(destination).setNegativeButton("Болих", null)
                .setPositiveButton("Маршрут", null).create();
        dialog.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            @Override public void onShow(android.content.DialogInterface d) {
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (moving) { dialog.dismiss(); toast("Зогссон үедээ маршрутаа сонгоно уу"); return; }
                        String dest = destination.getText().toString().trim();
                        if (!validMapDestination(dest)) { destination.setError("Очих газраа оруулна уу"); return; }
                        dialog.dismiss();
                        requestGpsRoute(dest, false);
                    }
                });
            }
        });
        if (dialog.getWindow() != null) dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        destination.requestFocus();
        dialog.show();
    }

    private boolean hasMapPermission() {
        return hasLocation() || checkPermission(Manifest.permission.ACCESS_COARSE_LOCATION,
                android.os.Process.myPid(), android.os.Process.myUid()) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestLocationAccess() {
        if (Build.VERSION.SDK_INT < 23 || locationPermissionPending || floating) return;
        locationPermissionPending = true;
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
    }

    private void clearGeoPrompt(boolean deny) {
        GeolocationPermissions.Callback callback = geoCallback;
        String origin = geoOrigin;
        geoCallback = null;
        geoOrigin = null;
        geoWeb = null;
        if (deny && callback != null) callback.invoke(origin, false, false);
    }

    private void buildMapControls() {
        mapControls = new LinearLayout(this);
        mapControls.setOrientation(LinearLayout.VERTICAL);
        mapControls.setPadding(dp(8), dp(6), dp(8), dp(6));
        mapControls.setBackground(rounded(0xE610191B, 12));
        mapStatus = new TextView(this);
        mapStatus.setTextColor(TEXT);
        mapStatus.setTextSize(12);
        mapStatus.setGravity(Gravity.CENTER);
        mapControls.addView(mapStatus, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout actions = new LinearLayout(this);
        mapFollowButton = mapButton("GPS дагах", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (hasMapRouteUi()) {
                    finishMapRoute();
                    return;
                }
                if (mapFollowing) {
                    mapFollowing = false;
                    updateMapStatus();
                    return;
                }
                if (!hasMapPermission()) {
                    if (!floating) requestLocationAccess();
                    else toast("Үндсэн цонхонд GPS зөвшөөрөл өгнө үү");
                    return;
                }
                if (!locationEnabled()) {
                    toast("Төхөөрөмжийн Location тохиргоог асаана уу");
                    if (!floating) {
                        try { startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)); }
                        catch (Exception ignored) {}
                    }
                    return;
                }
                mapFollowing = true;
                mapLastCenter = null;
                mapLastCenterAt = 0;
                if (!isMapPage(web == null ? null : web.getUrl()) && web != null) {
                    web.loadUrl(mapUrl(null));
                }
                recenterMap();
                updateMapStatus();
            }
        });
        actions.addView(mapFollowButton);
        actions.addView(mapButton("Чиглэл", new View.OnClickListener() {
            @Override public void onClick(View v) { openRouteInput(); }
        }));
        mapControls.addView(actions);
        mapRouteActions = new LinearLayout(this);
        mapReturnButton = mapButton("Буцах", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!mapSession.canReturn()) return;
                requestGpsRoute(mapSession.returnDestination(), true);
            }
        });
        mapRouteActions.addView(mapReturnButton);
        mapRouteActions.addView(mapButton("Дуусгах", new View.OnClickListener() {
            @Override public void onClick(View v) { finishMapRoute(); }
        }));
        mapControls.addView(mapRouteActions);
        mapRouteActions.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.END);
        lp.setMargins(dp(8), dp(8), dp(8), 0);
        stage.addView(mapControls, lp);
        mapControls.setVisibility(View.GONE);
    }

    private Button mapButton(String name, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(name);
        button.setAllCaps(false);
        button.setTextColor(TEXT);
        button.setTextSize(12);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(10), 0, dp(10), 0);
        button.setBackground(rounded(PANEL, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, dp(42));
        lp.setMargins(dp(2), dp(4), dp(2), 0);
        button.setLayoutParams(lp);
        button.setOnClickListener(listener);
        return button;
    }

    private boolean locationEnabled() {
        LocationManager manager = (LocationManager) getSystemService(LOCATION_SERVICE);
        try {
            return manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                    || manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        } catch (Exception ignored) { return false; }
    }

    private final LocationListener mapListener = new LocationListener() {
        @Override public void onLocationChanged(Location location) {
            if (!mode.equals("maps") || !(visible || floating) || !hasMapPermission()) return;
            if (!freshMapFix(location)) return;
            if (LocationManager.GPS_PROVIDER.equals(location.getProvider())) mapGps = new Location(location);
            else if (LocationManager.NETWORK_PROVIDER.equals(location.getProvider())) mapNetwork = new Location(location);
            if (startPendingMapRoute()) return;
            updateMapStatus();
            recenterMap();
        }
        @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
        @Override public void onProviderEnabled(String provider) { updateMapStatus(); }
        @Override public void onProviderDisabled(String provider) {
            if (LocationManager.GPS_PROVIDER.equals(provider)) mapGps = null;
            if (LocationManager.NETWORK_PROVIDER.equals(provider)) mapNetwork = null;
            updateMapStatus();
        }
    };

    private static boolean freshMapFix(Location location) {
        if (location == null || !location.hasAccuracy() || location.getAccuracy() <= 0
                || location.getAccuracy() > 2000 || Float.isNaN(location.getAccuracy())) return false;
        double lat = location.getLatitude(), lon = location.getLongitude();
        if (Double.isNaN(lat) || Double.isNaN(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 180) return false;
        long age = SystemClock.elapsedRealtime() - location.getElapsedRealtimeNanos() / 1000000L;
        return age >= 0 && age <= MAP_MAX_AGE_MS;
    }

    private Location bestMapFix() {
        if (!hasMapPermission() || !locationEnabled()) return null;
        if (freshMapFix(mapGps) && hasLocation()) return mapGps;
        if (freshMapFix(mapNetwork)) return mapNetwork;
        return null;
    }

    private void seedMapFix() {
        if (!hasMapPermission() || !locationEnabled()) return;
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        String[] providers = hasLocation() ? new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}
                : new String[]{LocationManager.NETWORK_PROVIDER};
        for (String provider : providers) {
            try {
                if (!lm.isProviderEnabled(provider)) continue;
                Location candidate = lm.getLastKnownLocation(provider);
                if (!freshMapFix(candidate)) continue;
                if (LocationManager.GPS_PROVIDER.equals(provider)) {
                    if (mapGps == null || candidate.getElapsedRealtimeNanos() > mapGps.getElapsedRealtimeNanos())
                        mapGps = new Location(candidate);
                } else if (mapNetwork == null || candidate.getElapsedRealtimeNanos() > mapNetwork.getElapsedRealtimeNanos()) {
                    mapNetwork = new Location(candidate);
                }
            } catch (RuntimeException ignored) {}
        }
    }

    private void startMapLocation() {
        if (!mode.equals("maps") || !(visible || floating)) return;
        seedMapFix();
        if (hasMapPermission() && !mapUpdatesRegistered) {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            // The network provider is for Maps only; it cannot update the motion guard.
            String[] providers = hasLocation() ? new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}
                    : new String[]{LocationManager.NETWORK_PROVIDER};
            for (String provider : providers) {
                try {
                    if (!lm.getAllProviders().contains(provider)) continue;
                    lm.requestLocationUpdates(provider, 1000L, 0f, mapListener, Looper.getMainLooper());
                    mapUpdatesRegistered = true;
                } catch (RuntimeException ignored) {}
            }
        }
        ui.removeCallbacks(mapPulse);
        ui.post(mapPulse);
    }

    private void stopMapLocation() {
        ui.removeCallbacks(mapPulse);
        if (mapUpdatesRegistered) {
            try { ((LocationManager) getSystemService(LOCATION_SERVICE)).removeUpdates(mapListener); }
            catch (RuntimeException ignored) {}
        }
        mapUpdatesRegistered = false;
        mapGps = null;
        mapNetwork = null;
    }

    private final Runnable mapPulse = new Runnable() {
        @Override public void run() {
            if (!mode.equals("maps") || !(visible || floating)) return;
            if (mapSession.waiting()) {
                seedMapFix();
                if (startPendingMapRoute()) return;
            }
            // Rarely the Google SPA drops the origin from an API URL during a redirect.
            // Retry once using its explicit two-endpoint directions path, never launch an app.
            if (mapRouteDesktop && !mapLoading && web != null && isMapDirectionsPage(web.getUrl())) {
                MapRouteSession.Parts retry = mapSession.retryBlankOrigin(
                        MapRouteSession.parse(web.getUrl()), SystemClock.elapsedRealtime());
                if (retry != null) {
                    String path = Uri.parse("https://www.google.com/maps/dir/").buildUpon()
                            .appendPath(retry.origin).appendPath(retry.destination)
                            .appendQueryParameter("hl", "mn").build().toString();
                    mapLoading = true;
                    web.loadUrl(path);
                }
            }
            updateMapStatus();
            recenterMap();
            ui.postDelayed(this, 2000L);
        }
    };

    private void updateMapStatus() {
        if (mapStatus == null || !mode.equals("maps")) return;
        Location fix = bestMapFix();
        String status;
        if (!hasMapPermission()) status = "GPS: зөвшөөрөл шаардлагатай";
        else if (!locationEnabled()) status = "GPS: унтраалттай";
        else if (fix == null) status = "GPS: шинэ байршил хүлээж байна";
        else status = (LocationManager.GPS_PROVIDER.equals(fix.getProvider()) ? "GPS" : "Сүлжээ")
                + " • ±" + Math.round(fix.getAccuracy()) + " м";
        if (mapSession.waiting()) status += "\nЧиглэл: GPS хүлээж байна";
        else if (mapSession.isReturning()) status += " • Буцах";
        else if (mapSession.hasJourney()) status += " • Чиглэл";
        mapStatus.setText(status);
        boolean route = hasMapRouteUi();
        mapFollowButton.setText(route ? "Газрын зураг" : mapFollowing ? "Дагахыг зогсоох" : "GPS дагах");
        mapRouteActions.setVisibility(route ? View.VISIBLE : View.GONE);
        mapReturnButton.setEnabled(mapSession.canReturn());
        mapReturnButton.setAlpha(mapSession.canReturn() ? 1f : .45f);
    }

    // Optional map-only follow mode: recent measured coordinates, official Maps URL,
    // and rate-limited recentering. It is not turn-by-turn navigation.
    private void recenterMap() {
        if (!mapFollowing || mapRouteDesktop || mapLoading || web == null || !mode.equals("maps") || !(visible || floating)
                || !isMapPage(web.getUrl()) || isMapDirectionsPage(web.getUrl())) return;
        Location fix = bestMapFix();
        if (fix == null) return;
        long now = SystemClock.elapsedRealtime();
        if (mapLastCenter != null && (now - mapLastCenterAt < MAP_RECENTER_MS
                || fix.distanceTo(mapLastCenter) < Math.max(MAP_RECENTER_METERS, fix.getAccuracy()))) return;
        mapLastCenter = new Location(fix);
        mapLastCenterAt = now;
        mapLoading = true;
        mapAutoReload = true;
        web.loadUrl(mapUrl(fix));
    }

    // ---------- хөдөлгөөний хамгаалалт ----------

    private boolean hasLocation() {
        return checkPermission(Manifest.permission.ACCESS_FINE_LOCATION, android.os.Process.myPid(),
                android.os.Process.myUid()) == PackageManager.PERMISSION_GRANTED;
    }

    private void startLocation() {
        if (!hasLocation()) return;
        try {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            if (lm.getAllProviders().contains(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this);
            }
        } catch (SecurityException ignored) {
        }
    }

    private final Runnable guardTimeout = new Runnable() {
        @Override public void run() { setMoving(false); } // GPS 60 сек дуугүй (гараж, хонгил)
    };

    @Override public void onLocationChanged(Location l) {
        lastLat = l.getLatitude();
        lastLon = l.getLongitude();
        if (!hasGeo) {           // нүүрний цаг агаарыг жинхэнэ байршлаар шинэчилнэ
            hasGeo = true;
            wxCode = -1;          // Улаанбаатарын оронд жинхэнэ байршлаар дахин татна
            refreshWeather();
        }
        if (!l.hasSpeed()) return;
        ui.removeCallbacks(guardTimeout);
        ui.postDelayed(guardTimeout, 60000);
        if (l.getSpeed() > Config.GUARD_ON) setMoving(true);
        else if (l.getSpeed() < Config.GUARD_OFF) setMoving(false);
    }
    @Override public void onStatusChanged(String p, int s, Bundle b) {}
    @Override public void onProviderEnabled(String p) {}
    @Override public void onProviderDisabled(String p) {}

    private void setMoving(boolean m) {
        moving = m;
        updateGuard();
    }

    private void updateGuard() {
        boolean isVideo = !mode.equals("home") && !isPage(mode);
        boolean on = moving && isVideo;
        guard.setVisibility(on ? View.VISIBLE : View.GONE);
        // Зураг нуугдсан ч дуу үргэлжилнэ: зарим WebView далдлагдсан видеог зогсоодог тул эргүүлж тоглуулна.
        ui.removeCallbacks(keepPlaying);
        if (on && web != null && (mode.equals("youtube") || mode.equals("tvweb"))) ui.post(keepPlaying);
    }

    private final Runnable keepPlaying = new Runnable() {
        @Override public void run() {
            if (web == null) return;
            web.evaluateJavascript(
                    "document.querySelectorAll('video').forEach(function(v){if(v.paused)v.play()})", null);
            ui.postDelayed(this, 2000);
        }
    };

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (code != REQ_LOCATION) return;
        locationPermissionPending = false;
        if (visible || floating) {
            startLocation();
            if (mode.equals("maps")) {
                stopMapLocation();
                startMapLocation();
            }
        }
        if (geoCallback != null) {
            boolean allow = geoWeb == web && web != null && mode.equals("maps")
                    && isMapOrigin(geoOrigin) && isMapPage(web.getUrl()) && hasMapPermission();
            GeolocationPermissions.Callback callback = geoCallback;
            String origin = geoOrigin;
            clearGeoPrompt(false);
            callback.invoke(origin, allow, false);
        }
        updateMapStatus();
    }

    // ---------- сувгийн жагсаалт ----------

    private File channelCache() { return new File(getFilesDir(), "channels.json"); }

    private static String read(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toString("UTF-8");
        } finally {
            in.close();
        }
    }

    private static JSONObject valid(String s) throws JSONException {
        JSONObject o = new JSONObject(s);
        if (o.getJSONArray("tv").length() == 0 || o.getJSONArray("fm").length() == 0) throw new JSONException("empty");
        return o;
    }

    private JSONObject channels() {
        try {
            return valid(read(new FileInputStream(channelCache())));
        } catch (Exception ignored) {
        }
        try {
            return valid(read(getAssets().open("channels.json")));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private JSONObject find(String kind, String id) {
        JSONArray a = channels().optJSONArray(kind);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && id.equals(o.optString("id"))) return o;
        }
        return null;
    }

    private void refreshChannels() {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    byte[] raw = Updater.get(Config.CHANNELS_URL);
                    if (raw == null) return;
                    valid(new String(raw, "UTF-8"));
                    File tmp = new File(getFilesDir(), "channels.part");
                    FileOutputStream out = new FileOutputStream(tmp);
                    try {
                        out.write(raw);
                    } finally {
                        out.close();
                    }
                    if (tmp.renameTo(channelCache())) {
                        ui.post(new Runnable() {
                            @Override public void run() { pushChannels(); }
                        });
                    }
                } catch (Exception ignored) {
                    // дараагийн нээлтэд дахин оролдоно
                }
            }
        }, "channels").start();
    }

    // ---------- нүүр хуудастай холбох ----------

    private void js(String fn, JSONObject arg) {
        if (!homeReady || isFinishing()) return;
        // JSON дотор U+2028/2029 байвал JS тасардаг
        String s = arg.toString().replace("\u2028", " ").replace("\u2029", " ");
        home.evaluateJavascript(fn + "(" + s + ")", null);
    }

    private void pushChannels() { js("setChannels", channels()); }

    /** Open-Meteo-оос цаг агаар татна. Түлхүүр шаардахгүй, үнэгүй. GPS байвал жинхэнэ байршлаар. */
    private void refreshWeather() {
        if (wxCode >= 0 && System.currentTimeMillis() - wxAt < 10 * 60 * 1000L) return;
        final double la = hasGeo ? lastLat : 47.92, lo = hasGeo ? lastLon : 106.92;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    byte[] b = Updater.get("https://api.open-meteo.com/v1/forecast?latitude="
                            + la + "&longitude=" + lo + "&current=temperature_2m,weather_code");
                    if (b == null) return;
                    JSONObject c = new JSONObject(new String(b, "UTF-8")).getJSONObject("current");
                    wxTemp = (int) Math.round(c.getDouble("temperature_2m"));
                    wxCode = c.getInt("weather_code");
                    wxAt = System.currentTimeMillis();
                    ui.post(new Runnable() {
                        @Override public void run() { pushState(); }
                    });
                } catch (Exception ignored) {
                }
            }
        }, "wx").start();
    }

    private void pushState() {
        try {
            js("setState", new JSONObject()
                    .put("radio", new JSONObject().put("state", RadioService.state)
                            .put("id", RadioService.id).put("name", RadioService.name))
                    .put("update", new JSONObject().put("state", Updater.state).put("message", Updater.message)
                            .put("version", Updater.newVersion).put("percent", Updater.percent))
                    .put("netflixApp", getPackageManager().getLaunchIntentForPackage(NETFLIX) != null)
                    .put("floating", floating)
                    .put("wx", wxCode >= 0 ? new JSONObject().put("t", wxTemp).put("code", wxCode) : null)
                    .put("version", Updater.versionName(this)));
        } catch (JSONException ignored) {
        }
    }

    /** Зөвхөн апп доторх index.html-д харагдана. Гаднын хуудсууд өөр WebView-д нээгддэг. */
    private final class Bridge {
        @JavascriptInterface public void open(final String what) {
            ui.post(new Runnable() {
                @Override public void run() {
                    if (what.equals("youtube")) openWeb("youtube", Config.YOUTUBE);
                    else if (what.equals("youtubetv")) openWeb("tvweb", Config.YOUTUBE_TV);
                    else if (what.equals("maps")) openWeb("maps", mapUrl(null));
                    else if (what.equals("spotify")) openSpotify();
                    else if (what.equals("zurhai")) openWeb("zurhai", "https://gogo.mn/horoscope");
                    else if (what.equals("weather")) openWeb("weather", Config.WEATHER);
                    else if (what.equals("valut")) openWeb("valut", Config.VALUT);
                    else if (what.equals("games")) openGames();
                    else if (what.equals("netflix")) openWeb("netflix", Config.NETFLIX);
                    else if (what.equals("netflixapp")) { if (!launch(NETFLIX)) pushState(); }
                }
            });
        }
        @JavascriptInterface public void tv(final String id) {
            ui.post(new Runnable() {
                @Override public void run() {
                    JSONObject c = find("tv", id);
                    if (c != null) openTv(c);
                }
            });
        }
        @JavascriptInterface public void radio(final String id) {
            ui.post(new Runnable() {
                @Override public void run() {
                    JSONObject c = find("fm", id);
                    if (c != null) RadioService.play(MainActivity.this, id, c.optString("name"), c.optString("stream"));
                }
            });
        }
        @JavascriptInterface public void window() {
            ui.post(new Runnable() {
                @Override public void run() { startFloat(); }
            });
        }
        @JavascriptInterface public void stopRadio() {
            ui.post(new Runnable() {
                @Override public void run() { RadioService.stop(MainActivity.this); }
            });
        }
        @JavascriptInterface public void update() {
            ui.post(new Runnable() {
                @Override public void run() {
                    if (!Updater.state.equals("ready")) {
                        Updater.check(MainActivity.this);
                    } else if (!Compat.canInstall(MainActivity.this)) {
                        toast("MonDrive-д апп суулгах зөвшөөрөл өгөөд буцаж ирнэ үү");
                        try {
                            startActivity(new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES",
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Exception e) {
                            startActivity(new Intent(Settings.ACTION_SETTINGS));
                        }
                    } else {
                        Updater.install(MainActivity.this);
                    }
                }
            });
        }

        // ---- Дуу тохиргоо (EQ). Эдгээр нь background thread дээр дуудагдана. ----
        @JavascriptInterface public String eqInfo() {
            try { return audio.info(MainActivity.this).toString(); }
            catch (Exception e) { return "{\"ok\":false}"; }
        }
        @JavascriptInterface public void eqEnable(boolean on) { audio.enable(on); }
        @JavascriptInterface public void eqBand(int i, int level) { audio.setBand(i, level); }
        @JavascriptInterface public void eqPreset(int i) { audio.preset(i); }
        @JavascriptInterface public void eqVocal(boolean on) { audio.vocalCut(on); }
        @JavascriptInterface public void eqBass(int s) { audio.bass(s); }
        @JavascriptInterface public void eqVirt(int s) { audio.virtualizer(s); }
        @JavascriptInterface public void eqLoud(int mB) { audio.loudness(mB); }
        @JavascriptInterface public void eqVol(int v) {
            try {
                ((AudioManager) getSystemService(AUDIO_SERVICE))
                        .setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
            } catch (Exception ignored) {}
        }
    }
}
