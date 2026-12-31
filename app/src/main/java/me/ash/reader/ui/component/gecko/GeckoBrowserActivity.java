package me.ash.reader.ui.component.gecko;

import android.app.Activity;
import android.content.Context;
import android.content.ClipData;
import android.webkit.MimeTypeMap;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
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
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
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
    private ActivityResultLauncher<Intent> filePicker;
    private GeckoSession.PromptDelegate.FilePrompt pendingFilePrompt;
    private GeckoResult<GeckoSession.PromptDelegate.PromptResponse> pendingFileResult;

    private void completeFilePicker(Intent data, boolean accepted) {
        GeckoSession.PromptDelegate.FilePrompt prompt = pendingFilePrompt;
        GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result = pendingFileResult;
        pendingFilePrompt = null;
        pendingFileResult = null;
        if (prompt == null || result == null || prompt.isComplete()) return;
        try {
            LinkedHashSet<Uri> uris = new LinkedHashSet<>();
            if (accepted && data != null) {
                if (data.getData() != null) uris.add(data.getData());
                ClipData clip = data.getClipData();
                if (clip != null) {
                    for (int i = 0; i < clip.getItemCount(); i++) {
                        Uri uri = clip.getItemAt(i).getUri();
                        if (uri != null) uris.add(uri);
                    }
                }
            }
            if (uris.isEmpty()) result.complete(prompt.dismiss());
            else if (prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE) {
                result.complete(prompt.confirm(getApplicationContext(), uris.toArray(new Uri[0])));
            } else {
                result.complete(prompt.confirm(getApplicationContext(), uris.iterator().next()));
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "File selection could not be opened", e);
            if (!prompt.isComplete()) result.complete(prompt.dismiss());
            Toast.makeText(this, "Unable to open selected file.", Toast.LENGTH_SHORT).show();
        }
    }

    private GeckoResult<GeckoSession.PromptDelegate.PromptResponse> showFilePicker(
            GeckoSession.PromptDelegate.FilePrompt prompt) {
        if (pendingFilePrompt != null || prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.FOLDER
                || isFinishing() || isDestroyed()) {
            return GeckoResult.fromValue(prompt.dismiss());
        }
        // Android Storage Access Framework: only files explicitly chosen by the user are exposed.
        // Do not request broad storage permissions; unknown file extensions fall back to all files.
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ArrayList<String> types = new ArrayList<>();
        boolean unknown = false;
        if (prompt.mimeTypes != null) for (String value : prompt.mimeTypes) {
            if (value == null) continue;
            for (String raw : value.split(",")) {
                String type = raw.trim();
                if (type.startsWith(".")) {
                    type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(type.substring(1).toLowerCase(Locale.ROOT));
                }
                if (type != null && type.contains("/")) types.add(type);
                else unknown = true;
            }
        }
        if (!unknown && types.size() == 1) intent.setType(types.get(0));
        else {
            intent.setType("*/*");
            if (!unknown && types.size() > 1) intent.putExtra(Intent.EXTRA_MIME_TYPES, types.toArray(new String[0]));
        }
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,
                prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE);
        GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result = new GeckoResult<>();
        pendingFilePrompt = prompt;
        pendingFileResult = result;
        try {
            filePicker.launch(intent);
        } catch (RuntimeException e) {
            completeFilePicker(null, false);
            Toast.makeText(this, "No file picker available.", Toast.LENGTH_SHORT).show();
        }
        return result;
    }

    public static Intent readerIntent(Context context, String url, String articleId) {
        return new Intent(context, GeckoBrowserActivity.class)
                .putExtra(EXTRA_URL, url).putExtra(EXTRA_ARTICLE_ID, articleId);
    }

    private static boolean samePublisher(String a, String b) {
        if (!isWebUrl(a) || !isWebUrl(b)) return false;
        String first = Uri.parse(a).getHost();
        String second = Uri.parse(b).getHost();
        if (first == null || second == null) return false;
        if ("freedium-mirror.cfd".equalsIgnoreCase(second) && "https".equalsIgnoreCase(Uri.parse(b).getScheme())) {
            // Compare the post identifier even for custom publication domains and wrapped URLs.
            java.util.regex.Pattern post = java.util.regex.Pattern.compile("(?i)(?:/|-)([a-f0-9]{12})(?=[/?#&]|$)");
            java.util.regex.Matcher source = post.matcher(String.valueOf(Uri.parse(a).getPath()));
            java.util.regex.Matcher destination = post.matcher(Uri.decode(b));
            String id = null;
            while (source.find()) id = source.group(1);
            while (destination.find()) if (destination.group(1).equalsIgnoreCase(id)) return true;
            return false;
        }
        Uri original = Uri.parse(a);
        Uri current = Uri.parse(b);
        if (!"https".equalsIgnoreCase(current.getScheme())) return false;

        // JMI's authorized EPW institutional proxy changes only the host. Do not
        // trust other proxy hosts, other publishers, login pages or unrelated articles.
        if (("epw.in".equalsIgnoreCase(first) || "www.epw.in".equalsIgnoreCase(first))
                && "www-epw-in.jmi.mapmyaccess.com".equalsIgnoreCase(second)) {
            String path = original.getEncodedPath();
            return (current.getPort() == -1 || current.getPort() == 443)
                    && path != null && (path.startsWith("/journal/") || path.startsWith("/engage/article/"))
                    && TextUtils.equals(path, current.getEncodedPath())
                    && TextUtils.equals(original.getEncodedQuery(), current.getEncodedQuery());
        }
        return first.replaceFirst("(?i)^www\\.", "").equalsIgnoreCase(second.replaceFirst("(?i)^www\\.", ""));
    }

    private static boolean samePage(String a, String b) {
        if (!isWebUrl(a) || !isWebUrl(b)) return false;
        return Uri.parse(a).buildUpon().fragment(null).build().equals(
                Uri.parse(b).buildUpon().fragment(null).build());
    }

    private String approvedPage;
    private boolean confirming;
    private boolean canRead(String url) {
        return trusted(this, originalUrl, url) || (approvedPage != null && samePage(approvedPage, url));
    }
    private static String route(String from, String to) {
        return Uri.parse(from).getEncodedAuthority() + " -> " + Uri.parse(to).getEncodedAuthority();
    }
    private static boolean trusted(Context c, String from, String to) {
        return isWebUrl(to) && "https".equalsIgnoreCase(Uri.parse(to).getScheme()) &&
            (samePublisher(from,to) || c.getSharedPreferences("readerRoutes",0).getBoolean(route(from,to),false));
    }
    public static final class BackgroundReader implements AutoCloseable {
        private final Handler timer = new Handler(Looper.getMainLooper());
        private final GeckoSession tab = new GeckoSession();
        private boolean closed;
        private String page, token;
        private WebExtension.Port active;
        private int tries;
        private final java.util.function.BiConsumer<String,String> callback;
        private void done(String html, String reason) {
            if (closed) return;
            close();
            callback.accept(html,reason);
        }
        public void close() {
            if (closed) return;
            closed = true;
            timer.removeCallbacksAndMessages(null);
            if (tab.isOpen()) tab.close();
        }
        private void read(WebExtension.Port p) {
            if (closed || p != active || !samePage(page,p.sender.url)) return;
            token = UUID.randomUUID().toString();
            try { p.postMessage(new JSONObject().put("action","capture").put("background",true).put("token",token)); }
            catch(Exception e) { done(null,"Reader connection interrupted"); }
        }
        public BackgroundReader(Context context, String url, java.util.function.BiConsumer<String,String> cb) {
            callback = cb;
            timer.postDelayed(() -> done(null,"Timeout · open the globe to check access"),30000);
            if(runtime == null) runtime = GeckoRuntime.create(context.getApplicationContext());
            tab.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
                @Override public void onLocationChange(GeckoSession s,String u,List<GeckoSession.PermissionDelegate.ContentPermission> permissions, Boolean gesture) {
                    if (!samePage(page,u)) token=null;
                    page=u;
                }
                @Override public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s,GeckoSession.NavigationDelegate.LoadRequest r) {
                    return GeckoResult.fromValue(isWebUrl(r.uri)?AllowOrDeny.ALLOW:AllowOrDeny.DENY);
                }
            });
            tab.open(runtime);
            tab.setActive(true);
            runtime.getWebExtensionController().ensureBuiltIn("resource://android/assets/gecko_readable_article/","readable-article@readyou.local")
                .accept(ext -> {
                    if (closed || ext==null) return;
                    tab.getWebExtensionController().setMessageDelegate(ext,new WebExtension.MessageDelegate(){
                        @Override public void onConnect(WebExtension.Port p) {
                            if(closed || p.sender.session!=tab || !p.sender.isTopLevel()) return;
                            active=p;
                            token=null;
                            tries=0;
                            p.setDelegate(new WebExtension.PortDelegate(){
                                @Override public void onDisconnect(WebExtension.Port port){if(active==port)active=null;}
                                @Override public void onPortMessage(Object obj,WebExtension.Port port){
                                    if(closed || port!=active || !(obj instanceof JSONObject) || token==null || !samePage(page,port.sender.url) || !trusted(context,url,page)) return;
                                    JSONObject result=(JSONObject)obj;
                                    if(!token.equals(result.optString("token"))) return;
                                    token=null;
                                    if(result.has("error")){
                                        if(result.optString("error").startsWith("Access") || result.optString("error").startsWith("Verification")) {done(null,result.optString("error"));return;}
                                        if(++tries<3) timer.postDelayed(()->read(port),1400);
                                        else done(null,result.optString("error"));
                                        return;
                                    }
                                    String source=result.optString("html");
                                    if(source.length()>2000000){done(null,"Article too large");return;}
                                    org.jsoup.safety.Safelist safe = new org.jsoup.safety.Safelist()
                            .addTags("p","br","hr","h2","h3","h4","blockquote","pre","code","em","strong","sub","sup","ul","ol","li","a","img","figure","figcaption","table","caption","thead","tbody","tfoot","tr","th","td")
                            .addAttributes("a","href","title").addProtocols("a","href","https","http")
                            .addAttributes("img","src","alt").addProtocols("img","src","https")
                            .addAttributes("td","colspan","rowspan").addAttributes("th","colspan","rowspan");
                        String html = org.jsoup.Jsoup.clean(source, safe);
                        int length = org.jsoup.Jsoup.parseBodyFragment(html).text().length();

                                    if((length < 150) || html.length()>2400000) done(null,"Incomplete article");
                                    else done(html,"Gecko · "+Uri.parse(page).getHost()+" · "+length+" characters");
                                }
                            });
                            timer.postDelayed(()->{
                                if(closed || active!=p || !samePage(page,p.sender.url))return;
                                if(!trusted(context,url,page)) done(null,"Approve this redirect via globe → Read in Read You");
                                else read(p);
                            },180);
                        }
                    },"readyou_article");
                    tab.loadUri(url);
                },err -> done(null,"Reader extension unavailable"));
        }
    }

    private boolean automatic;
    private int attempts;
    private final Runnable retry = this::tryCapture;
    private void requestArticle() {
        automatic = false;
        attempts = 0;
        handler.removeCallbacks(retry);
        tryCapture();
    }
    private void tryCapture() {
        if (session == null || isFinishing() || captureToken != null) return;
        String url = chrome.getUrl();
        if (articleId == null || !isWebUrl(url) || !"https".equalsIgnoreCase(Uri.parse(url).getScheme())) return;
        if (!canRead(url)) {
            if (confirming || articlePort == null || !samePage(url, articlePort.sender.url)) return;
            confirming = true;
            new android.app.AlertDialog.Builder(this)
                .setTitle("Read this redirected page?")
                .setMessage("Use the visible article from " + Uri.parse(url).getHost() + " as the offline copy for this feed item?")
                .setPositiveButton("Read article", (dialog, which) -> {
                    if (samePage(url, chrome.getUrl())) { approvedPage = url; requestArticle(); }
                })
                .setNeutralButton("Always for this route", (dialog, which) -> {
                    if(samePage(url,chrome.getUrl())){
                        getSharedPreferences("readerRoutes",0).edit().putBoolean(route(originalUrl,url),true).apply();
                        requestArticle();
                    }
                })
                .setNegativeButton("Stay here", (dialog, which) -> automatic = false)
                .setOnDismissListener(dialog -> confirming = false).show();
            return;
        }
        if (articlePort == null || !samePage(chrome.getUrl(), articlePort.sender.url)) {
            if (++attempts < 24) handler.postDelayed(retry, 350);
            else Toast.makeText(this, articlePort == null ? "Reader script did not connect (R1)" : "Reader page changed (R2)", Toast.LENGTH_LONG).show();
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
                        || !isWebUrl(port.sender.url) || !"https".equalsIgnoreCase(Uri.parse(port.sender.url).getScheme())) {
                    port.disconnect();
                    return;
                }
                articlePort = port;
                if (automatic) {
                    handler.removeCallbacks(retry);
                    handler.postDelayed(retry, 280);
                }
                port.setDelegate(new WebExtension.PortDelegate() {
                    @Override public void onDisconnect(WebExtension.Port disconnected) {
                        if (articlePort == disconnected) { articlePort = null; captureToken = null; }
                    }
                    @Override public void onPortMessage(Object message, WebExtension.Port sender) {
                        if (sender != articlePort || !(message instanceof JSONObject)
                                || captureToken == null || !canRead(chrome.getUrl())
                                || !samePage(chrome.getUrl(), sender.sender.url)) return;
                        JSONObject result = (JSONObject) message;
                        if (!captureToken.equals(result.optString("token"))) return;
                        captureToken = null;
                        if (result.has("error")) {
                            if (automatic && ++attempts < 4) { handler.postDelayed(retry, 1400); return; }
                            Toast.makeText(GeckoBrowserActivity.this, result.optString("error"), Toast.LENGTH_LONG).show();
                            return;
                        }
                        String source = result.optString("html");
                        if (source.length() > 2000000) {
                            Toast.makeText(GeckoBrowserActivity.this, "Article too large for reader transfer", Toast.LENGTH_LONG).show();
                            return;
                        }
                        org.jsoup.safety.Safelist safe = new org.jsoup.safety.Safelist()
                            .addTags("p","br","hr","h2","h3","h4","blockquote","pre","code","em","strong","sub","sup","ul","ol","li","a","img","figure","figcaption","table","caption","thead","tbody","tfoot","tr","th","td")
                            .addAttributes("a","href","title").addProtocols("a","href","https","http")
                            .addAttributes("img","src","alt").addProtocols("img","src","https")
                            .addAttributes("td","colspan","rowspan").addAttributes("th","colspan","rowspan");
                        String html = org.jsoup.Jsoup.clean(source, safe);
                        int length = org.jsoup.Jsoup.parseBodyFragment(html).text().length();
                        if ((length < 150) || html.length() == 0 || html.length() > 2400000) {
                            Toast.makeText(GeckoBrowserActivity.this, "No readable article, or the article is too large.", Toast.LENGTH_LONG).show();
                            return;
                        }
                        final String id = articleId;
                        new Thread(() -> {
                            String token = UUID.randomUUID().toString();
                            java.io.File file = new java.io.File(getCacheDir(), "read-" + token);
                            try {
                                java.nio.file.Files.write(file.toPath(),html.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                                runOnUiThread(() -> {
                                    if (isFinishing() || isDestroyed()) { file.delete(); return; }
                                    setResult(RESULT_OK,new Intent().putExtra(RESULT_ARTICLE_ID,id)
                                        .putExtra(RESULT_ARTICLE_HTML,token));
                                    finish();
                                });
                            } catch (java.io.IOException ex) {
                                file.delete();
                                runOnUiThread(() -> Toast.makeText(GeckoBrowserActivity.this,"Unable to cache article",Toast.LENGTH_LONG).show());
                            }
                        }, "ArticleTransfer").start();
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

    public static String consumeArticle(Context context, String token) {
        if (!token.matches("[a-f0-9-]{36}")) return null;
        java.io.File file = new java.io.File(context.getCacheDir(),"read-" + token);
        try {
            return new String(java.nio.file.Files.readAllBytes(file.toPath()),java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException ex) { return null; }
        finally { file.delete(); }
    }

    private void receiveDocument(org.mozilla.geckoview.WebResponse response) {
        java.io.InputStream stream = response.body;
        if (stream == null) return;
        new Thread(() -> {
            java.io.File copy = null;
            try (java.io.BufferedInputStream input = new java.io.BufferedInputStream(stream)) {
                input.mark(8);
                for (byte b : "%PDF-".getBytes(java.nio.charset.StandardCharsets.US_ASCII))
                    if (input.read() != b) throw new java.io.IOException();
                input.reset();
                java.io.File dir = new java.io.File(getCacheDir(),"papers");
                dir.mkdirs();
                java.io.File[] old = dir.listFiles();
                if (old != null) for (java.io.File f : old)
                    if (System.currentTimeMillis() - f.lastModified() > 86400000L) f.delete();
                copy = java.io.File.createTempFile("paper-", ".pdf",dir);
                try (java.io.OutputStream out = new java.io.FileOutputStream(copy)) {
                    byte[] buf = new byte[32768];
                    int n;
                    long total = 0;
                    while ((n=input.read(buf)) != -1) {
                        total += n;
                        if (total > 128L*1024*1024) throw new java.io.IOException();
                        out.write(buf,0,n);
                    }
                }
                Uri uri = androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".fileprovider",copy);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Intent open = new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/pdf")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    Intent share = new Intent(Intent.ACTION_SEND).setType("application/pdf")
                        .putExtra(Intent.EXTRA_STREAM,uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    share.setClipData(ClipData.newRawUri("Paper", uri));
                    startActivity(Intent.createChooser(open,"Open or save PDF")
                        .putExtra(Intent.EXTRA_INITIAL_INTENTS,new Intent[]{share}));
                });
            } catch (Exception ex) {
                if (copy != null) copy.delete();
                runOnUiThread(() -> Toast.makeText(this,"Could not open download. Choose a PDF up to 128 MB.",Toast.LENGTH_LONG).show());
            }
        }, "PaperDownload").start();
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
        filePicker = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),
                result -> completeFilePicker(result.getData(), result.getResultCode() == RESULT_OK));
        automatic = getIntent().getBooleanExtra("auto_read", false);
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
            geckoView.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_YES);
            geckoView.setAutofillEnabled(true);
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
            session.setContentDelegate(new GeckoSession.ContentDelegate() {
                @Override public void onExternalResponse(GeckoSession s, org.mozilla.geckoview.WebResponse response) {
                    receiveDocument(response);
                }
            });
            session.setPromptDelegate(new GeckoSession.PromptDelegate() {
                @Override public GeckoResult<PromptResponse> onFilePrompt(GeckoSession s, FilePrompt prompt) {
                    return showFilePicker(prompt);
                }
            });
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
                        if (!url.equals(currentUrl)) { captureToken = null; approvedPage = null; }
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
        completeFilePicker(null, false);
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
