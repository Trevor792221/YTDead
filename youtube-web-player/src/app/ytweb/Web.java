package app.ytweb;

import android.content.Context;
import android.net.Uri;
import android.util.Log;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Network side of the web player: ad blocking and putting our script into YouTube's pages. */
final class Web {
    // The same ad requests YTDead blocks (see app/src/main/assets/extensions/tweaks/background.js).
    private static final Pattern BLOCK_HOSTS = Pattern.compile(
            "(^|\\.)(doubleclick\\.net|googlesyndication\\.com|googleadservices\\.com"
                    + "|googletagservices\\.com|imasdk\\.googleapis\\.com|ads\\.youtube\\.com)$");
    private static final Pattern[] BLOCK_PATHS = {
            Pattern.compile("^https://(www|m)\\.youtube\\.com/(pagead/|api/stats/ads|ptracking|get_midroll_|youtubei/v1/player/ad_break)"),
            Pattern.compile("^https://(www|m)\\.youtube\\.com/[^?]*/ad\\.js"),
            Pattern.compile("^https://[^/]+\\.googlevideo\\.com/videoplayback\\?.*ctier=L&.*%2Cxpc%2Cctier%2C"),
    };
    private static final Pattern VIDEO_ID = Pattern.compile("^[A-Za-z0-9_-]{11}$");
    private static final Pattern HEAD = Pattern.compile("<head[^>]*>", Pattern.CASE_INSENSITIVE);

    private static String script;

    private Web() {
    }

    /** WebView's user agent as Chrome's: without "; wv", "Version/4.0" and the build. */
    static String chromeUserAgent(String webViewUa) {
        Matcher m = Pattern.compile("Chrome/([0-9]+)").matcher(webViewUa);
        String major = m.find() ? m.group(1) : "131";
        return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"
                + major + ".0.0.0 Mobile Safari/537.36";
    }

    /** The video ID in a youtube.com watch, Shorts or youtu.be link, or null. */
    static String videoIdOf(Uri uri) {
        if (uri == null || uri.getHost() == null) {
            return null;
        }
        String host = uri.getHost();
        String path = uri.getPath() == null ? "" : uri.getPath();
        String id = null;
        if (host.equals("youtu.be")) {
            id = path.length() > 1 ? path.substring(1) : null;
        } else if (host.equals("youtube.com") || host.endsWith(".youtube.com")) {
            if (path.equals("/watch")) {
                id = uri.getQueryParameter("v");
            } else if (path.startsWith("/shorts/")) {
                id = path.substring("/shorts/".length());
            }
        }
        return id != null && VIDEO_ID.matcher(id).matches() ? id : null;
    }

    static synchronized String injectScript(Context context) {
        if (script == null) {
            try (InputStream in = context.getAssets().open("ytweb/inject.js")) {
                script = new String(readAll(in), StandardCharsets.UTF_8);
            } catch (Throwable t) {
                Log.e(WebPlayer.TAG, "inject.js missing", t);
                script = "";
            }
        }
        return script;
    }

    static WebResourceResponse intercept(Context context, WebResourceRequest request) {
        String url = request.getUrl().toString();
        String host = request.getUrl().getHost();
        if (host != null && BLOCK_HOSTS.matcher(host).find()) {
            return empty();
        }
        for (Pattern p : BLOCK_PATHS) {
            if (p.matcher(url).find()) {
                return empty();
            }
        }
        if (request.isForMainFrame() && "GET".equals(request.getMethod())
                && "m.youtube.com".equals(host)) {
            try {
                return fetchWithScript(context, request);
            } catch (Throwable t) {
                Log.w(WebPlayer.TAG, "page fetch failed; WebView loads it itself", t);
            }
        }
        return null;
    }

    private static WebResourceResponse empty() {
        return new WebResourceResponse("text/plain", "utf-8", 204, "No Content",
                new HashMap<>(), new ByteArrayInputStream(new byte[0]));
    }

    /**
     * Loads a YouTube page ourselves and returns it with our script at the top of its head, so
     * it runs before any of YouTube's own scripts (the ad removal must be in place before the
     * page reads its data). Returns null for anything but a plain HTML page, which WebView then
     * loads by itself.
     */
    private static WebResourceResponse fetchWithScript(Context context, WebResourceRequest request)
            throws Exception {
        String url = request.getUrl().toString();
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        for (Map.Entry<String, String> h : request.getRequestHeaders().entrySet()) {
            String name = h.getKey().toLowerCase(Locale.ROOT);
            if (!name.equals("accept-encoding") && !name.equals("cookie")) {
                c.setRequestProperty(h.getKey(), h.getValue());
            }
        }
        CookieManager cookies = CookieManager.getInstance();
        String cookie = cookies.getCookie(url);
        if (cookie != null) {
            c.setRequestProperty("Cookie", cookie);
        }
        try {
            int code = c.getResponseCode();
            Map<String, List<String>> headers = c.getHeaderFields();
            for (Map.Entry<String, List<String>> h : headers.entrySet()) {
                if (h.getKey() != null && h.getKey().equalsIgnoreCase("set-cookie")) {
                    for (String value : h.getValue()) {
                        cookies.setCookie(url, value);
                    }
                }
            }
            String type = c.getContentType();
            if (code != 200 || type == null || !type.toLowerCase(Locale.ROOT).startsWith("text/html")) {
                return null; // redirects (consent page, sign-in) and errors: WebView handles them
            }
            String html;
            try (InputStream in = c.getInputStream()) {
                html = new String(readAll(in), StandardCharsets.UTF_8);
            }
            String tag = "<script>" + injectScript(context) + "</script>";
            Matcher head = HEAD.matcher(html);
            html = head.find()
                    ? html.substring(0, head.end()) + tag + html.substring(head.end())
                    : tag + html;
            Map<String, String> out = new HashMap<>();
            for (Map.Entry<String, List<String>> h : headers.entrySet()) {
                String name = h.getKey();
                if (name == null || h.getValue().isEmpty()) {
                    continue;
                }
                String lower = name.toLowerCase(Locale.ROOT);
                // Our script has no nonce, so the page's script policy goes; the body is decoded.
                if (lower.startsWith("content-security-policy") || lower.equals("content-length")
                        || lower.equals("content-encoding") || lower.equals("transfer-encoding")
                        || lower.equals("set-cookie") || lower.equals("content-type")) {
                    continue;
                }
                out.put(name, h.getValue().get(0));
            }
            cookies.flush();
            return new WebResourceResponse("text/html", "utf-8", 200, "OK", out,
                    new ByteArrayInputStream(html.getBytes(StandardCharsets.UTF_8)));
        } finally {
            c.disconnect();
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
