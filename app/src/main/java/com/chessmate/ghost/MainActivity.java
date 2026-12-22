package com.chessmate.ghost;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import android.content.SharedPreferences;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends android.app.Activity {
    private static final String TAG = "ChessMateGhost";
    private static final String START_URL = "https://www.chess.com/play/online";
    private static final String USERSCRIPTS_URL =
            "https://raw.githubusercontent.com/Haloha277/Chessmate/main/userscripts.js";
    private static final String PREFS = "chessmate_userscripts";
    private static final String KEY_APPROVED_SCRIPT = "approved_script";
    private static final String KEY_APPROVED_HASH = "approved_hash";
    private static final int MAX_SCRIPT_BYTES = 512 * 1024;

    private WebView webView;
    private SharedPreferences preferences;
    private volatile String pendingScript;
    private volatile String pendingHash;
    private boolean injectedForCurrentDocument;

    @SuppressLint({"SetJavaScriptEnabled"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        preferences = getSharedPreferences(PREFS, MODE_PRIVATE);
        initializeWebView();
        checkForRemoteUpdate();
        webView.loadUrl(START_URL);
    }

    @SuppressLint({"SetJavaScriptEnabled"})
    private void initializeWebView() {
        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);

        // The app loads HTTPS websites only. Local-file access is unnecessary.
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setGeolocationEnabled(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            settings.setSafeBrowsingEnabled(true);
        }

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage message) {
                Log.d(TAG, message.message() + " -- " + message.sourceId()
                        + ":" + message.lineNumber());
                return true;
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                injectedForCurrentDocument = false;
                super.onPageStarted(view, url, favicon);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (isChessComUrl(url) && !injectedForCurrentDocument) {
                    injectedForCurrentDocument = true;
                    injectApprovedUserscript(view);
                }
            }
        });

        setContentView(webView);
    }

    private boolean isChessComUrl(String value) {
        if (value == null) return false;
        try {
            URL url = new URL(value);
            String host = url.getHost().toLowerCase(Locale.ROOT);
            return "https".equalsIgnoreCase(url.getProtocol())
                    && ("chess.com".equals(host) || host.endsWith(".chess.com"));
        } catch (Exception ignored) {
            return false;
        }
    }

    private void checkForRemoteUpdate() {
        Thread thread = new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                URL url = new URL(USERSCRIPTS_URL + "?cache=" + System.currentTimeMillis());
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(12000);
                connection.setReadTimeout(12000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("Cache-Control", "no-cache");
                connection.setRequestProperty("Accept", "text/plain");
                int status = connection.getResponseCode();
                if (status != HttpURLConnection.HTTP_OK) {
                    throw new IllegalStateException("GitHub returned HTTP " + status);
                }

                byte[] bytes;
                try (InputStream input = connection.getInputStream();
                     ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[8192];
                    int count;
                    int total = 0;
                    while ((count = input.read(buffer)) != -1) {
                        total += count;
                        if (total > MAX_SCRIPT_BYTES) {
                            throw new IllegalStateException("Userscript file exceeds 512 KB");
                        }
                        output.write(buffer, 0, count);
                    }
                    bytes = output.toByteArray();
                }

                String downloaded = new String(bytes, StandardCharsets.UTF_8);
                String hash = sha256(bytes);
                String approvedHash = preferences.getString(KEY_APPROVED_HASH, "");
                if (!hash.equals(approvedHash)) {
                    pendingScript = downloaded;
                    pendingHash = hash;
                    runOnUiThread(() -> showUpdateApprovalDialog(downloaded, hash));
                } else {
                    Log.d(TAG, "No userscript update found.");
                }
            } catch (Exception error) {
                Log.w(TAG, "Userscript update check failed; keeping approved local version.", error);
            } finally {
                if (connection != null) connection.disconnect();
            }
        }, "ChessMate-Update-Check");
        thread.setDaemon(true);
        thread.start();
    }

    private String sha256(byte[] input) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(input);
        StringBuilder result = new StringBuilder();
        for (byte value : hash) result.append(String.format(Locale.ROOT, "%02x", value));
        return result.toString();
    }

    private String extractVersion(String script) {
        Matcher matcher = Pattern.compile("(?m)^\\s*//\\s*@version\\s+([^\\r\\n]+)")
                .matcher(script);
        return matcher.find() ? matcher.group(1).trim() : "tidak ditentukan";
    }

    private void showUpdateApprovalDialog(String script, String hash) {
        if (isFinishing() || isDestroyed()) return;

        String version = extractVersion(script);
        TextView preview = new TextView(this);
        preview.setText("Versi: " + version + "\nSHA-256: " + hash
                + "\n\nPeriksa kode berikut sebelum menyetujuinya:\n\n" + script);
        preview.setTextIsSelectable(true);
        preview.setTextSize(12);
        preview.setPadding(36, 24, 36, 24);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(preview);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Userscript baru tersedia")
                .setMessage("File berhasil diunduh. Kode belum dijalankan. Tinjau isinya, lalu pilih Terapkan jika kamu mempercayainya.")
                .setView(scroll)
                .setPositiveButton("Terapkan", (d, which) -> applyPendingUpdate())
                .setNegativeButton("Nanti", (d, which) -> {
                    Toast.makeText(this, "Update ditunda. Versi yang disetujui tetap aktif.", Toast.LENGTH_SHORT).show();
                })
                .setCancelable(true)
                .create();
        dialog.show();
    }

    private void applyPendingUpdate() {
        String script = pendingScript;
        String hash = pendingHash;
        if (script == null || hash == null) {
            Toast.makeText(this, "Tidak ada update yang menunggu persetujuan.", Toast.LENGTH_SHORT).show();
            return;
        }

        boolean saved = preferences.edit()
                .putString(KEY_APPROVED_SCRIPT, script)
                .putString(KEY_APPROVED_HASH, hash)
                .commit();
        if (!saved) {
            Toast.makeText(this, "Gagal menyimpan userscript.", Toast.LENGTH_LONG).show();
            return;
        }

        pendingScript = null;
        pendingHash = null;
        Toast.makeText(this, "Userscript disetujui dan disimpan.", Toast.LENGTH_SHORT).show();

        if (webView != null) {
            webView.post(() -> {
                injectedForCurrentDocument = false;
                String currentUrl = webView.getUrl();
                if (isChessComUrl(currentUrl)) {
                    injectedForCurrentDocument = true;
                    injectApprovedUserscript(webView);
                }
            });
        }
    }

    private void injectApprovedUserscript(WebView view) {
        String script = preferences.getString(KEY_APPROVED_SCRIPT, "");
        if (script == null || script.trim().isEmpty()) return;

        // Execution is restricted to HTTPS Chess.com pages; no Android JS bridge is exposed.
        String wrapped = "(function(){try{\n" + script
                + "\n}catch(error){console.error('[ChessMate] Userscript error:',error);}})();";
        view.evaluateJavascript(wrapped, result ->
                Log.d(TAG, "Approved userscript evaluation completed."));
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
