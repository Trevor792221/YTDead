package app.ytweb;

import android.util.Log;

import java.lang.reflect.Method;

/**
 * The ID of the video YouTube's player has open. Read from the "Video information" hooks of
 * ReVanced's patches, which are kept up to date for each YouTube version; this mod only adds the
 * web player on top of an APK already patched with ReVanced.
 */
final class VideoIds {
    // Class and static method pairs, newest ReVanced first.
    private static final String[][] SOURCES = {
            {"app.revanced.extension.youtube.patches.VideoInformation", "getVideoId"},
            {"app.revanced.integrations.youtube.patches.VideoInformation", "getVideoId"},
    };

    private static Method method;
    private static boolean looked;

    private VideoIds() {
    }

    static boolean available() {
        find();
        return method != null;
    }

    /** The current video's 11-character ID, or null. */
    static String current() {
        find();
        if (method == null) {
            return null;
        }
        try {
            Object id = method.invoke(null);
            if (id instanceof String && ((String) id).length() == 11) {
                return (String) id;
            }
        } catch (Throwable t) {
            Log.w(WebPlayer.TAG, "video id", t);
        }
        return null;
    }

    private static void find() {
        if (looked) {
            return;
        }
        looked = true;
        for (String[] source : SOURCES) {
            try {
                Class<?> c = Class.forName(source[0]);
                Method m = c.getMethod(source[1]);
                m.setAccessible(true);
                method = m;
                Log.i(WebPlayer.TAG, "video ids from " + source[0]);
                return;
            } catch (Throwable ignored) {
                // Try the next one.
            }
        }
        Log.e(WebPlayer.TAG, "no ReVanced VideoInformation class: patch the APK with ReVanced first");
    }
}
