package com.tiktok.webapp;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Message;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ProgressBar;

public class MainActivity extends Activity {

    private static final String HOME_URL = "https://www.tiktok.com/";

    // 使用真实移动端 Chrome UA，避免被识别为 WebView 而受限或降级为桌面版
    private static final String MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";

    // 登录/授权页面改用桌面版 Chrome UA：不含 Android/Mobile/wv 特征，用于绕过 Google 对 WebView 的拦截
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    // 页面清理脚本：注入后自动移除 TikTok 网页自己弹出的“打开 TikTok”提示弹窗，
    // 并顺带隐藏“获取金币”“打开应用”等浮层。全程仅在客户端 DOM 上做移除，不改动网页结构。
    private static final String PAGE_CLEANER_JS =
            "(function(){" +
            "if(window.__ttShellClean){return;}window.__ttShellClean=true;" +
            "var MODAL_KEYS=['获得完整的应用体验','在应用中观看更多视频','打开 TikTok','Open TikTok','Open in app'];" +
            "var CHIP_KEYS=['获取金币','打开应用'];" +
            "function hit(el,keys){if(!el||!el.textContent){return false;}var t=el.textContent;" +
            "for(var i=0;i<keys.length;i++){if(t.indexOf(keys[i])!==-1){return true;}}return false;}" +
            "function removeModal(){var nodes=document.querySelectorAll('div,section,article,aside');" +
            "for(var i=0;i<nodes.length;i++){var el=nodes[i];" +
            "if(!hit(el,MODAL_KEYS)){continue;}" +
            "if(el.querySelectorAll('button,a').length>4){continue;}" +
            "var node=el,target=el;" +
            "for(var k=0;k<6&&node;k++){var st=window.getComputedStyle(node);" +
            "if(st&&(st.position==='fixed'||st.position==='absolute')&&node.offsetHeight>200){target=node;break;}node=node.parentElement;}" +
            "try{target.style.display='none';if(target.parentNode){target.parentNode.removeChild(target);}}catch(e){}return true;}" +
            "return false;}" +
            "function hideChips(){var all=document.querySelectorAll('div,span,a');" +
            "for(var i=0;i<all.length;i++){var el=all[i];" +
            "var t=(el.textContent||'').replace(/\\s+/g,'');" +
            "if(!t||t.length>12){continue;}" +
            "for(var j=0;j<CHIP_KEYS.length;j++){var kk=CHIP_KEYS[j].replace(/\\s+/g,'');" +
            "if(t.indexOf(kk)!==-1){try{el.style.display='none';}catch(e){}}}}}" +
            "function sweep(){try{removeModal();hideChips();}catch(e){}}" +
            "var pending=false;" +
            "function schedule(){if(pending){return;}pending=true;setTimeout(function(){pending=false;sweep();},200);}" +
            "function start(){sweep();" +
            "try{new MutationObserver(schedule).observe(document.documentElement,{childList:true,subtree:true});}catch(e){}" +
            "setInterval(sweep,1500);}" +
            "if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',start);}else{start();}" +
            "})();";

    private WebView webView;
    private ProgressBar progressBar;
    private FrameLayout rootView;
    private WebView popupWebView;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        rootView = new FrameLayout(this);
        rootView.setBackgroundColor(0xFF000000);

        webView = new WebView(this);
        rootView.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setVisibility(View.GONE);
        int barHeight = (int) (2 * getResources().getDisplayMetrics().density);
        rootView.addView(progressBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, barHeight));

        setContentView(rootView);

        configureWebView();
        enterImmersive();

        if (savedInstanceState == null) {
            webView.loadUrl(HOME_URL);
        } else {
            webView.restoreState(savedInstanceState);
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(true);
        settings.setUserAgentString(MOBILE_UA);

        webView.setBackgroundColor(0xFF000000);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setVerticalScrollBarEnabled(false);

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                syncUserAgent(view, request.getUrl().toString());
                return handleUrl(request.getUrl());
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                progressBar.setVisibility(View.VISIBLE);
                syncUserAgent(view, url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progressBar.setVisibility(View.GONE);
                // 登录/注册/授权类页面不注入清理脚本，避免误伤登录表单
                if (!isAuthPage(url)) {
                    injectPageCleaner();
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    showErrorPage();
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progressBar.setProgress(newProgress);
                progressBar.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                // 关键修复：window.open / target=_blank 必须用“独立的 WebView”承载。
                // 之前把弹窗复用到了主 WebView，会把登录弹窗强行塞进当前页面，导致流程错乱、自动跳转。
                WebView popup = createPopupWebView();
                popupWebView = popup;
                rootView.addView(popup, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                popup.requestFocus();
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(popup);
                resultMsg.sendToTarget();
                return true;
            }
        });
    }

    /**
     * 为 window.open / target=_blank 弹窗创建独立的 WebView。
     */
    @SuppressLint("SetJavaScriptEnabled")
    private WebView createPopupWebView() {
        WebView popup = new WebView(this);
        WebSettings s = popup.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(true);
        // 弹窗基本都用于登录/授权，默认用桌面版 UA（见 syncUserAgent 说明）
        s.setUserAgentString(DESKTOP_UA);
        popup.setBackgroundColor(0xFFFFFFFF);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(popup, true);

        popup.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                syncUserAgent(view, request.getUrl().toString());
                return handleUrl(request.getUrl());
            }
        });

        popup.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onCloseWindow(WebView window) {
                // 弹窗内部调用 window.close() 时（登录完成后常见），关闭并销毁该弹窗
                removePopup(window);
            }
        });
        return popup;
    }

    private void removePopup(WebView popup) {
        if (popup != null) {
            popupWebView = null;
            if (rootView != null) {
                rootView.removeView(popup);
            }
            popup.destroy();
        }
    }

    /**
     * 登录/授权相关页面改用桌面版 Chrome UA：Google 会拦截带 Android/WebView 特征的 UA，
     * 换成桌面 UA 是目前最可能绕过其检测、让谷歌登录在 App 内渲染的办法；
     * 普通页面仍用移动端 UA，保持竖屏沉浸式浏览。Cookie 共享，登录态可带回主页面。
     */
    private void syncUserAgent(WebView target, String url) {
        if (target == null) {
            return;
        }
        target.getSettings().setUserAgentString(isAuthPage(url) ? DESKTOP_UA : MOBILE_UA);
    }

    /**
     * 登录 / 注册 / 授权类页面不注入清理脚本，避免误伤登录表单。
     */
    private boolean isAuthPage(String url) {
        if (url == null) {
            return false;
        }
        String u = url.toLowerCase();
        return u.contains("/login") || u.contains("/signup") || u.contains("passport")
                || u.contains("/oauth") || u.contains("accounts.google")
                || u.contains("appleid.apple.com");
    }

    /**
     * 每次页面加载完成后注入清理脚本，移除 TikTok 网页自带的“打开 TikTok”弹窗。
     * 脚本内部有防重复标记，重复注入无副作用（SPA 客户端跳转时也不会重复挂监听）。
     */
    private void injectPageCleaner() {
        if (webView == null) {
            return;
        }
        webView.evaluateJavascript(PAGE_CLEANER_JS, null);
    }

    /**
     * http/https 一律在应用内打开；其余协议（tel:/mailto:/intent: 等）交给系统外部应用。
     */
    private boolean handleUrl(Uri uri) {
        String scheme = uri.getScheme();
        if (scheme == null) {
            return false;
        }
        if ("http".equals(scheme) || "https".equals(scheme)) {
            return false;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (ActivityNotFoundException ignored) {
            // 没有可处理该协议的应用，忽略
        }
        return true;
    }

    private void showErrorPage() {
        String html = "<!doctype html><html><head>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<style>html,body{height:100%;margin:0;background:#000;color:#fff;"
                + "font-family:system-ui,-apple-system,'PingFang SC',sans-serif;}"
                + ".box{height:100%;display:flex;flex-direction:column;align-items:center;"
                + "justify-content:center;gap:16px;}p{opacity:.7;font-size:14px;margin:0;}"
                + "button{padding:10px 24px;font-size:15px;color:#000;background:#fff;"
                + "border:0;border-radius:999px;}</style></head><body><div class='box'>"
                + "<p>页面加载失败，请检查网络后重试</p>"
                + "<button onclick=\"location.href='" + HOME_URL + "'\">重试</button>"
                + "</div></body></html>";
        webView.loadDataWithBaseURL(HOME_URL, html, "text/html", "UTF-8", null);
    }

    private void enterImmersive() {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.systemBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            window.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) {
            webView.saveState(outState);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            enterImmersive();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // 有登录弹窗时，返回键优先作用于弹窗
        if (popupWebView != null) {
            if (popupWebView.canGoBack()) {
                popupWebView.goBack();
            } else {
                removePopup(popupWebView);
            }
            return;
        }
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (popupWebView != null) {
            popupWebView.destroy();
            popupWebView = null;
        }
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
