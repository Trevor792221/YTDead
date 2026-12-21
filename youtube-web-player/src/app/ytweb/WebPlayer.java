package app.ytweb;

import android.app.Activity;
import android.app.Application;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Entry point, called from the start of YouTube's Application.onCreate(). Watches YouTube's
 * activities and gives each one a {@link Controller}, which lays a web player over YouTube's own
 * video player.
 */
public final class WebPlayer {
    static final String TAG = "YTWeb";

    private static final String PREFS = "ytweb";
    private static final String KEY_NATIVE_PLAYER = "native_player";
    /** Where YouTube's own player's video requests go while it is off: refused at once. */
    private static final Uri BLOCKED = Uri.parse("https://127.0.0.1:9/ytweb-native-player-off");

    private static final Map<Activity, Controller> controllers = new WeakHashMap<>();
    private static boolean started;
    private static Application app;
    /**
     * "YouTube's own player", read once per start (off by default). Off: the web player plays,
     * and YouTube's player is kept from loading videos and from ReVanced's spoofing. On: YouTube's
     * player plays as in plain ReVanced and the web player isn't shown.
     */
    private static volatile boolean nativePlayer;

    private WebPlayer() {
    }

    static boolean nativePlayerOn() {
        return nativePlayer;
    }

    static void setNativePlayer(boolean on) {
        if (app != null) {
            app.getSharedPreferences(PREFS, 0).edit().putBoolean(KEY_NATIVE_PLAYER, on).commit();
        }
    }

    /**
     * Called where ReVanced's "Spoof video streams" reads its setting (once per app start): no
     * spoofing while YouTube's own player is off.
     */
    public static boolean spoofVideoStreams(boolean revancedSetting) {
        return revancedSetting && nativePlayer;
    }

    /**
     * Called for every request YouTube's player builds (ExoPlayer's DataSpec). While YouTube's
     * player is off, its video and audio requests are sent nowhere, so it loads and plays nothing.
     */
    public static Uri nativeMediaUri(Uri uri) {
        if (nativePlayer || uri == null) {
            return uri;
        }
        try {
            String host = uri.getHost();
            String path = uri.getPath();
            if (host != null && path != null && host.endsWith(".googlevideo.com")
                    && (path.contains("videoplayback") || path.contains("initplayback"))) {
                return BLOCKED;
            }
        } catch (Throwable t) {
            // Leave it.
        }
        return uri;
    }

    public static void init(Application application) {
        app = application;
        try {
            nativePlayer = app.getSharedPreferences(PREFS, 0).getBoolean(KEY_NATIVE_PLAYER, false);
        } catch (Throwable t) {
            Log.e(TAG, "settings", t);
        }
        try {
            if (started) {
                return;
            }
            // YouTube runs other processes too; only the main one shows the player.
            String process = Application.getProcessName();
            if (process != null && !process.equals(app.getPackageName())) {
                return;
            }
            started = true;
            app.registerActivityLifecycleCallbacks(new Callbacks());
            Log.i(TAG, "started");
        } catch (Throwable t) {
            Log.e(TAG, "init failed", t);
        }
    }

    private static final class Callbacks implements Application.ActivityLifecycleCallbacks {
        @Override
        public void onActivityCreated(Activity activity, Bundle state) {
        }

        @Override
        public void onActivityStarted(Activity activity) {
        }

        @Override
        public void onActivityResumed(Activity activity) {
            try {
                Controller c = controllers.get(activity);
                if (c == null) {
                    c = new Controller(activity);
                    controllers.put(activity, c);
                }
                c.onResume();
            } catch (Throwable t) {
                Log.e(TAG, "resume", t);
            }
        }

        @Override
        public void onActivityPaused(Activity activity) {
        }

        @Override
        public void onActivityStopped(Activity activity) {
        }

        @Override
        public void onActivitySaveInstanceState(Activity activity, Bundle state) {
        }

        @Override
        public void onActivityDestroyed(Activity activity) {
            Controller c = controllers.remove(activity);
            if (c != null) {
                try {
                    c.destroy();
                } catch (Throwable t) {
                    Log.e(TAG, "destroy", t);
                }
            }
        }
    }
}
