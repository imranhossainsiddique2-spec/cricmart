package com.cricmart.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebViewAssetLoader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class MainActivity extends Activity {
    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private ServerSocket srv;
    private volatile String pageHtml = "<html><body>Open Cric Mart on the scorer phone.</body></html>";
    private volatile String barHtml = "";
    private volatile String stateJson = "{\"m\":0}";
    private final Map<String, List<String>> box = new ConcurrentHashMap<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        setContentView(web);

        if (Build.VERSION.SDK_INT >= 23) {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, 10);
            }
        }

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return loader.shouldInterceptRequest(r.getUrl());
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest r) {
                runOnUiThread(() -> r.grant(r.getResources()));
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try {
                    startActivityForResult(p.createIntent(), 1);
                } catch (Exception e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }
        });

        web.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void land(final boolean on) {
                runOnUiThread(() -> {
                    setRequestedOrientation(on ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                    int f = on ? (View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE) : 0;
                    getWindow().getDecorView().setSystemUiVisibility(f);
                });
            }

            @JavascriptInterface
            public void wifi() {
                try {
                    ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
                    for (Network n : cm.getAllNetworks()) {
                        NetworkCapabilities c = cm.getNetworkCapabilities(n);
                        if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                            cm.bindProcessToNetwork(n);
                            return;
                        }
                    }
                } catch (Exception e) {
                }
            }

            @JavascriptInterface
            public void req(final int id, final String method, final String url, final String body) {
                new Thread(() -> {
                    String res;
                    try {
                        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                        c.setRequestMethod(method);
                        c.setConnectTimeout(5000);
                        c.setReadTimeout(8000);
                        if ("POST".equals(method)) {
                            c.setDoOutput(true);
                            byte[] bb = body.getBytes(StandardCharsets.UTF_8);
                            c.setFixedLengthStreamingMode(bb.length);
                            c.getOutputStream().write(bb);
                        }
                        BufferedReader rd = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                        StringBuilder sb = new StringBuilder();
                        String ln;
                        while ((ln = rd.readLine()) != null) sb.append(ln);
                        res = sb.toString();
                    } catch (Exception e) {
                        res = "ERR:" + e.getMessage();
                    }
                    final String out = JSONObject.quote(res);
                    runOnUiThread(() -> web.evaluateJavascript("window.__r(" + id + "," + out + ")", null));
                }).start();
            }

            @JavascriptInterface
            public void ov(String h) {
                barHtml = h == null ? "" : h;
            }

            @JavascriptInterface
            public void ovPage(String h) {
                if (h != null && !h.isEmpty()) pageHtml = h;
            }

            @JavascriptInterface
            public void state(String j) {
                stateJson = j == null ? "{\"m\":0}" : j;
            }

            @JavascriptInterface
            public void startServer() {
                startSrv();
            }

            @JavascriptInterface
            public String ip() {
                StringBuilder sb = new StringBuilder();
                try {
                    for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                        if (!n.isUp() || n.isLoopback()) continue;
                        for (InetAddress a : Collections.list(n.getInetAddresses())) {
                            if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                                if (sb.length() > 0) sb.append(", ");
                                sb.append(a.getHostAddress());
                            }
                        }
                    }
                } catch (Exception e) {
                }
                return sb.toString();
            }
        }, "Droid");

        web.loadUrl("https://appassets.androidplatform.net/assets/index.html");
    }

    private synchronized void startSrv() {
        if (srv != null) return;
        new Thread(() -> {
            try {
                srv = new ServerSocket(8765);
                while (true) {
                    final Socket c = srv.accept();
                    new Thread(() -> handle(c)).start();
                }
            } catch (Exception e) {
                srv = null;
            }
        }).start();
    }

    private void handle(Socket c) {
        try {
            c.setSoTimeout(5000);
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
            String line = r.readLine();
            if (line == null) { c.close(); return; }
            String[] p = line.split(" ");
            String method = p[0];
            String path = p.length > 1 ? p[1] : "/";
            int len = 0;
            String h;
            while ((h = r.readLine()) != null && !h.isEmpty()) {
                if (h.toLowerCase().startsWith("content-length:")) len = Integer.parseInt(h.substring(15).trim());
            }
            char[] buf = new char[len];
            int got = 0;
            while (got < len) {
                int n = r.read(buf, got, len - got);
                if (n < 0) break;
                got += n;
            }
            String body = new String(buf, 0, got);
            String out = "[]";
            int code = 200;
            String ct = "application/json; charset=utf-8";
            if ("OPTIONS".equals(method)) {
                code = 204;
                out = "";
            } else if (path.startsWith("/overlay")) {
                out = pageHtml;
                ct = "text/html; charset=utf-8";
            } else if (path.startsWith("/state")) {
                out = stateJson;
            } else if (path.startsWith("/ov")) {
                out = barHtml;
                ct = "text/html; charset=utf-8";
            } else if (path.startsWith("/m/")) {
                String key = path.substring(3);
                if ("POST".equals(method)) {
                    box.computeIfAbsent(key, k -> Collections.synchronizedList(new ArrayList<String>())).add(body);
                } else {
                    List<String> l = box.get(key);
                    JSONArray a = new JSONArray();
                    if (l != null) {
                        synchronized (l) {
                            for (String s : l) a.put(s);
                            l.clear();
                        }
                    }
                    out = a.toString();
                }
            } else {
                code = 404;
            }
            byte[] bytes = out.getBytes(StandardCharsets.UTF_8);
            String head = "HTTP/1.1 " + code + (code == 204 ? " No Content" : code == 404 ? " Not Found" : " OK")
                    + "\r\nAccess-Control-Allow-Origin: *\r\nAccess-Control-Allow-Headers: *"
                    + "\r\nAccess-Control-Allow-Methods: GET, POST, OPTIONS\r\nAccess-Control-Allow-Private-Network: true"
                    + "\r\nContent-Type: " + ct + "\r\nCache-Control: no-store\r\nContent-Length: " + bytes.length
                    + "\r\nConnection: close\r\n\r\n";
            OutputStream o = c.getOutputStream();
            o.write(head.getBytes(StandardCharsets.UTF_8));
            o.write(bytes);
            o.flush();
            c.close();
        } catch (Exception e) {
            try { c.close(); } catch (Exception x) { }
        }
    }

    @Override
    protected void onActivityResult(int rc, int res, Intent d) {
        if (rc == 1 && fileCb != null) {
            fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, d));
            fileCb = null;
        }
        super.onActivityResult(rc, res, d);
    }
}
