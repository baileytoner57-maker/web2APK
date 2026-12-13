package io.github.web2apk;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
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

    // ---- Spatial navigation (TV) -------------------------------------------------

    private static final String NAV_JS = "(function(dir){ var S='a[href],button,input:not([type=hidden]),select,textarea,summary,video,[tabindex]:not([tabindex=\"-1\"]),[onclick],[role=button],[role=link],[role=tab],[role=menuitem]'; var W=innerWidth,H=innerHeight; var list=[].slice.call(document.querySelectorAll('body *')).filter(function(e){ var c=getComputedStyle(e); var hit=e.matches(S)||(c.cursor==='pointer'&&getComputedStyle(e.parentElement).cursor!=='pointer'); if(!hit||e.disabled||c.visibility==='hidden'||c.pointerEvents==='none')return false; var r=e.getBoundingClientRect(); if(r.width<2||r.height<2||r.right<=0||r.left>=W)return false; var x=r.left+r.width/2,y=r.top+r.height/2; if(y>=0&&y<H){var t=document.elementFromPoint(x,y);if(t&&t!==e&&!e.contains(t)&&!t.contains(e))return false;} return true; }); var cur=window.__navEl; if(cur&&(list.indexOf(cur)<0||cur.getBoundingClientRect().bottom<=0||cur.getBoundingClientRect().top>=H))cur=null; function mark(e){ var o=window.__navEl; if(o){o.style.outline=o.__outline||'';o.style.outlineOffset=o.__offset||'';} e.__outline=e.style.outline;e.__offset=e.style.outlineOffset; e.style.outline='4px solid #4da3ff';e.style.outlineOffset='2px'; window.__navEl=e; e.scrollIntoView({block:'nearest',inline:'nearest'}); } if(dir==='ok'){ if(!cur)return null; var b=cur.getBoundingClientRect(); return [(b.left+b.width/2)/W,(b.top+b.height/2)/H]; } var best=null,score=1e9; if(!cur){ list.forEach(function(e){var r=e.getBoundingClientRect(); if(r.bottom<=0||r.top>=H)return; var s=r.top*10+r.left;if(s<score){score=s;best=e;}}); }else{ var a=cur.getBoundingClientRect(); var v=dir==='up'||dir==='down', back=dir==='up'||dir==='left'; list.forEach(function(e){if(e===cur)return;var r=e.getBoundingClientRect(); var am=v?(a.top+a.bottom)/2:(a.left+a.right)/2, bm=v?(r.top+r.bottom)/2:(r.left+r.right)/2; if(back?bm>=am-1:bm<=am+1)return; var gap=Math.max(0,back?(v?a.top-r.bottom:a.left-r.right):(v?r.top-a.bottom:r.left-a.right)); var side=v?Math.max(0,r.left-a.right,a.left-r.right):Math.max(0,r.top-a.bottom,a.top-r.bottom); var off=Math.abs(v?(r.left+r.right-a.left-a.right)/2:(r.top+r.bottom-a.top-a.bottom)/2); var s=gap+side*3+off*0.3; if(s<score){score=s;best=e;}}); } var far=best&&(best.getBoundingClientRect().top>H*1.3||best.getBoundingClientRect().bottom<-H*0.3); if(best&&!far)mark(best); else if(dir==='up')scrollBy(0,-H*0.4); else if(dir==='down')scrollBy(0,H*0.4); return null; })";

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (!BuildConfig.IS_TV || customView != null) return super.dispatchKeyEvent(event);
        String dir;
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_UP: dir = "up"; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: dir = "down"; break;
            case KeyEvent.KEYCODE_DPAD_LEFT: dir = "left"; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: dir = "right"; break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER: dir = "ok"; break;
            default: return super.dispatchKeyEvent(event);
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN
                && !(dir.equals("ok") && event.getRepeatCount() > 0)) {
            webView.evaluateJavascript(NAV_JS + "('" + dir + "')", this::tapAt);
        }
        return true;
    }

    /** Taps the highlighted item. The result is "[x,y]" as fractions of the screen, or "null". */
    private void tapAt(String result) {
        if (result == null || !result.startsWith("[")) return;
        String[] p = result.substring(1, result.length() - 1).split(",");
        float x = Float.parseFloat(p[0]) * webView.getWidth();
        float y = Float.parseFloat(p[1]) * webView.getHeight();
        long now = SystemClock.uptimeMillis();
        MotionEvent press = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent release = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, x, y, 0);
        press.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        release.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        webView.dispatchTouchEvent(press);
        webView.postDelayed(() -> {
            webView.dispatchTouchEvent(release);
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
