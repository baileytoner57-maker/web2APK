package io.github.web2apk;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

/**
 * Full-screen WebView wrapper. One class serves both the "tv" and "phone" flavors;
 * differences are driven by BuildConfig.IS_TV / FULLSCREEN / USER_AGENT_MODE.
 */
public class MainActivity extends Activity {

    private static final int FILE_REQUEST = 1001;
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/124.0.0.0 Safari/537.36";

    private FrameLayout root;
    private WebView webView;
    private ProgressBar progress;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private ValueCallback<Uri[]> filePathCallback;
    private long lastBackPress;
    private View cursor; // TV only: on-screen pointer moved with the remote
    private float cursorX, cursorY;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (wantsImmersive() && Build.VERSION.SDK_INT >= 28) {
            getWindow().getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }

        root = new FrameLayout(this);
        webView = new WebView(this);
        root.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.GONE);
        float dp = getResources().getDisplayMetrics().density;
        root.addView(progress, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (3 * dp)));
        setContentView(root);
        if (BuildConfig.IS_TV) addCursor(dp);

        configureWebView();

        if (savedInstanceState != null && webView.restoreState(savedInstanceState) != null) {
            return;
        }
        webView.loadUrl(BuildConfig.APP_URL);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(false);
        s.setAllowFileAccess(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(false);
        s.setUserAgentString(buildUserAgent(s.getUserAgentString()));

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new AppWebViewClient());
        webView.setWebChromeClient(new AppChromeClient());
        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, length) ->
                openExternally(Uri.parse(url)));
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        webView.requestFocus();
    }

    private String buildUserAgent(String defaultUa) {
        switch (BuildConfig.USER_AGENT_MODE) {
            case "desktop":
                return DESKTOP_UA;
            case "custom":
                return BuildConfig.CUSTOM_USER_AGENT.isEmpty() ? defaultUa : BuildConfig.CUSTOM_USER_AGENT;
            default:
                // "auto": look like regular Chrome rather than an embedded WebView, and on TV
                // drop the "Mobile" token so sites serve their big-screen layout.
                String ua = defaultUa.replace("; wv", "").replaceAll("Version/\\d+\\.\\d+ ", "");
                if (BuildConfig.IS_TV) {
                    ua = ua.replace(" Mobile", "");
                }
                return ua;
        }
    }

    // ---- Navigation --------------------------------------------------------------

    private boolean handleUrl(String url) {
        Uri uri = Uri.parse(url);
        String scheme = uri.getScheme();
        if (scheme == null) return false;
        switch (scheme) {
            case "http":
            case "https":
            case "about":
            case "data":
            case "blob":
            case "javascript":
                return false; // stay inside the app
            default:
                openExternally(uri, url);
                return true;
        }
    }

    private void openExternally(Uri uri) {
        openExternally(uri, uri.toString());
    }

    private void openExternally(Uri uri, String raw) {
        try {
            Intent intent = "intent".equals(uri.getScheme())
                    ? Intent.parseUri(raw, Intent.URI_INTENT_SCHEME)
                    : new Intent(Intent.ACTION_VIEW, uri);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show();
        }
    }

    private void showErrorPage(WebView view, String failingUrl) {
        String safeUrl = TextUtils.htmlEncode(failingUrl);
        String html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<style>body{margin:0;height:100vh;display:flex;flex-direction:column;align-items:center;"
                + "justify-content:center;font-family:sans-serif;background:#111;color:#eee;text-align:center}"
                + "h2{font-size:28px}p{opacity:.7;font-size:18px}"
                + "a{margin-top:24px;padding:14px 40px;background:#2563eb;color:#fff;border-radius:8px;"
                + "font-size:20px;text-decoration:none}a:focus{outline:4px solid #fff}</style></head><body>"
                + "<h2>" + TextUtils.htmlEncode(getString(R.string.error_title)) + "</h2>"
                + "<p>" + TextUtils.htmlEncode(getString(R.string.error_hint)) + "</p>"
                + "<a id='r' href='" + safeUrl + "' autofocus>" + TextUtils.htmlEncode(getString(R.string.retry))
                + "</a><script>document.getElementById('r').focus()</script></body></html>";
        view.loadDataWithBaseURL(failingUrl, html, "text/html", "UTF-8", failingUrl);
    }

    private class AppWebViewClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return handleUrl(request.getUrl().toString());
        }

        @SuppressWarnings("deprecation")
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) { // Android 6.0 path
            return handleUrl(url);
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            progress.setVisibility(View.VISIBLE);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            progress.setVisibility(View.GONE);
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (request.isForMainFrame()) {
                showErrorPage(view, request.getUrl().toString());
            }
        }
    }

    private class AppChromeClient extends WebChromeClient {
        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            progress.setProgress(newProgress);
        }

        // HTML5 video fullscreen
        @Override
        public void onShowCustomView(View view, CustomViewCallback callback) {
            if (customView != null) {
                callback.onCustomViewHidden();
                return;
            }
            customView = view;
            customViewCallback = callback;
            webView.setVisibility(View.GONE);
            root.addView(view, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            applyImmersive(true);
        }

        @Override
        public void onHideCustomView() {
            if (customView == null) return;
            root.removeView(customView);
            customView = null;
            webView.setVisibility(View.VISIBLE);
            if (customViewCallback != null) customViewCallback.onCustomViewHidden();
            customViewCallback = null;
            applyImmersive(wantsImmersive());
        }

        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                         FileChooserParams params) {
            if (filePathCallback != null) filePathCallback.onReceiveValue(null);
            filePathCallback = callback;
            try {
                startActivityForResult(params.createIntent(), FILE_REQUEST);
                return true;
            } catch (Exception e) {
                filePathCallback = null;
                return false;
            }
        }
    }

    // ---- Full-screen handling ----------------------------------------------------

    private boolean wantsImmersive() {
        return BuildConfig.IS_TV || BuildConfig.FULLSCREEN;
    }

    @SuppressWarnings("deprecation")
    private void applyImmersive(boolean on) {
        View decor = getWindow().getDecorView();
        if (on) {
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        } else {
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyImmersive(wantsImmersive() || customView != null);
    }

    // ---- Remote-control cursor ---------------------------------------------------

    private void addCursor(float dp) {
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(Color.WHITE);
        dot.setStroke((int) (3 * dp), Color.BLACK);
        cursor = new View(this);
        cursor.setBackground(dot);
        cursor.setElevation(100 * dp);
        root.addView(cursor, new FrameLayout.LayoutParams((int) (18 * dp), (int) (18 * dp)));
        root.post(() -> {
            cursorX = root.getWidth() / 2f;
            cursorY = root.getHeight() / 2f;
            placeCursor();
        });
    }

    private void placeCursor() {
        cursor.setX(cursorX - cursor.getWidth() / 2f);
        cursor.setY(cursorY - cursor.getHeight() / 2f);
        cursor.bringToFront();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (cursor == null) return super.dispatchKeyEvent(event);
        int key = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        int dx = key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
        int dy = key == KeyEvent.KEYCODE_DPAD_UP ? -1 : key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0;
        if (dx != 0 || dy != 0) {
            if (down) moveCursor(dx, dy, event.getRepeatCount());
            return true;
        }
        if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
            if (down && event.getRepeatCount() == 0) tap();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void moveCursor(int dx, int dy, int repeat) {
        float dp = getResources().getDisplayMetrics().density;
        // Holding a direction speeds the pointer up
        float step = Math.min(12 + repeat * 3, 48) * dp;
        cursorX = Math.max(0, Math.min(root.getWidth() - 1, cursorX + dx * step));
        float wantedY = cursorY + dy * step;
        float edge = 40 * dp;
        // Pushing against the top or bottom scrolls the page
        if (customView == null && (wantedY < edge || wantedY > root.getHeight() - edge)) {
            scrollAt(dy);
        }
        cursorY = Math.max(0, Math.min(root.getHeight() - 1, wantedY));
        placeCursor();
    }

    private void scrollAt(int direction) {
        // A mouse-wheel event also scrolls panels inside the page
        long now = SystemClock.uptimeMillis();
        MotionEvent.PointerProperties[] props = {new MotionEvent.PointerProperties()};
        props[0].toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords()};
        coords[0].x = cursorX;
        coords[0].y = cursorY;
        coords[0].setAxisValue(MotionEvent.AXIS_VSCROLL, -direction * 2f);
        MotionEvent wheel = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1, props, coords,
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_MOUSE, 0);
        webView.dispatchGenericMotionEvent(wheel);
        wheel.recycle();
    }

    private void tap() {
        View target = customView != null ? customView : webView;
        long now = SystemClock.uptimeMillis();
        MotionEvent press = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, cursorX, cursorY, 0);
        MotionEvent release = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, cursorX, cursorY, 0);
        press.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        release.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        target.dispatchTouchEvent(press);
        target.postDelayed(() -> {
            target.dispatchTouchEvent(release);
            press.recycle();
            release.recycle();
        }, 60);
    }

    // ---- Keys / back -------------------------------------------------------------

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            showMenu();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void showMenu() {
        new AlertDialog.Builder(this)
                .setItems(new CharSequence[]{
                        getString(R.string.menu_reload),
                        getString(R.string.menu_home),
                        getString(R.string.menu_exit)}, (dialog, which) -> {
                    if (which == 0) webView.reload();
                    else if (which == 1) webView.loadUrl(BuildConfig.APP_URL);
                    else finish();
                })
                .show();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (customView != null) {
            webView.getWebChromeClient().onHideCustomView();
            return;
        }
        if (webView.canGoBack()) {
            webView.goBack();
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - lastBackPress < 2000) {
            super.onBackPressed();
        } else {
            lastBackPress = now;
            Toast.makeText(this, R.string.press_back_again, Toast.LENGTH_SHORT).show();
        }
    }

    // ---- Lifecycle ---------------------------------------------------------------

    @SuppressWarnings("deprecation")
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_REQUEST && filePathCallback != null) {
            filePathCallback.onReceiveValue(
                    WebChromeClient.FileChooserParams.parseResult(resultCode, data));
            filePathCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        webView.saveState(outState);
    }

    @Override
    protected void onPause() {
        webView.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        webView.onResume();
    }

    @Override
    protected void onDestroy() {
        root.removeAllViews();
        webView.destroy();
        super.onDestroy();
    }
}
