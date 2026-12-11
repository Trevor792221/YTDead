package app.ytweb;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.net.Uri;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * Full-screen Google sign-in for the web player. WebView shares cookies within the app, so once
 * signed in here the web player plays as that account.
 */
final class SignIn {
    private static final String URL = "https://accounts.google.com/ServiceLogin?service=youtube"
            + "&continue=" + Uri.encode("https://m.youtube.com/");

    private SignIn() {
    }

    static void show(Activity activity, Runnable done) {
        show(activity, done, URL);
    }

    static void show(Activity activity, Runnable done, String url) {
        Dialog dialog = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        WebView web = new WebView(activity);
        web.setBackgroundColor(Color.WHITE);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setUserAgentString(Web.chromeUserAgent(s.getUserAgentString()));
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String host = request.getUrl().getHost();
                if (request.isForMainFrame() && "m.youtube.com".equals(host)) {
                    // Signed in and sent back to YouTube.
                    CookieManager.getInstance().flush();
                    dialog.dismiss();
                    done.run();
                    return true;
                }
                return false;
            }
        });
        dialog.setContentView(web);
        dialog.setOnDismissListener(d -> web.destroy());
        dialog.show();
        web.loadUrl(url);
    }
}
