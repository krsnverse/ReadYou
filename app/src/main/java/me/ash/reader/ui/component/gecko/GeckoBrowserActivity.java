package me.ash.reader.ui.component.gecko;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;
import org.mozilla.geckoview.WebExtension;
import org.mozilla.geckoview.GeckoSessionSettings;
import android.text.TextUtils;
import android.util.Log;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import java.util.List;
import me.ash.reader.R;
import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoView;

/**
 * Experimental in-app browser. The RSS reader and its existing WebView remain unchanged.
 * A single GeckoRuntime retains cookies and extension state inside this application.
 */
public final class GeckoBrowserActivity extends ComponentActivity {
    private static final String TAG = "GeckoBrowser";
    private static final String EXTRA_URL = "gecko_url";
    public static final String RESULT_ARTICLE_ID = "article_id";
    public static final String RESULT_ARTICLE_HTML = "article_html";
    private static final String EXTRA_ARTICLE_ID = "gecko_article_id";
    private static final String STATE_URL = "gecko_current_url";
    private static final String TEST_URL = "https://example.org/";
    private static GeckoRuntime runtime;
    private GeckoSession session;
    private GeckoView geckoView;
    private GeckoChromeState chrome;
    private String currentUrl;
    private String originalUrl;
    private String articleId;
    private WebExtension.Port articlePort;
    private String captureToken;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private GeckoAddonManager addons;

    public static Intent readerIntent(Context context, String url, String articleId) {
        return new Intent(context, GeckoBrowserActivity.class)
                .putExtra(EXTRA_URL, url).putExtra(EXTRA_ARTICLE_ID, articleId);
    }

    private static boolean samePublisher(String a, String b) {
        if (!isWebUrl(a) || !isWebUrl(b)) return false;
        String first = Uri.parse(a).getHost();
        String second = Uri.parse(b).getHost();
        if (first == null || second == null) return false;
        return first.replaceFirst("(?i)^www\\.", "").equalsIgnoreCase(second.replaceFirst("(?i)^www\\.", ""))
                && "https".equalsIgnoreCase(Uri.parse(b).getScheme());
    }

    private static boolean samePage(String a, String b) {
        if (!isWebUrl(a) || !isWebUrl(b)) return false;
        return Uri.parse(a).buildUpon().fragment(null).build().equals(
                Uri.parse(b).buildUpon().fragment(null).build());
    }

    private void requestArticle() {
        if (articleId == null || !samePublisher(originalUrl, chrome.getUrl())) {
            Toast.makeText(this, "Open the original publisher's article after signing in.", Toast.LENGTH_LONG).show();
            return;
        }
        if (articlePort == null || !samePage(chrome.getUrl(), articlePort.sender.url)) {
            Toast.makeText(this, "Page is not ready. Reload it and try again.", Toast.LENGTH_LONG).show();
            return;
        }
        captureToken = UUID.randomUUID().toString();
        final String token = captureToken;
        try {
            articlePort.postMessage(new JSONObject().put("action", "capture").put("token", token));
            handler.postDelayed(() -> {
                if (token.equals(captureToken)) {
                    captureToken = null;
                    Toast.makeText(this, "Could not read the article. Try reloading.", Toast.LENGTH_LONG).show();
                }
            }, 7000);
        } catch (Exception e) {
            captureToken = null;
            Toast.makeText(this, "Unable to read the current page.", Toast.LENGTH_LONG).show();
        }
    }

    private void attachArticleBridge(WebExtension extension) {
        if (session == null || articleId == null || isFinishing() || isDestroyed()) return;
        session.getWebExtensionController().setMessageDelegate(extension, new WebExtension.MessageDelegate() {
            @Override public void onConnect(WebExtension.Port port) {
                if (port.sender.session != session || !port.sender.isTopLevel()
                        || !samePublisher(originalUrl, port.sender.url)) {
                    port.disconnect();
                    return;
                }
                articlePort = port;
                port.setDelegate(new WebExtension.PortDelegate() {
                    @Override public void onDisconnect(WebExtension.Port disconnected) {
                        if (articlePort == disconnected) { articlePort = null; captureToken = null; }
                    }
                    @Override public void onPortMessage(Object message, WebExtension.Port sender) {
                        if (sender != articlePort || !(message instanceof JSONObject)
                                || captureToken == null || !samePublisher(originalUrl, chrome.getUrl())
                                || !samePage(chrome.getUrl(), sender.sender.url)) return;
                        JSONObject result = (JSONObject) message;
                        if (!captureToken.equals(result.optString("token"))) return;
                        captureToken = null;
                        if (result.has("error")) {
                            Toast.makeText(GeckoBrowserActivity.this, result.optString("error"), Toast.LENGTH_LONG).show();
                            return;
                        }
                        JSONArray blocks = result.optJSONArray("blocks");
                        if (blocks == null) return;
                        StringBuilder html = new StringBuilder();
                        int length = 0;
                        for (int i = 0; i < blocks.length(); i++) {
                            JSONObject entry = blocks.optJSONObject(i);
                            if (entry == null) continue;
                            String value = entry.optString("text");
                            length += value.length();
                            if (length > 90000) break;
                            String tag = entry.optString("tag");
                            if (!tag.matches("p|h2|h3|h4|blockquote")) tag = "p";
                            html.append("<").append(tag).append(">").append(TextUtils.htmlEncode(value))
                                    .append("</").append(tag).append(">");
                        }
                        if (length < 500 || html.length() > 160000) {
                            Toast.makeText(GeckoBrowserActivity.this, "No readable article, or the article is too large.", Toast.LENGTH_LONG).show();
                            return;
                        }
                        Intent data = new Intent().putExtra(RESULT_ARTICLE_ID, articleId)
                                .putExtra(RESULT_ARTICLE_HTML, html.toString());
                        setResult(RESULT_OK, data);
                        finish();
                    }
                });
            }
        }, "readyou_article");
    }


    public static boolean isWebUrl(String url) {
        if (url == null) return false;
        Uri uri = Uri.parse(url.trim());
        String scheme = uri.getScheme();
        return ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                && !TextUtils.isEmpty(uri.getHost());
    }

    public static boolean open(Context context, String url) {
        if (!isWebUrl(url)) return false;
        Intent intent = new Intent(context, GeckoBrowserActivity.class);
        intent.putExtra(EXTRA_URL, url.trim());
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
        return true;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        originalUrl = getIntent().getStringExtra(EXTRA_URL);
        articleId = getIntent().getStringExtra(EXTRA_ARTICLE_ID);
        currentUrl = savedInstanceState == null
                ? getIntent().getStringExtra(EXTRA_URL)
                : savedInstanceState.getString(STATE_URL, getIntent().getStringExtra(EXTRA_URL));
        if (!isWebUrl(currentUrl)) {
            finish();
            return;
        }

        try {
            setTitle(R.string.gecko_browser);
            chrome = new GeckoChromeState(currentUrl);
            geckoView = new GeckoView(this);
            if (runtime == null) runtime = GeckoRuntime.create(getApplicationContext());
            addons = new GeckoAddonManager(this, runtime, url -> { if (session != null) session.loadUri(url); });
            GeckoBrowserChrome.install(this, geckoView, chrome, addons, articleId != null, this::requestArticle,
                    this::finish,
                    () -> { if (session != null && chrome.getBackAvailable()) session.goBack(); },
                    () -> { if (session != null && chrome.getForwardAvailable()) session.goForward(); },
                    () -> { if (session != null) session.reload(); },
                    () -> { if (session != null) session.stop(); },
                    () -> { if (session != null) session.loadUri(TEST_URL); },
                    url -> { if (session != null && isWebUrl(url)) session.loadUri(url); });

            session = new GeckoSession(new GeckoSessionSettings.Builder().usePrivateMode(false).build());
            session.setContentDelegate(new GeckoSession.ContentDelegate() {});
            session.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
                @Override
                public void onCanGoBack(GeckoSession s, boolean available) {
                    chrome.setBackAvailable(available);
                }

                @Override
                public void onCanGoForward(GeckoSession s, boolean available) {
                    chrome.setForwardAvailable(available);
                }

                @Override
                public void onLocationChange(GeckoSession s, String url,
                        List<GeckoSession.PermissionDelegate.ContentPermission> permissions,
                        Boolean hasUserGesture) {
                    if (url != null) {
                        chrome.setUrl(url);
                        if (!url.equals(currentUrl)) captureToken = null;
                        if (isWebUrl(url)) currentUrl = url;
                    }
                }

                @Override
                public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s,
                        GeckoSession.NavigationDelegate.LoadRequest request) {
                    if (isWebUrl(request.uri) || "about:blank".equals(request.uri) || addons.isAllowedOptionsUrl(request.uri)) {
                        return GeckoResult.fromValue(AllowOrDeny.ALLOW);
                    }
                    return GeckoResult.fromValue(AllowOrDeny.DENY);
                }
            });
            session.setProgressDelegate(new GeckoSession.ProgressDelegate() {
                @Override
                public void onPageStart(GeckoSession s, String url) {
                    captureToken = null;
                    chrome.setLoading(true);
                    chrome.setProgress(0);
                }

                @Override
                public void onProgressChange(GeckoSession s, int progress) {
                    chrome.setProgress(progress);
                }

                @Override
                public void onPageStop(GeckoSession s, boolean success) {
                    chrome.setLoading(false);
                    chrome.setProgress(100);
                }
            });
            session.open(runtime);
            geckoView.setSession(session);
            getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
                @Override public void handleOnBackPressed() { goBackOrClose(); }
            });

            // This bundled WebExtension runs only on example.org (the deliberate test page).
            // It grants no site-wide access and does not alter access controls.
            runtime.getWebExtensionController()
                    .ensureBuiltIn("resource://android/assets/gecko_script_test/",
                            "script-test@readyou.local")
                    .accept(extension -> runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            chrome.setScriptReady(extension != null);
                        }
                    }), error -> runOnUiThread(() -> {
                        Log.w(TAG, "Test extension installation failed", error);
                        if (!isFinishing() && !isDestroyed()) {
                            Toast.makeText(this, R.string.gecko_extension_error,
                                    Toast.LENGTH_LONG).show();
                        }
                    }));

            if (articleId == null) session.loadUri(currentUrl);
            else runtime.getWebExtensionController()
                .ensureBuiltIn("resource://android/assets/gecko_readable_article/", "readable-article@readyou.local")
                .accept(extension -> runOnUiThread(() -> {
                    if (session == null || isFinishing() || isDestroyed()) return;
                    if (extension != null) attachArticleBridge(extension);
                    session.loadUri(currentUrl);
                }), error -> runOnUiThread(() -> {
                    if (session == null || isFinishing() || isDestroyed()) return;
                    Toast.makeText(this, "Article bridge unavailable; browser still works.", Toast.LENGTH_LONG).show();
                    session.loadUri(currentUrl);
                }));
        } catch (RuntimeException | LinkageError error) {
            Log.e(TAG, "Unable to initialize GeckoView", error);
            Toast.makeText(this, R.string.gecko_browser_error, Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void goBackOrClose() {
        if (session != null && chrome != null && chrome.getBackAvailable()) {
            session.goBack();
        } else {
            finish();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putString(STATE_URL, currentUrl);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        captureToken = null;
        if (articlePort != null) articlePort.disconnect();
        if (addons != null) addons.close();
        if (geckoView != null) geckoView.releaseSession();
        if (session != null && session.isOpen()) session.close();
        session = null;
        geckoView = null;
        super.onDestroy();
    }
}
