package app.paperwhite.send;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.mail.AuthenticationFailedException;

public final class MainActivity extends Activity {
    private static final int PICK_BOOK = 10;
    private static final int INK = 0xff20352b;
    private static final int PAPER = 0xfff5f0e6;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView status;
    private ProgressBar progress;
    private Button local;
    private Button openLibrary;
    private Button settings;
    private Button pending;
    private SharedPreferences prefs;
    private SharedPreferences library;
    private CatalogView catalog;
    private File ready;
    private boolean busy;
    private boolean catalogBusy;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("delivery", MODE_PRIVATE);
        library = getSharedPreferences("library", MODE_PRIVATE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(PAPER);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14), dp(4), dp(6), dp(4));
        TextView title = new TextView(this);
        title.setText("Kindle 书架");
        title.setTextSize(24);
        title.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        title.setTextColor(INK);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(48), 1));
        title.setGravity(Gravity.CENTER_VERTICAL);
        settings = button("维护", this::showMaintenance);
        header.addView(settings);
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        catalog = new CatalogView(this, library, prefs);
        scroll.addView(catalog);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams progressLayout = new LinearLayout.LayoutParams(-1, dp(3));
        progressLayout.setMargins(dp(18), 0, dp(18), 0);
        root.addView(progress, progressLayout);

        status = new TextView(this);
        status.setTextColor(INK);
        status.setTextSize(14);
        status.setPadding(dp(18), dp(5), dp(18), dp(4));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setVisibility(View.GONE);
        root.addView(status);

        LinearLayout footer = new LinearLayout(this);
        footer.setPadding(dp(8), 0, dp(8), dp(6));
        openLibrary = button("Z-Library ↗", this::openBrowser);
        footer.addView(openLibrary);
        local = button("导入已有文件", this::pickBook);
        footer.addView(local);
        pending = button("待发送", this::showPending);
        pending.setVisibility(View.GONE);
        footer.addView(pending);
        root.addView(footer);
        setContentView(root);
        root.requestApplyInsets();
        BookFiles.prune(getCacheDir(), System.currentTimeMillis() - 3L * 24 * 3600 * 1000);
        if (state == null) handleIntent(getIntent());
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private Button button(String label, Runnable action) {
        Button button = new Button(this, null, android.R.attr.borderlessButtonStyle);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextColor(INK);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    String site() { return library.getString("site", SiteAddress.DEFAULT); }

    private void openBrowser() { openBrowser(Uri.parse(site())); }

    void openBrowser(Uri page) {
        Intent browser = new Intent(Intent.ACTION_VIEW, page)
            .addCategory(Intent.CATEGORY_BROWSABLE);
        try {
            startActivity(browser);
        } catch (android.content.ActivityNotFoundException error) {
            showStatus("未找到可用的手机浏览器。");
        }
    }

    private void showStatus(String message) {
        status.setText(message);
        status.setVisibility(View.VISIBLE);
    }

    void catalogDelivery(String message) { showStatus(message); }

    boolean isTransferBusy() { return busy || catalogBusy; }

    boolean beginCatalogDelivery(String message) {
        if (isTransferBusy()) return false;
        catalogBusy = true;
        updateTransferControls(message);
        return true;
    }

    void endCatalogDelivery(String message) {
        catalogBusy = false;
        updateTransferControls(message);
    }

    private void setBusy(boolean value, String message) {
        busy = value;
        updateTransferControls(message);
    }

    private void updateTransferControls(String message) {
        boolean value = isTransferBusy();
        showStatus(message);
        settings.setEnabled(!value);
        local.setEnabled(!value);
        pending.setEnabled(!value);
        openLibrary.setEnabled(!value);
        progress.setIndeterminate(value);
        progress.setVisibility(value ? View.VISIBLE : View.INVISIBLE);
        catalog.refreshSendActions();
    }

    private void pickBook() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"application/pdf", "application/epub+zip",
            "application/octet-stream"});
        startActivityForResult(intent, PICK_BOOK);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_BOOK || result != RESULT_OK || data == null || data.getData() == null) return;
        importBook(data.getData());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent != null && Intent.ACTION_SEARCH.equals(intent.getAction())) {
            String value = intent.getStringExtra(android.app.SearchManager.QUERY);
            if (value != null && !value.trim().isEmpty()) catalog.search(value);
        } else receiveSharedBook(intent);
    }

    private void receiveSharedBook(Intent intent) {
        if (intent == null) return;
        boolean shared = Intent.ACTION_SEND.equals(intent.getAction());
        boolean opened = Intent.ACTION_VIEW.equals(intent.getAction());
        if (!shared && !opened) return;
        if (isTransferBusy()) {
            showStatus("有一本书正在处理，完成后请重新分享。");
            return;
        }
        Object stream = shared ? intent.getParcelableExtra(Intent.EXTRA_STREAM) : null;
        Uri uri = opened ? intent.getData() : stream instanceof Uri ? (Uri) stream : null;
        if (uri == null && intent.getClipData() != null && intent.getClipData().getItemCount() == 1) {
            uri = intent.getClipData().getItemAt(0).getUri();
        }
        if (uri == null || !"content".equals(uri.getScheme()) || BookProvider.AUTHORITY.equals(uri.getAuthority())) {
            showStatus("没有收到可读取的文件。可通过「导入发送」选择已下载的电子书。");
            return;
        }
        Uri receivedFile = uri;
        String destination = prefs.contains("secret") ? "发送到 " + prefs.getString("kindle", "")
            : "选择 Kindle App 完成发送";
        new AlertDialog.Builder(this).setTitle("发送收到的电子书")
            .setMessage("读取分享的 EPUB 或 PDF 后，" + destination + "。")
            .setNegativeButton("取消", null)
            .setPositiveButton("继续", (dialog, which) -> importBook(receivedFile))
            .show();
    }

    private void importBook(Uri uri) {
        prepare(() -> {
            String label = "电子书";
            try (android.database.Cursor cursor = getContentResolver().query(uri,
                new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) label = cursor.getString(0);
            }
            try (InputStream input = getContentResolver().openInputStream(uri)) {
                if (input == null) throw new IOException("无法读取选择的文件");
                return BookFiles.save(getCacheDir(), label, input);
            }
        });
    }

    private interface FileRequest { File read() throws IOException; }

    private void prepare(FileRequest request) {
        if (isTransferBusy()) {
            showStatus("有一本书正在处理，之后可重新导入。");
            return;
        }
        setBusy(true, "正在读取 EPUB 或 PDF…");
        worker.execute(() -> {
            try {
                File file = request.read();
                update(() -> {
                    ready = file;
                    pending.setVisibility(View.VISIBLE);
                    deliver(file);
                });
            } catch (Exception error) {
                update(() -> setBusy(false, "读取失败 · " + message(error)));
            }
        });
    }

    private void deliver(File file) {
        if (!prefs.contains("secret")) {
            setBusy(false, "文件已就绪，请在分享菜单选择 Kindle。");
            share(file);
            return;
        }
        setBusy(true, "正在向 Kindle 邮箱提交…");
        worker.execute(() -> {
            try {
                MailSettings config = MailSettings.read(prefs);
                if (config == null) throw new IOException("请先设置发件邮箱");
                config.send(file);
                update(() -> {
                    ready = null;
                    pending.setVisibility(View.GONE);
                    setBusy(false, "邮件服务器已接收。请连接 Kindle 的 Wi-Fi 并同步图书馆。");
                });
            } catch (AuthenticationFailedException error) {
                update(() -> setBusy(false, "邮箱认证失败。检查发件邮箱和 SMTP 授权码。"));
            } catch (Exception error) {
                update(() -> setBusy(false, "未能确认提交。先检查 Kindle 图书馆，再通过「待发送」重试。"));
            }
        });
    }

    private void showPending() {
        if (ready == null) return;
        File file = ready;
        new AlertDialog.Builder(this).setTitle(file.getName())
            .setItems(new String[] {"发送到 Kindle", "通过安卓分享"}, (dialog, which) -> {
                if (isTransferBusy()) return;
                if (which == 0) deliver(file);
                else share(file);
            })
            .show();
    }

    private void share(File file) {
        Uri uri = BookProvider.uri(file);
        Intent intent = new Intent(Intent.ACTION_SEND).setType(BookProvider.mime(file))
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newUri(getContentResolver(), file.getName(), uri));
        Intent chooser = Intent.createChooser(intent, "发送到 Kindle")
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, new ComponentName[] {
                new ComponentName(this, MainActivity.class)
            });
        startActivity(chooser);
    }

    private void showMaintenance() {
        String kindle = prefs.getString("kindle", "");
        String[] options = {
            "Z-Library 网址\n" + site(),
            "Kindle 收件邮箱\n" + (kindle.isEmpty() ? "尚未填写" : kindle),
            "后台服务",
            prefs.contains("secret") ? "本地文件发件\n邮件直发" : "本地文件发件\n安卓分享"
        };
        new AlertDialog.Builder(this).setTitle("维护")
            .setItems(options, (dialog, which) -> {
                if (which == 0) editSite();
                else if (which == 1) editKindle();
                else if (which == 2) editRelay();
                else showMailSettings();
            })
            .setNegativeButton("关闭", null).show();
    }

    private void editRelay() {
        LinearLayout fields = dialogFields();
        EditText address = field(fields, "后台服务地址", "",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setText(library.getString("relay", CatalogView.DEFAULT_RELAY));
        EditText key = field(fields, "访问密钥（如后台已设置）", "",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setText(library.getString("relayKey", ""));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("后台服务")
            .setView(fields).setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(window -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String server = value(address).replaceFirst("/+$", "");
            try {
                java.net.URI uri = new java.net.URI(server);
                String host = uri.getHost();
                boolean loopback = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host);
                if (host == null || uri.getUserInfo() != null || uri.getQuery() != null
                    || uri.getFragment() != null || !uri.getPath().isEmpty() || uri.getPort() > 65535
                    || uri.getPort() == 0 || (!"https".equals(uri.getScheme())
                    && !("http".equals(uri.getScheme()) && loopback))) {
                    throw new java.net.URISyntaxException(server, "Invalid relay origin");
                }
                library.edit().putString("relay", server).putString("relayKey", value(key)).apply();
                showStatus("后台服务已更新。");
                dialog.dismiss();
            } catch (java.net.URISyntaxException error) {
                address.setError("请使用 HTTPS 地址，或本机 localhost 地址。");
            }
        }));
        dialog.show();
    }

    private void editSite() {
        LinearLayout fields = dialogFields();
        EditText input = field(fields, "书库首页网址", "",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setText(site());
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Z-Library 网址")
            .setView(fields).setNegativeButton("取消", null)
            .setNeutralButton("恢复默认", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(window -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view ->
                input.setText(SiteAddress.DEFAULT));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                try {
                    String address = SiteAddress.normalize(value(input));
                    library.edit().putString("site", address).apply();
                    showStatus("书库网址已更新，下次打开书库时生效。");
                    dialog.dismiss();
                } catch (IllegalArgumentException invalid) {
                    input.setError(invalid.getMessage());
                }
            });
        });
        dialog.show();
    }

    private void editKindle() {
        LinearLayout fields = dialogFields();
        EditText input = field(fields, "Kindle 邮箱（@kindle.com）", "kindle",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Kindle 收件邮箱")
            .setView(fields).setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(window -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String address = value(input);
            if (!MailSettings.validKindle(address)) {
                input.setError("请输入有效的 @kindle.com 地址。");
                return;
            }
            prefs.edit().putString("kindle", address).apply();
            showStatus("Kindle 收件邮箱已更新。");
            dialog.dismiss();
        }));
        dialog.show();
    }

    private LinearLayout dialogFields() {
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(20), dp(6), dp(20), dp(8));
        return fields;
    }

    private void showMailSettings() {
        LinearLayout fields = dialogFields();
        TextView hint = new TextView(this);
        hint.setText("使用已经加入亚马逊许可名单的发件邮箱。SMTP 使用 SSL/TLS 465，授权码加密保存在本机。");
        fields.addView(hint);
        EditText host = field(fields, "SMTP 服务器，例如 smtp.qq.com", "host", InputType.TYPE_CLASS_TEXT);
        EditText sender = field(fields, "发件邮箱", "sender",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText receiver = field(fields, "Kindle 邮箱（@kindle.com）", "kindle",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText password = field(fields, "SMTP 授权码或应用专用密码", "",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(fields);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("发件方式")
            .setView(scroll)
            .setNegativeButton("取消", null)
            .setNeutralButton("使用安卓分享", (window, which) -> {
                prefs.edit().remove("host").remove("sender").remove("secret").remove("iv").apply();
                showStatus("已切换为安卓分享。");
            })
            .setPositiveButton("保存", null).create();
        dialog.setOnShowListener(window -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String secret = value(password);
            try {
                MailSettings previous = secret.isEmpty() ? MailSettings.read(prefs) : null;
                if (previous != null && previous.host.equalsIgnoreCase(value(host))
                    && previous.sender.equalsIgnoreCase(value(sender))) secret = previous.password;
                new MailSettings(value(host), value(sender), value(receiver), secret).save(prefs);
                showStatus("邮件发送已配置。");
                dialog.dismiss();
            } catch (IllegalArgumentException error) {
                password.setError(message(error));
            } catch (Exception error) {
                password.setError("设置保存失败，请检查邮箱地址和授权码。");
            }
        }));
        dialog.show();
    }

    private EditText field(LinearLayout parent, String label, String key, int inputType) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(inputType);
        input.setHint(label);
        input.setText(key.isEmpty() ? "" : prefs.getString(key, ""));
        parent.addView(input);
        return input;
    }

    private static String value(EditText field) { return field.getText().toString().trim(); }

    private static String message(Exception error) {
        if (error instanceof java.net.SocketTimeoutException) return "连接超时。请检查网络或 VPN 后重试。";
        if (error instanceof java.net.UnknownHostException) return "域名无法解析。请检查网络或 VPN。";
        return error instanceof IOException && error.getMessage() != null
            ? error.getMessage() : "无法读取文件。请从浏览器下载列表重新分享电子书。";
    }

    private void update(Runnable edit) {
        runOnUiThread(() -> { if (!isDestroyed() && !isFinishing()) edit.run(); });
    }

    @Override protected void onDestroy() {
        worker.shutdown();
        if (catalog != null) catalog.close();
        super.onDestroy();
    }
}
