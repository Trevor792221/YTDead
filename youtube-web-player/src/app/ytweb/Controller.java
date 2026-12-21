package app.ytweb;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;

/**
 * One per YouTube activity. Finds YouTube's video player view, lays a WebView showing the mobile
 * website's player exactly over it (following its size and position every frame: full,
 * minimized, full screen), and loads whatever video YouTube's player has open.
 */
final class Controller implements MenuGesture.Host {
    private static final String[] PLAYER_CLASSES = {
            "com.google.android.apps.youtube.app.player.YouTubePlayerViewNotForReflection",
    };
    private static final long POLL_MS = 400;

    private final Activity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final RectF bounds = new RectF();
    private final Matrix matrix = new Matrix();

    private FrameLayout content;
    private Overlay overlay;
    private WebView web;
    private WeakReference<View> player = new WeakReference<>(null);
    private ViewTreeObserver.OnPreDrawListener preDraw;

    private String videoId;      // the video the web player has loaded
    private boolean shown;
    private boolean mini;
    private boolean destroyed;
    private int fullscreenButtonId;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            try {
                tick();
            } catch (Throwable t) {
                Log.e(WebPlayer.TAG, "tick", t);
            }
            if (!destroyed) {
                handler.postDelayed(this, POLL_MS);
            }
        }
    };

    Controller(Activity activity) {
        this.activity = activity;
    }

    void onResume() {
        MenuGesture.install(activity, this);
        handler.removeCallbacks(poll);
        handler.post(poll);
    }

    void destroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        if (content != null && preDraw != null) {
            content.getViewTreeObserver().removeOnPreDrawListener(preDraw);
        }
        if (overlay != null && content != null) {
            content.removeView(overlay);
        }
        if (web != null) {
            web.destroy();
            web = null;
        }
    }

    // --- Finding the player and following it -----------------------------------------------

    private void tick() {
        View p = player.get();
        if (p == null || !p.isAttachedToWindow()) {
            p = findPlayer();
            player = new WeakReference<>(p);
        }
        // With YouTube's own player on, the web player isn't used (the menu still is).
        if (p == null || WebPlayer.nativePlayerOn() || !VideoIds.available()) {
            return;
        }
        if (overlay == null) {
            setUp();
        }
        String id = VideoIds.current();
        if (id != null && !id.equals(videoId)) {
            load(id);
        }
        if (content.getChildAt(content.getChildCount() - 1) != overlay) {
            overlay.bringToFront();
        }
        sync();
    }

    private View findPlayer() {
        View root = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
        if (root == null) {
            return null;
        }
        View[] best = {null};
        long[] bestArea = {0};
        scan(root, best, bestArea);
        return best[0];
    }

    private void scan(View v, View[] best, long[] bestArea) {
        if (v == overlay) {
            return;
        }
        String name = v.getClass().getName();
        for (String c : PLAYER_CLASSES) {
            if (c.equals(name)) {
                long area = (long) v.getWidth() * v.getHeight();
                if (best[0] == null || (v.isShown() && area > bestArea[0])) {
                    best[0] = v;
                    bestArea[0] = area;
                }
                return;
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                scan(g.getChildAt(i), best, bestArea);
            }
        }
    }

    /** Moves the overlay onto the player; hides it when the player isn't on screen. */
    private void sync() {
        if (overlay == null) {
            return;
        }
        View p = player.get();
        float alpha = (p != null && videoId != null
                && p.isAttachedToWindow() && p.isShown())
                ? boundsIn(p, content, bounds) : 0f;
        int w = Math.round(bounds.width());
        int h = Math.round(bounds.height());
        if (alpha < 0.05f || w < 2 || h < 2) {
            if (shown) {
                shown = false;
                overlay.setVisibility(View.GONE);
                js("window.ytweb && ytweb.pause()");
            }
            return;
        }
        ViewGroup.LayoutParams lp = overlay.getLayoutParams();
        if (lp.width != w || lp.height != h) {
            lp.width = w;
            lp.height = h;
            overlay.setLayoutParams(lp);
        }
        overlay.setTranslationX(bounds.left);
        overlay.setTranslationY(bounds.top);
        overlay.setAlpha(Math.min(1f, alpha));
        if (!shown) {
            shown = true;
            overlay.setVisibility(View.VISIBLE);
            js("window.ytweb && ytweb.play()");
        }
        // The mini player: let YouTube's own gestures (tap to open, swipe away) through.
        boolean nowMini = w < content.getWidth() * 0.6f && h < content.getHeight() * 0.4f;
        if (nowMini != mini) {
            mini = nowMini;
            overlay.passthrough = mini;
            js("window.ytweb && ytweb.setMini(" + mini + ")");
        }
    }

    /**
     * Sets {@code out} to {@code v}'s bounds in {@code root}'s coordinates, through every
     * ancestor's position, scroll and transform. Returns the combined alpha, 0 if {@code v} is
     * not inside {@code root}.
     */
    @Override
    public boolean playerBounds(RectF out) {
        View p = player.get();
        View decor = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
        return p != null && decor != null && p.isAttachedToWindow() && p.isShown()
                && boundsIn(p, decor, out) > 0.05f && out.width() > 1 && out.height() > 1;
    }

    private float boundsIn(View v, View root, RectF out) {
        out.set(0, 0, v.getWidth(), v.getHeight());
        float alpha = 1f;
        View cur = v;
        while (cur != root) {
            alpha *= cur.getAlpha();
            matrix.set(cur.getMatrix());
            if (!matrix.isIdentity()) {
                matrix.mapRect(out);
            }
            out.offset(cur.getLeft(), cur.getTop());
            ViewParent parent = cur.getParent();
            if (!(parent instanceof View)) {
                return 0f;
            }
            View pv = (View) parent;
            out.offset(-pv.getScrollX(), -pv.getScrollY());
            cur = pv;
        }
        return alpha;
    }

    // --- The web player ---------------------------------------------------------------------

    private void setUp() {
        content = activity.findViewById(android.R.id.content);
        overlay = new Overlay(activity);
        overlay.setBackgroundColor(Color.BLACK);
        web = createWebView();
        overlay.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setVisibility(View.GONE);
        content.addView(overlay, new FrameLayout.LayoutParams(1, 1, Gravity.TOP | Gravity.START));
        preDraw = () -> {
            try {
                sync();
            } catch (Throwable t) {
                Log.e(WebPlayer.TAG, "sync", t);
            }
            return true;
        };
        content.getViewTreeObserver().addOnPreDrawListener(preDraw);
        fullscreenButtonId = resourceId("fullscreen_button");
        Log.i(WebPlayer.TAG, "web player set up in " + activity.getClass().getName());
    }

    private int resourceId(String name) {
        for (String pkg : new String[]{activity.getPackageName(), "com.google.android.youtube"}) {
            int id = activity.getResources().getIdentifier(name, "id", pkg);
            if (id != 0) {
                return id;
            }
        }
        return 0;
    }

    private WebView createWebView() {
        WebView w = new WebView(activity);
        w.setBackgroundColor(Color.BLACK);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setUserAgentString(Web.chromeUserAgent(s.getUserAgentString()));
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(w, true);
        w.addJavascriptInterface(new Bridge(), "ytwebNative");
        w.setWebViewClient(new Client());
        w.setWebChromeClient(new Chrome());
        return w;
    }

    private void load(String id) {
        videoId = id;
        Log.i(WebPlayer.TAG, "loading " + id);
        web.loadUrl("https://m.youtube.com/watch?v=" + id);
    }

    void reload() {
        if (videoId != null) {
            String id = videoId;
            videoId = null;
            load(id);
        }
    }

    private void js(String code) {
        if (web != null) {
            web.evaluateJavascript(code, null);
        }
    }

    /** Opens a video in YouTube's own UI, which then has the web player load it. */
    private void openInApp(String id) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=" + id));
        intent.setPackage(activity.getPackageName());
        try {
            activity.startActivity(intent);
        } catch (Throwable t) {
            Log.w(WebPlayer.TAG, "open in app", t);
        }
    }

    /** Full screen in the web player switches YouTube's own player to full screen. */
    private void fullscreen(boolean enter) {
        if (fullscreenButtonId != 0) {
            View button = activity.findViewById(fullscreenButtonId);
            if (button != null && button.performClick()) {
                return;
            }
        }
        activity.setRequestedOrientation(enter
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }

    // --- Two-finger long press: the web player's menu ------------------------------------------

    @Override
    public void showMenu() {
        boolean nativeOn = WebPlayer.nativePlayerOn();
        java.util.List<String> items = new java.util.ArrayList<>();
        java.util.List<Runnable> actions = new java.util.ArrayList<>();
        if (!nativeOn) {
            items.add("Reload web player");
            actions.add(this::reload);
            items.add("Sign in to YouTube in the web player");
            actions.add(() -> SignIn.show(activity, this::reload));
        }
        items.add(nativeOn
                ? "YouTube's own player: on. Turn off and use the web player (restarts the app)"
                : "YouTube's own player: off. Turn on instead of the web player (restarts the app)");
        actions.add(() -> {
            WebPlayer.setNativePlayer(!nativeOn);
            restartApp();
        });
        new AlertDialog.Builder(activity)
                .setTitle("Web player")
                .setItems(items.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .show();
    }

    /** The setting is read once per start (ReVanced reads its spoofing once), so: restart. */
    private void restartApp() {
        Intent launch = activity.getPackageManager().getLaunchIntentForPackage(activity.getPackageName());
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            activity.startActivity(launch);
        }
        Runtime.getRuntime().exit(0);
    }

    // --- WebView callbacks --------------------------------------------------------------------

    private final class Client extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            return Web.intercept(activity, request);
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (!request.isForMainFrame()) {
                return false;
            }
            Uri uri = request.getUrl();
            String id = Web.videoIdOf(uri);
            if (id != null) {
                if (!id.equals(videoId)) {
                    openInApp(id);
                    return true;
                }
                return false;
            }
            String host = uri.getHost() == null ? "" : uri.getHost();
            if (host.equals("accounts.google.com") || host.endsWith(".youtube.com") && uri.getPath() != null
                    && uri.getPath().startsWith("/signin")) {
                SignIn.show(activity, Controller.this::reload, uri.toString());
                return true;
            }
            // Anything else (channel pages, links in descriptions): the browser.
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW, uri));
            } catch (Throwable t) {
                Log.w(WebPlayer.TAG, "open link", t);
            }
            return true;
        }

        @Override
        public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
            // The website moved to another video by itself (end screen, autoplay): open that one
            // in YouTube's UI instead, so the app and the web player stay on the same video.
            String id = Web.videoIdOf(Uri.parse(url));
            // The web player is already on it, so it isn't loaded again once the app switches.
            if (id != null && videoId != null && !id.equals(videoId)) {
                videoId = id;
                openInApp(id);
            }
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            // Normally injected into the page HTML before YouTube's scripts; this is the fallback
            // if that didn't happen.
            view.evaluateJavascript(Web.injectScript(activity), null);
        }
    }

    private final class Chrome extends WebChromeClient {
        @Override
        public boolean onConsoleMessage(ConsoleMessage message) {
            Log.d(WebPlayer.TAG, "page: " + message.message());
            return true;
        }

        @Override
        public Bitmap getDefaultVideoPoster() {
            // Black instead of WebView's grey play-button poster.
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        }

        @Override
        public void onShowCustomView(View view, CustomViewCallback callback) {
            callback.onCustomViewHidden();
            fullscreen(true);
        }
    }

    private final class Bridge {
        @JavascriptInterface
        public void fullscreen(boolean enter) {
            handler.post(() -> Controller.this.fullscreen(enter));
        }

        @JavascriptInterface
        public void log(String message) {
            Log.i(WebPlayer.TAG, "page: " + message);
        }
    }
}
