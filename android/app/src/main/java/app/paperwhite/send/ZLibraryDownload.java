package app.paperwhite.send;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONObject;

final class ZLibraryDownload {
    interface Result {
        void finished(Uri attachment, String error);
    }

    private final CatalogView parent;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WebView view;

    ZLibraryDownload(CatalogView parent) { this.parent = parent; }

    void resolve(Uri page, Uri link, Result result) {
        close();
        if (!ZLibrarySearch.sameSite(page, link) || link.getPath() == null
            || !link.getPath().startsWith("/dl/")) {
            result.finished(null, "这条 Z-Library 结果没有可用的 EPUB 下载链接。");
            return;
        }
        WebView browser = new WebView(parent.getContext());
        view = browser;
        browser.setVisibility(View.INVISIBLE);
        browser.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        browser.getSettings().setJavaScriptEnabled(true);
        browser.getSettings().setDomStorageEnabled(true);
        browser.getSettings().setAllowFileAccess(false);
        browser.getSettings().setAllowContentAccess(false);
        browser.setWebViewClient(new WebViewClient() {
            private boolean requested;

            @Override public boolean shouldOverrideUrlLoading(WebView web, WebResourceRequest request) {
                if (!request.isForMainFrame()) return false;
                Uri next = request.getUrl();
                return !ZLibrarySearch.sameSite(page, next) && !(requested && isAttachmentHost(next));
            }

            @Override public void onPageFinished(WebView web, String address) {
                if (view == browser && !requested && ZLibrarySearch.sameSite(page, Uri.parse(address))) {
                    requested = true;
                    web.evaluateJavascript("location.assign(" + JSONObject.quote(link.toString()) + ")", null);
                }
            }

            @Override public void onReceivedHttpError(WebView web, WebResourceRequest request, WebResourceResponse response) {
                if (request.isForMainFrame()) finish(browser, result, null,
                    "Z-Library 下载请求被拒绝（HTTP " + response.getStatusCode() + "）。");
            }
        });
        browser.setDownloadListener((address, agent, disposition, mime, length) -> {
            Uri attachment = Uri.parse(address);
            if (!isAttachmentHost(attachment)) {
                finish(browser, result, null, "Z-Library 返回了无法确认的附件地址。");
            } else if (length > BookFiles.LIMIT) {
                finish(browser, result, null, "这本书超过 20 MB 附件上限。");
            } else {
                finish(browser, result, attachment, null);
            }
        });
        parent.addView(browser, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        browser.loadUrl(page.toString());
        handler.postDelayed(() -> finish(browser, result, null,
            "Z-Library 未返回 EPUB。请查看该版本在原站的下载状态。"), 27000);
    }

    private static boolean isAttachmentHost(Uri uri) {
        String host = uri.getHost();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null || host == null
            || (uri.getPort() != -1 && uri.getPort() != 443)) return false;
        host = host.toLowerCase(java.util.Locale.ROOT);
        return host.equals("cdl.ncdn.ec") || host.endsWith(".cdn-zlib.sk");
    }

    private void finish(WebView browser, Result result, Uri attachment, String error) {
        if (view != browser) return;
        close();
        result.finished(attachment, error);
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
