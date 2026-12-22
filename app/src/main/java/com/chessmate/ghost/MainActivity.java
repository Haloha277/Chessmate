package com.chessmate.ghost;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.util.Log;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.activity.ComponentActivity;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

public class MainActivity extends android.app.Activity {
    private static final String TAG = "GhostWebView";
    private static final String START_URL = "https://www.chess.com/play/online";
    private WebView webView;

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            webView = new WebView(this);
            WebSettings settings = webView.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            settings.setDatabaseEnabled(true);
            settings.setAllowFileAccess(true);
            settings.setAllowContentAccess(true);
            settings.setAllowFileAccessFromFileURLs(true);
            settings.setAllowUniversalAccessFromFileURLs(true);
            settings.setMediaPlaybackRequiresUserGesture(false);
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
            settings.setUserAgentString(settings.getUserAgentString() + " Mobile");

            webView.setWebChromeClient(new WebChromeClient() {
                @Override
                public boolean onConsoleMessage(ConsoleMessage consoleMessage) {
                    Log.d(TAG, consoleMessage.message() + " -- " +
                            consoleMessage.sourceId() + ":" + consoleMessage.lineNumber());
                    return true;
                }
            });

            webView.setWebViewClient(new WebViewClient() {
                @Override
                public void onPageFinished(WebView view, String url) {
                    super.onPageFinished(view, url);
                    try {
                        if (url != null && url.contains("chess.com")) {
                            injectGhostScript(view);
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Failed after page load", e);
                    }
                }
            });

            setContentView(webView);
            webView.loadUrl(START_URL);
        } catch (Exception e) {
            Log.e(TAG, "Failed to initialize WebView", e);
        }
    }

    private void injectGhostScript(WebView view) {
        try {
            StringBuilder scriptBuilder = new StringBuilder();
            try (InputStream inputStream = getAssets().open("ghost.js");
                 BufferedReader reader = new BufferedReader(
                         new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    scriptBuilder.append(line).append('\n');
                }
            }

            String script = scriptBuilder.toString();
            String polyfill = "(function(){"
                    + "if(typeof window.GM_xmlhttpRequest!=='function'){"
                    + "window.GM_xmlhttpRequest=function(opts){"
                    + "opts=opts||{};"
                    + "var method=opts.method||'GET';"
                    + "var headers=opts.headers||{};"
                    + "var init={method:method,headers:headers};"
                    + "if(opts.data!==undefined&&opts.data!==null){init.body=opts.data;}"
                    + "fetch(opts.url,init).then(async function(response){"
                    + "var responseText=await response.text();"
                    + "if(typeof opts.onload==='function'){opts.onload({"
                    + "status:response.status,statusText:response.statusText,"
                    + "responseText:responseText,response:responseText,"
                    + "finalUrl:response.url,readyState:4"
                    + "});}"
                    + "}).catch(function(error){"
                    + "if(typeof opts.onerror==='function'){opts.onerror(error);}"
                    + "});"
                    + "};"
                    + "}"
                    + "})();\n";

            view.evaluateJavascript(polyfill + script, null);
        } catch (Exception e) {
            Log.e(TAG, "Failed to inject ghost.js", e);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        try {
            if (webView != null && webView.canGoBack()) {
                webView.goBack();
            } else {
                super.onBackPressed();
            }
        } catch (Exception e) {
            Log.e(TAG, "Back navigation failed", e);
            super.onBackPressed();
        }
    }
}
