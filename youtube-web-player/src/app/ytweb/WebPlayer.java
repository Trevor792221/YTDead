package app.ytweb;

import android.app.Activity;
import android.app.Application;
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

    private static final Map<Activity, Controller> controllers = new WeakHashMap<>();
    private static boolean started;

    private WebPlayer() {
    }

    public static void init(Application app) {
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
