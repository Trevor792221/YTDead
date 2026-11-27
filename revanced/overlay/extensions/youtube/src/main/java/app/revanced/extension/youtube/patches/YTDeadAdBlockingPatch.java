package app.revanced.extension.youtube.patches;

import static java.lang.Boolean.TRUE;

import androidx.annotation.Nullable;

import java.util.regex.Pattern;

import app.revanced.extension.shared.Logger;
import app.revanced.extension.shared.settings.BooleanSetting;

/**
 * YTDead's network-level ad blocking (YTDead: app/src/main/assets/extensions/tweaks/background.js),
 * applied to every request YouTube makes through Cronet.
 *
 * A blocked request is pointed at a local address that refuses the connection at once, so
 * YouTube sees an ordinary network failure, as it would for a request a content blocker cancelled.
 */
@SuppressWarnings("unused")
public final class YTDeadAdBlockingPatch {

    public static final BooleanSetting BLOCK_AD_REQUESTS =
            new BooleanSetting("revanced_ytdead_block_ad_requests", TRUE, true);

    /** Where blocked requests go: nothing listens there, so the request fails immediately. */
    private static final String BLOCKED_URL = "https://127.0.0.1/ytdead-blocked";

    /**
     * Ad servers. Same list as YTDead, plus DoubleClick's ad media host (2mdn.net), which the
     * app uses where the website does not.
     */
    private static final Pattern BLOCK_HOSTS = Pattern.compile(
            "^https?://([^/?#]*\\.)?(doubleclick\\.net|googlesyndication\\.com|googleadservices\\.com"
                    + "|googletagservices\\.com|imasdk\\.googleapis\\.com|ads\\.youtube\\.com|2mdn\\.net)"
                    + "(:\\d+)?([/?#]|$)",
            Pattern.CASE_INSENSITIVE);

    /**
     * Ad requests on YouTube's own hosts. Same rules as YTDead; the app reaches InnerTube
     * through youtubei.googleapis.com, so that host is covered as well as www/m/music.youtube.com.
     */
    private static final Pattern[] BLOCK_URLS = {
            // Ad conversion, ad stats and ad tracking pings, mid-roll lookups, ad-break requests.
            Pattern.compile("^https://(www\\.|m\\.|music\\.)?youtube\\.com/"
                    + "(pagead/|api/stats/ads|ptracking|get_midroll_|youtubei/v1/player/ad_break)"),
            Pattern.compile("^https://youtubei\\.googleapis\\.com/youtubei/v1/player/ad_break"),
            // The ad script.
            Pattern.compile("^https://(www\\.|m\\.)?youtube\\.com/[^?]*/ad\\.js"),
            // Ads stitched into the video stream by YouTube's servers
            // (signed parameters include ctier=L, as in uBlock Origin's filters).
            Pattern.compile("^https://[^/]+\\.googlevideo\\.com/videoplayback\\?.*ctier=L&.*%2Cxpc%2Cctier%2C"),
    };

    private YTDeadAdBlockingPatch() {
    }

    private static boolean enabled() {
        try {
            return BLOCK_AD_REQUESTS.get();
        } catch (Throwable ex) {
            // Settings not readable yet: block, as the setting is on by default.
            return true;
        }
    }

    static boolean isAdRequest(String url) {
        if (BLOCK_HOSTS.matcher(url).find()) {
            return true;
        }
        for (Pattern pattern : BLOCK_URLS) {
            if (pattern.matcher(url).find()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Injection point: the URL of every new Cronet request.
     *
     * @return The URL to request, or a URL that fails at once if the request is an ad.
     */
    public static String filterUrl(@Nullable String url) {
        try {
            if (url != null && enabled() && isAdRequest(url)) {
                Logger.printDebug(() -> "Blocked ad request: " + url);
                return BLOCKED_URL;
            }
        } catch (Throwable ex) {
            // Never break a request over an ad.
            Logger.printException(() -> "filterUrl failure", ex);
        }
        return url;
    }
}
