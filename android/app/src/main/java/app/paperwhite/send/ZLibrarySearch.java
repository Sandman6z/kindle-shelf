package app.paperwhite.send;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebResourceError;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;

final class ZLibrarySearch {
    interface Result {
        void finished(JSONArray books, boolean available);
    }

    private final CatalogView parent;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WebView view;
    private String readySite;

    ZLibrarySearch(CatalogView parent) { this.parent = parent; }

    static Uri searchPage(String site, String query) {
        Uri origin = Uri.parse(site);
        return origin.buildUpon().path("/s").appendPath(query).clearQuery().fragment(null).build();
    }

    static boolean sameSite(Uri left, Uri right) {
        int lp = left.getPort() == -1 ? 443 : left.getPort();
        int rp = right.getPort() == -1 ? 443 : right.getPort();
        return "https".equals(right.getScheme()) && right.getHost() != null
            && right.getHost().equalsIgnoreCase(left.getHost()) && lp == rp && right.getUserInfo() == null;
    }

    void search(String site, String query, Result result) {
        close();
        final String script;
        try (InputStream input = parent.getContext().getAssets().open("read-zlibrary-results.js");
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            for (int count; (count = input.read(buffer)) != -1;) bytes.write(buffer, 0, count);
            script = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            result.finished(new JSONArray(), false);
            return;
        }
        Uri url = searchPage(site, query);
        WebView browser = new WebView(parent.getContext());
        view = browser;
        boolean warm = site.equals(readySite);
        browser.setVisibility(View.INVISIBLE);
        browser.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        browser.getSettings().setJavaScriptEnabled(true);
        browser.getSettings().setDomStorageEnabled(true);
        browser.getSettings().setAllowFileAccess(false);
        browser.getSettings().setAllowContentAccess(false);
        browser.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView web, WebResourceRequest request) {
                return request.isForMainFrame() && !sameSite(url, request.getUrl());
            }
            @Override public void onReceivedHttpError(WebView web, WebResourceRequest request, WebResourceResponse response) {
                if (request.isForMainFrame()) android.util.Log.i("ZCatalog", "Main HTTP status " + response.getStatusCode());
            }
            @Override public void onReceivedError(WebView web, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) android.util.Log.i("ZCatalog", "Main load error " + error.getErrorCode());
            }
            @Override public void onPageFinished(WebView web, String address) {
                if (view != browser || !sameSite(url, Uri.parse(address))) return;
                String path = Uri.parse(address).getPath();
                if (!site.equals(readySite) && path != null && !path.startsWith("/s/")) {
                    readySite = site;
                    browser.loadUrl(url.toString());
                }
            }
        });
        parent.addView(browser, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        browser.loadUrl(warm ? url.toString() : site);
        handler.postDelayed(() -> collect(browser, url, script, result, 0), 1500);
        handler.postDelayed(() -> {
            if (view == browser) finish(browser, result, new JSONArray(), false);
        }, 26000);
    }

    private void collect(WebView browser, Uri origin, String script, Result result, int tries) {
        if (view != browser) return;
        String current = browser.getUrl();
        Uri address = current == null ? null : Uri.parse(current);
        if (address != null && sameSite(origin, address) && address.getPath() != null
            && address.getPath().startsWith("/s/")) {
            browser.evaluateJavascript(script, raw -> {
                if (view != browser) return;
                try {
                    JSONObject response = new JSONObject(raw);
                    JSONArray books = response.optJSONArray("books");
                    JSONArray entries = new JSONArray();
                    if (books != null) {
                        for (int i = 0; i < books.length(); i++) {
                            JSONObject item = books.getJSONObject(i);
                            Uri page = Uri.parse(item.getString("page"));
                            if (sameSite(origin, page) && page.getPath().startsWith("/book/")) {
                                item.put("source", "zlibrary");
                                entries.put(item);
                            }
                        }
                    }
                    if (entries.length() > 0 || response.optBoolean("empty")) {
                        finish(browser, result, entries, true);
                        return;
                    }
                } catch (Exception ignored) {
                    // Wait for the site's rendered search results.
                }
                retry(browser, origin, script, result, tries);
            });
        } else {
            retry(browser, origin, script, result, tries);
        }
    }

    private void retry(WebView browser, Uri origin, String script, Result result, int tries) {
        if (tries >= 20) finish(browser, result, new JSONArray(), false);
        else handler.postDelayed(() -> collect(browser, origin, script, result, tries + 1), 1100);
    }

    private void finish(WebView browser, Result result, JSONArray books, boolean available) {
        if (view != browser) return;
        close();
        result.finished(books, available);
    }

    void close() {
        handler.removeCallbacksAndMessages(null);
        if (view == null) return;
        WebView browser = view;
        view = null;
        browser.stopLoading();
        parent.removeView(browser);
        browser.destroy();
    }
}
