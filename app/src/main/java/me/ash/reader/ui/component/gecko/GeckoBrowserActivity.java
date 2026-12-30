package me.ash.reader.ui.component.gecko;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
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
    private static final String STATE_URL = "gecko_current_url";
    private static final String TEST_URL = "https://example.org/";
    private static GeckoRuntime runtime;
    private GeckoSession session;
    private GeckoView geckoView;
    private GeckoChromeState chrome;
    private String currentUrl;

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
            GeckoBrowserChrome.install(this, geckoView, chrome,
                    this::finish,
                    () -> { if (session != null && chrome.getBackAvailable()) session.goBack(); },
                    () -> { if (session != null && chrome.getForwardAvailable()) session.goForward(); },
                    () -> { if (session != null) session.reload(); },
                    () -> { if (session != null) session.stop(); },
                    () -> { if (session != null) session.loadUri(TEST_URL); },
                    url -> { if (session != null && isWebUrl(url)) session.loadUri(url); });

            if (runtime == null) runtime = GeckoRuntime.create(getApplicationContext());
            session = new GeckoSession();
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
                        if (isWebUrl(url)) currentUrl = url;
                    }
                }

                @Override
                public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s,
                        GeckoSession.NavigationDelegate.LoadRequest request) {
                    if (isWebUrl(request.uri) || "about:blank".equals(request.uri)) {
                        return GeckoResult.fromValue(AllowOrDeny.ALLOW);
                    }
                    return GeckoResult.fromValue(AllowOrDeny.DENY);
                }
            });
            session.setProgressDelegate(new GeckoSession.ProgressDelegate() {
                @Override
                public void onPageStart(GeckoSession s, String url) {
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

            session.loadUri(currentUrl);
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
        if (geckoView != null) geckoView.releaseSession();
        if (session != null && session.isOpen()) session.close();
        session = null;
        geckoView = null;
        super.onDestroy();
    }
}
