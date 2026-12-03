package app.paperwhite.send;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;
import javax.mail.AuthenticationFailedException;

final class CatalogView extends LinearLayout {
    static final String DEFAULT_RELAY = "http://localhost:8765";
    private static final int PAPER = 0xfff5f0e6;
    private static final int CARD = 0xfffffbf2;
    private static final int INK = 0xff17372d;
    private static final int QUIET = 0xff51665b;
    private static final int LINE = 0xffdddcd0;
    private final MainActivity activity;
    private final SharedPreferences settings;
    private final SharedPreferences delivery;
    private final ExecutorService requests = Executors.newFixedThreadPool(2);
    private final ExecutorService covers = Executors.newFixedThreadPool(3);
    private final LruCache<String, Bitmap> coverCache = new LruCache<>(32);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final EditText query;
    private final LinearLayout results;
    private final LinearLayout filters;
    private final HorizontalScrollView filterBar;
    private final TextView status;
    private final ProgressBar progress;
    private volatile int generation;
    private final List<Button> sendActions = new ArrayList<>();
    private String activeDelivery;
    private JSONArray books;
    private String filter = "";
    private String sourceWarning = "";
    private final ZLibrarySearch zlibrary;
    private final ZLibraryDownload zDownload;
    private File queuedEpub;
    private String queuedEdition;
    private JSONArray zBooks;
    private String activeQuery = "";
    private boolean zPending;
    private boolean zAvailable;
    private boolean relayPending;

    CatalogView(MainActivity context, SharedPreferences settings, SharedPreferences delivery) {
        super(context);
        this.activity = context;
        this.settings = settings;
        this.delivery = delivery;
        zlibrary = new ZLibrarySearch(this);
        zDownload = new ZLibraryDownload(this);
        setOrientation(VERTICAL);
        setPadding(dp(18), dp(8), dp(18), dp(16));

        LinearLayout hero = column();
        hero.setPadding(dp(19), dp(18), dp(19), dp(17));
        hero.setBackground(surface(INK, 24, 0));
        TextView title = text("找一本书", 29, CARD);
        title.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        hero.addView(title);
        TextView sources = text("Z-Library  ·  Standard Ebooks  ·  古腾堡", 13, 0xffc9d8c9);
        sources.setPadding(0, dp(3), 0, dp(12));
        hero.addView(sources);
        LinearLayout search = new LinearLayout(activity);
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setPadding(dp(12), 0, dp(5), 0);
        search.setBackground(surface(CARD, 14, 0));
        query = new EditText(activity);
        query.setTextColor(INK);
        query.setHintTextColor(QUIET);
        query.setHint("书名或作者");
        query.setSingleLine();
        query.setTextSize(16);
        query.setInputType(InputType.TYPE_CLASS_TEXT);
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        query.setBackground(null);
        query.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            search();
            return true;
        });
        search.addView(query, new LayoutParams(0, dp(52), 1));
        TextView go = action("搜索", this::search);
        search.addView(go, new LayoutParams(dp(65), dp(40)));
        hero.addView(search);
        addView(hero);

        status = text("搜索书名或作者，比较不同书源的版本。", 14, QUIET);
        status.setPadding(dp(3), dp(12), dp(3), dp(8));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addView(status);
        progress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminateTintList(ColorStateList.valueOf(0xff357b61));
        progress.setIndeterminate(true);
        progress.setVisibility(GONE);
        addView(progress, new LayoutParams(-1, dp(3)));
        filters = new LinearLayout(activity);
        filterBar = new HorizontalScrollView(activity);
        filterBar.setHorizontalScrollBarEnabled(false);
        filterBar.addView(filters);
        filterBar.setVisibility(GONE);
        addView(filterBar);
        results = column();
        addView(results);
    }

    void search(String text) {
        query.setText(text);
        search();
    }

    private void search() {
        String value = query.getText().toString().trim();
        if (value.isEmpty() || value.length() > 100) {
            query.setError("请输入 1–100 个字符");
            return;
        }
        InputMethodManager keyboard = activity.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(query.getWindowToken(), 0);
        query.clearFocus();
        results.removeAllViews();
        sendActions.clear();
        filterBar.setVisibility(GONE);
        activeQuery = value;
        books = null;
        zBooks = null;
        zPending = true;
        zAvailable = false;
        relayPending = true;
        filter = "";
        sourceWarning = "";
        int token = ++generation;
        status.setText("正在搜索三个书源…");
        progress.setVisibility(VISIBLE);
        zlibrary.search(activity.site(), value, (entries, available) -> {
            if (generation != token) return;
            zPending = false;
            zAvailable = available;
            zBooks = entries;
            renderResults();
        });
        String endpoint = settings.getString("relay", DEFAULT_RELAY);
        String key = settings.getString("relayKey", "");
        requests.execute(() -> {
            try {
                String encoded = URLEncoder.encode(value, "UTF-8");
                JSONObject response = request(endpoint, key, "/search?q=" + encoded, null);
                updateUi(() -> {
                    if (generation == token) showResults(response);
                });
            } catch (Exception error) {
                updateUi(() -> {
                    if (generation != token) return;
                    relayPending = false;
                    sourceWarning = " · 公版书源后台暂不可用";
                    renderResults();
                });
            }
        });
    }

    private void showResults(JSONObject response) {
        relayPending = false;
        books = response.optJSONArray("books");
        JSONArray unavailable = response.optJSONArray("unavailable");
        sourceWarning = unavailable != null && unavailable.length() > 0 ? " · 部分书源暂不可用" : "";
        renderResults();
    }

    private void renderResults() {
        filters.removeAllViews();
        addFilter("全部", "");
        addFilter("Z-Library", "zlibrary");
        addFilter("Standard", "standard");
        addFilter("古腾堡", "gutenberg");
        results.removeAllViews();
        sendActions.clear();
        int count = 0;
        for (int i = 0; zBooks != null && i < zBooks.length(); i++) {
            JSONObject book = zBooks.optJSONObject(i);
            if (book != null && (filter.isEmpty() || "zlibrary".equals(filter))) {
                addBook(book);
                count++;
            }
        }
        for (int i = 0; books != null && i < books.length(); i++) {
            JSONObject book = books.optJSONObject(i);
            if (book != null && (filter.isEmpty() || filter.equals(book.optString("source")))) {
                addBook(book);
                count++;
            }
        }
        boolean loading = zPending || relayPending;
        filterBar.setVisibility(count > 0 || !loading ? VISIBLE : GONE);
        progress.setVisibility(loading ? VISIBLE : GONE);
        String total = count > 0 ? count + " 个版本" : loading ? "正在找书…" :
            zAvailable ? "没找到符合条件的书目。" : "其他书源没有匹配的书目。";
        if (zPending) total += " · 正在查 Z-Library";
        else if (!zAvailable) total += " · 未能读取 Z-Library";
        status.setText(total + sourceWarning);
        if (!zPending && (!zAvailable || zBooks == null || zBooks.length() == 0)
            && (filter.isEmpty() || "zlibrary".equals(filter))) {
            TextView external = action("在 Z-Library 搜索同一书名 ↗", () ->
                activity.openBrowser(ZLibrarySearch.searchPage(activity.site(), activeQuery)));
            LayoutParams size = new LayoutParams(-1, dp(48));
            size.topMargin = dp(5);
            results.addView(external, size);
        }
    }

    private void addFilter(String label, String source) {
        boolean selected = filter.equals(source);
        TextView control = text(label, 13, selected ? CARD : INK);
        control.setGravity(Gravity.CENTER);
        control.setPadding(dp(11), 0, dp(11), 0);
        control.setBackground(new RippleDrawable(ColorStateList.valueOf(0x220b4535),
            surface(selected ? INK : CARD, 18, selected ? 0 : LINE), null));
        control.setOnClickListener(view -> {
            filter = source;
            renderResults();
        });
        control.setFocusable(true);
        control.setSelected(selected);
        LayoutParams size = new LayoutParams(-2, dp(38));
        size.setMargins(0, dp(2), dp(6), dp(11));
        filters.addView(control, size);
    }

    private String source(JSONObject book) {
        if (isZlibrary(book)) return "Z-Library";
        return "standard".equals(book.optString("source")) ? "Standard Ebooks" : "Project Gutenberg";
    }

    private boolean isZlibrary(JSONObject book) { return "zlibrary".equals(book.optString("source")); }

    private void openBookPage(JSONObject book) {
        Uri page = Uri.parse(book.optString("page"));
        if (ZLibrarySearch.sameSite(Uri.parse(activity.site()), page)) activity.openBrowser(page);
    }

    private static String editionKey(JSONObject book) {
        return book.optString("source") + "/" + book.optString("id");
    }

    private void addBook(JSONObject book) {
        LinearLayout card = new LinearLayout(activity);
        card.setPadding(dp(12), dp(12), dp(15), dp(12));
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(new RippleDrawable(ColorStateList.valueOf(0x170b4535),
            surface(CARD, 17, LINE), null));
        card.setOnClickListener(view -> {
            if (isZlibrary(book)) openBookPage(book);
            else confirm(book);
        });
        card.setFocusable(true);
        card.addView(cover(book, 63, 94));
        LinearLayout summary = column();
        LayoutParams summarySize = new LayoutParams(0, -2, 1);
        summarySize.leftMargin = dp(13);
        card.addView(summary, summarySize);
        TextView title = text(book.optString("title"), 20, INK);
        title.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        title.setMaxLines(3);
        title.setEllipsize(TextUtils.TruncateAt.END);
        summary.addView(title);
        String author = book.optString("author");
        if (!author.isEmpty()) {
            TextView by = text(author, 14, QUIET);
            by.setPadding(0, dp(3), 0, 0);
            by.setMaxLines(2);
            by.setEllipsize(TextUtils.TruncateAt.END);
            summary.addView(by);
        }
        if (isZlibrary(book)) {
            String publisher = book.optString("publisher");
            String year = book.optString("year");
            if (!publisher.isEmpty() || !year.isEmpty()) {
                TextView edition = text(publisher + (publisher.isEmpty() || year.isEmpty() ? "" : "  ·  ") + year, 12, QUIET);
                edition.setMaxLines(1);
                edition.setEllipsize(TextUtils.TruncateAt.END);
                summary.addView(edition);
            }
        }
        String format = book.optString("format").trim().toUpperCase(java.util.Locale.ROOT);
        if (format.length() > 16) format = "";
        TextView label = text(source(book) + (format.isEmpty() ? "" : "  ·  " + format), 12, QUIET);
        label.setPadding(0, dp(8), 0, 0);
        summary.addView(label);
        Button shortcut = quickAction(book);
        LayoutParams shortcutSize = new LayoutParams(dp(78), dp(48));
        shortcutSize.leftMargin = dp(8);
        shortcutSize.gravity = Gravity.CENTER_VERTICAL;
        card.addView(shortcut, shortcutSize);
        LayoutParams params = new LayoutParams(-1, -2);
        params.bottomMargin = dp(8);
        results.addView(card, params);
    }

    private Button quickAction(JSONObject book) {
        Button button = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        button.setAllCaps(false);
        button.setTextSize(13);
        button.setSingleLine(true);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(3), 0, dp(3), 0);
        boolean browserOnly = isZlibrary(book) && book.optString("download").isEmpty();
        button.setTextColor(browserOnly ? INK : CARD);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(browserOnly ? 0x260b4535 : 0x55ffffff),
            surface(browserOnly ? PAPER : INK, 11, browserOnly ? LINE : 0), null));
        button.setContentDescription((browserOnly ? "打开原站，" : "发送到 Kindle，") + book.optString("title"));
        if (browserOnly) {
            button.setText("原站 ↗");
            button.setOnClickListener(view -> openBookPage(book));
        } else {
            button.setTag(editionKey(book));
            button.setOnClickListener(view -> sendFromResult(book));
            sendActions.add(button);
            updateSendAction(button);
        }
        return button;
    }

    private void updateSendAction(Button button) {
        boolean selected = button.getTag().equals(activeDelivery);
        button.setText(selected ? "发送中…" : "发送");
        boolean available = !activity.isTransferBusy();
        button.setEnabled(available);
        button.setAlpha(available || selected ? 1f : 0.55f);
    }

    void refreshSendActions() { sendActions.forEach(this::updateSendAction); }

    private void sendFromResult(JSONObject book) {
        if (activity.isTransferBusy()) return;
        String recipient = delivery.getString("kindle", "").trim();
        if (MailSettings.validKindle(recipient)) send(book, recipient);
        else confirm(book);
    }

    private void confirm(JSONObject book) {
        String email = delivery.getString("kindle", "");
        boolean knownRecipient = MailSettings.validKindle(email);
        LinearLayout detail = column();
        detail.setPadding(dp(20), dp(5), dp(20), dp(12));
        String label = book.optString("author");
        LinearLayout edition = new LinearLayout(activity);
        edition.setGravity(Gravity.CENTER_VERTICAL);
        edition.addView(cover(book, 58, 86));
        LinearLayout editionText = column();
        LayoutParams editionSize = new LayoutParams(0, -2, 1);
        editionSize.leftMargin = dp(12);
        edition.addView(editionText, editionSize);
        if (!label.isEmpty()) editionText.addView(text(label, 16, INK));
        TextView format = text(source(book) + "  ·  EPUB", 14, QUIET);
        format.setPadding(0, dp(5), 0, 0);
        editionText.addView(format);
        detail.addView(edition);
        TextView description = text("正在读取版本简介…", 14, QUIET);
        description.setPadding(0, dp(12), 0, dp(12));
        detail.addView(description);
        if (knownRecipient) detail.addView(text("发送至 " + email, 13, QUIET));
        else detail.addView(text("Kindle 收件邮箱", 13, QUIET));
        EditText address = new EditText(activity);
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        address.setHint("你的 @kindle.com 地址");
        address.setText(email);
        address.setTextColor(INK);
        if (!knownRecipient) detail.addView(address);
        detail.setFocusableInTouchMode(true);
        detail.requestFocus();
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(detail);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(book.optString("title"))
            .setView(scroll).setNegativeButton("取消", null)
            .setPositiveButton("发送到 Kindle", null).create();
        dialog.setOnShowListener(window -> {
            Button submit = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            submit.setEnabled(!activity.isTransferBusy());
            submit.setOnClickListener(view -> {
                String recipient = address.getText().toString().trim();
                if (!MailSettings.validKindle(recipient)) {
                    address.setError("请输入有效的 @kindle.com 地址");
                    return;
                }
                delivery.edit().putString("kindle", recipient).apply();
                dialog.dismiss();
                send(book, recipient);
            });
        });
        dialog.show();
        if (isZlibrary(book)) {
            description.setVisibility(GONE);
            return;
        }
        String endpoint = settings.getString("relay", DEFAULT_RELAY);
        String key = settings.getString("relayKey", "");
        requests.execute(() -> {
            String summary = "";
            try {
                JSONObject data = request(endpoint, key, "/details" + identity(book), null);
                summary = data.optString("description");
                String language = data.optString("language");
                if (!language.isEmpty()) {
                    String display = new java.util.Locale(language).getDisplayLanguage(java.util.Locale.SIMPLIFIED_CHINESE);
                    summary = "语言 · " + display + (summary.isEmpty() ? "" : "\n\n" + summary);
                }
            } catch (Exception ignored) {
                // Catalog metadata remains usable if an edition has no extra details.
            }
            String available = summary;
            updateUi(() -> {
                if (!dialog.isShowing()) return;
                if (available.isEmpty()) description.setVisibility(GONE);
                else description.setText(available);
            });
        });
    }

    private FrameLayout cover(JSONObject book, int width, int height) {
        FrameLayout holder = new FrameLayout(activity);
        holder.setLayoutParams(new LayoutParams(dp(width), dp(height)));
        holder.setBackground(surface(PAPER, 7, LINE));
        holder.setClipToOutline(true);
        TextView fallback = text("EPUB", 12, QUIET);
        fallback.setGravity(Gravity.CENTER);
        holder.addView(fallback, new FrameLayout.LayoutParams(-1, -1));
        ImageView artwork = new ImageView(activity);
        artwork.setScaleType(ImageView.ScaleType.FIT_CENTER);
        artwork.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        holder.addView(artwork, new FrameLayout.LayoutParams(-1, -1));
        String endpoint = settings.getString("relay", DEFAULT_RELAY);
        String key = settings.getString("relayKey", "");
        String imageUrl = "";
        if (isZlibrary(book)) {
            String image = book.optString("cover");
            Uri coverUrl = Uri.parse(image);
            if (image.startsWith("/") && !image.startsWith("//")) {
                Uri page = Uri.parse(book.optString("page"));
                coverUrl = page.buildUpon().encodedPath(image).clearQuery().fragment(null).build();
            }
            String host = coverUrl.getHost();
            if ("https".equals(coverUrl.getScheme()) && coverUrl.getUserInfo() == null
                && host != null && (ZLibrarySearch.sameSite(Uri.parse(activity.site()), coverUrl)
                || host.toLowerCase(java.util.Locale.ROOT).endsWith(".cdn-zlib.sk"))) imageUrl = coverUrl.toString();
            if (imageUrl.isEmpty()) return holder;
        }
        String direct = imageUrl;
        String cacheKey = direct.isEmpty() ? endpoint + book.optString("source") + "/" + book.optString("id") : direct;
        Bitmap cached = coverCache.get(cacheKey);
        if (cached != null) {
            fallback.setVisibility(GONE);
            artwork.setImageBitmap(cached);
            return holder;
        }
        int requestGeneration = generation;
        covers.execute(() -> {
            if (generation != requestGeneration) return;
            try {
                Bitmap bitmap = direct.isEmpty() ? loadCover(endpoint + "/cover" + identity(book), key)
                    : loadCover(direct, "");
                if (bitmap != null) {
                    coverCache.put(cacheKey, bitmap);
                    updateUi(() -> {
                        fallback.setVisibility(GONE);
                        artwork.setImageBitmap(bitmap);
                    });
                }
            } catch (Exception ignored) {
                // Leave the format tile when the provider has no cover.
            }
        });
        return holder;
    }

    private static Bitmap loadCover(String url, String key) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        try {
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(13000);
            connection.setInstanceFollowRedirects(false);
            if (!key.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + key);
            if (connection.getResponseCode() != 200 || connection.getContentType() == null
                || !connection.getContentType().startsWith("image/")) return null;
            try (InputStream input = connection.getInputStream()) {
                return BitmapFactory.decodeStream(input);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static String identity(JSONObject book) throws Exception {
        return "?source=" + URLEncoder.encode(book.getString("source"), "UTF-8")
            + "&id=" + URLEncoder.encode(book.getString("id"), "UTF-8");
    }

    private void send(JSONObject book, String recipient) {
        if (!activity.beginCatalogDelivery("正在下载并发送 · " + book.optString("title"))) return;
        activeDelivery = editionKey(book);
        refreshSendActions();
        String endpoint = settings.getString("relay", DEFAULT_RELAY);
        String key = settings.getString("relayKey", "");
        if (isZlibrary(book)) {
            sendZLibrary(book, recipient, endpoint, key);
            return;
        }
        if (delivery.contains("secret")) {
            String title = book.optString("title");
            requests.execute(() -> {
                try {
                    File file = downloadFromRelay(book, endpoint, key);
                    updateUi(() -> sendEpub(book, recipient, endpoint, key, file));
                } catch (Exception error) {
                    updateUi(() -> finishSending(explain(error, "下载 EPUB 失败 · " +
                        (error instanceof IOException ? explainDownload((IOException) error) : title))));
                }
            });
            return;
        }
        requests.execute(() -> {
            String message;
            try {
                JSONObject body = new JSONObject().put("kindle", recipient)
                    .put("source", book.getString("source")).put("id", book.getString("id"))
                    .put("title", book.getString("title"));
                JSONObject answer = request(endpoint, key, "/send", body);
                if (!answer.optBoolean("sent")) throw new IOException();
                message = "邮件服务器已接收 · " + book.optString("title");
            } catch (Exception error) {
                message = explain(error, "未能确认发送。请先查看 Kindle 图书馆，再决定是否重试。");
            }
            String display = message;
            updateUi(() -> finishSending(display));
        });
    }

    private void sendZLibrary(JSONObject book, String recipient, String endpoint, String key) {
        String edition = editionKey(book);
        if (edition.equals(queuedEdition) && queuedEpub != null && queuedEpub.isFile()) {
            sendEpub(book, recipient, endpoint, key, queuedEpub);
            return;
        }
        Uri searchPage = ZLibrarySearch.searchPage(activity.site(), activeQuery);
        Uri link = Uri.parse(book.optString("download"));
        zDownload.resolve(searchPage, link, (attachment, error) -> {
            if (error != null) {
                finishSending(error);
                return;
            }
            requests.execute(() -> {
                try {
                    File file = downloadAttachment(attachment, book.optString("title"));
                    updateUi(() -> {
                        queuedEpub = file;
                        queuedEdition = edition;
                        sendEpub(book, recipient, endpoint, key, file);
                    });
                } catch (IOException failure) {
                    updateUi(() -> finishSending("未能读到 Z-Library 的 EPUB · " + explainDownload(failure)));
                }
            });
        });
    }

    private File downloadAttachment(Uri address, String title) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address.toString()).openConnection();
        try {
            connection.setConnectTimeout(9000);
            connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(false);
            String cookies = android.webkit.CookieManager.getInstance().getCookie(address.toString());
            if (cookies != null) connection.setRequestProperty("Cookie", cookies);
            return saveEpub(connection, title);
        } finally {
            connection.disconnect();
        }
    }

    private File downloadFromRelay(JSONObject book, String endpoint, String key) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint + "/epub" + identity(book)).openConnection();
        try {
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(45000);
            connection.setInstanceFollowRedirects(false);
            if (!key.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + key);
            if (connection.getResponseCode() != 200) readResponse(connection);
            return saveEpub(connection, book.optString("title"));
        } finally {
            connection.disconnect();
        }
    }

    private File saveEpub(HttpURLConnection connection, String title) throws IOException {
        int status = connection.getResponseCode();
        if (status != 200) throw new IOException("HTTP " + status);
        if (connection.getContentLengthLong() > BookFiles.LIMIT) throw new IOException("文件超过 20 MB");
        try (InputStream input = connection.getInputStream()) {
            File file = BookFiles.save(activity.getCacheDir(), title, input);
            if (!file.getName().endsWith(".epub")) throw new IOException("网站返回的文件不是 EPUB");
            return file;
        }
    }

    private static String explainDownload(IOException failure) {
        String message = failure.getMessage();
        if (message != null && (message.startsWith("HTTP ") || message.startsWith("文件")
            || message.startsWith("网站") || message.startsWith("收到"))) return message;
        return "附件连接中断，请重试。";
    }

    private void sendEpub(JSONObject book, String recipient, String endpoint, String key, File file) {
        String title = book.optString("title");
        activity.catalogDelivery("EPUB 已下载 · 正在提交到 Kindle…");
        requests.execute(() -> {
            try {
                MailSettings device = MailSettings.read(delivery);
                if (device != null) {
                    device.send(file, recipient);
                } else {
                    if (!request(endpoint, key, "/health", null).optBoolean("mailReady")) {
                        throw new RelayError("EPUB 已下载。需要在「维护 → 本地文件发件」设置发件邮箱，或启用后台发信。");
                    }
                    if (!requestAttachment(endpoint, key, recipient, title, file).optBoolean("sent")) {
                        throw new IOException();
                    }
                }
                updateUi(() -> {
                    queuedEdition = null;
                    queuedEpub = null;
                    finishSending("邮件服务器已接收 · " + title);
                });
            } catch (AuthenticationFailedException error) {
                updateUi(() -> finishSending("发件邮箱认证失败。请核对「维护 → 本地文件发件」里的授权码。"));
            } catch (Exception error) {
                String message = explain(error, "EPUB 已下载，但未能确认发信。请先查看 Kindle 图书馆，再决定是否重试。");
                updateUi(() -> finishSending(message));
            }
        });
    }

    private void finishSending(String message) {
        activeDelivery = null;
        activity.endCatalogDelivery(message);
    }

    void close() {
        zlibrary.close();
        zDownload.close();
        requests.shutdown();
        covers.shutdownNow();
    }

    private void updateUi(Runnable task) {
        ui.post(() -> { if (!activity.isDestroyed() && !activity.isFinishing()) task.run(); });
    }

    private static String explain(Exception error, String fallback) {
        return error instanceof RelayError ? error.getMessage() : fallback;
    }

    private static final class RelayError extends IOException {
        RelayError(String message) { super(message); }
    }

    private static JSONObject request(String endpoint, String key, String path, JSONObject body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint + path).openConnection();
        try {
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(body == null ? 36000 : 100000);
            connection.setInstanceFollowRedirects(false);
            if (!key.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + key);
            if (body != null) {
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(bytes.length);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (java.io.OutputStream output = connection.getOutputStream()) { output.write(bytes); }
            }
            return readResponse(connection);
        } finally {
            connection.disconnect();
        }
    }

    private static JSONObject requestAttachment(String endpoint, String key, String recipient, String title, File file)
        throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint + "/send-epub").openConnection();
        try {
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(90000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(file.length());
            connection.setRequestProperty("Content-Type", "application/epub+zip");
            connection.setRequestProperty("X-Kindle-Recipient", recipient);
            connection.setRequestProperty("X-Book-Title", URLEncoder.encode(title, "UTF-8"));
            if (!key.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + key);
            try (InputStream input = new FileInputStream(file); OutputStream output = connection.getOutputStream()) {
                byte[] buffer = new byte[32768];
                for (int count; (count = input.read(buffer)) != -1;) output.write(buffer, 0, count);
            }
            return readResponse(connection);
        } finally {
            connection.disconnect();
        }
    }

    private static JSONObject readResponse(HttpURLConnection connection) throws Exception {
        int code = connection.getResponseCode();
        InputStream stream = code == 200 ? connection.getInputStream() : connection.getErrorStream();
        if (stream == null) throw new IOException();
        try (InputStream input = stream; ByteArrayOutputStream result = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            for (int count; (count = input.read(buffer)) != -1;) {
                if (result.size() + count > 262144) throw new IOException();
                result.write(buffer, 0, count);
            }
            JSONObject response = new JSONObject(new String(result.toByteArray(), StandardCharsets.UTF_8));
            if (code != 200) throw new RelayError(response.optString("error", "后台请求失败。"));
            return response;
        }
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(VERTICAL);
        return column;
    }

    private TextView text(String content, int size, int color) {
        TextView label = new TextView(activity);
        label.setText(content);
        label.setTextSize(size);
        label.setTextColor(color);
        return label;
    }

    private TextView action(String label, Runnable click) {
        TextView control = text(label, 15, CARD);
        control.setGravity(Gravity.CENTER);
        control.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55ffffff), surface(INK, 11, 0), null));
        control.setOnClickListener(view -> click.run());
        control.setFocusable(true);
        return control;
    }

    private GradientDrawable surface(int color, int radius, int border) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (border != 0) drawable.setStroke(dp(1), border);
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
