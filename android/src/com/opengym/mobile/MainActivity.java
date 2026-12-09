package com.opengym.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileNotFoundException;
import java.net.URI;
import java.util.Locale;
import java.util.UUID;

public final class MainActivity extends Activity {
    private static final String SERVER_KEY = "server";
    private static final int INK = Color.rgb(23, 63, 53);
    private static final int PICK_EXERCISE_PHOTO = 40;
    private static final String CAMERA_AUTHORITY = "com.opengym.mobile.camera";

    private SharedPreferences preferences;
    private URI server;
    private FrameLayout content;
    private WebView web;
    private TextView error;
    private ValueCallback<Uri[]> photoCallback;
    private Uri cameraOutput;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        preferences = getSharedPreferences("opengym", MODE_PRIVATE);
        server = parseServer(preferences.getString(SERVER_KEY, getString(R.string.default_server)));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(16), 0, dp(8), 0);
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(48)));

        TextView title = new TextView(this);
        title.setText("OpenGym");
        title.setTextColor(INK);
        title.setTextSize(18);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        toolbar.addView(action("刷新", () -> {
            if (error.getVisibility() == View.VISIBLE) openServer(null);
            else web.reload();
        }));
        toolbar.addView(action("服务器", this::editServer));

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        applyInsets(root);
        openServer(state == null ? null : state.getBundle("web"));
    }

    private void applyInsets(LinearLayout root) {
        if (Build.VERSION.SDK_INT < 30) return;

        getWindow().setDecorFitsSystemWindows(false);
        var controller = getWindow().getInsetsController();
        if (controller != null) {
            int appearance = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            controller.setSystemBarsAppearance(appearance, appearance);
        }
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            var edges = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
            return WindowInsets.CONSUMED;
        });
    }

    private Button action(String label, Runnable handler) {
        Button button = new Button(this, null, android.R.attr.borderlessButtonStyle);
        button.setText(label);
        button.setTextColor(INK);
        button.setOnClickListener(view -> handler.run());
        return button;
    }

    private void openServer(Bundle history) {
        destroyWebView();
        content.removeAllViews();
        web = new WebView(this);
        var settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                Uri page = view.getUrl() == null ? Uri.EMPTY : Uri.parse(view.getUrl());
                if (view != web || !sameOrigin(page.getScheme(), page.getHost(), page.getPort())) {
                    callback.onReceiveValue(null);
                    return true;
                }
                finishPhotoSelection(null);
                photoCallback = callback;
                if (params.isCaptureEnabled() && openCamera()) return true;
                try {
                    startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT)
                            .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK_EXERCISE_PHOTO);
                } catch (ActivityNotFoundException unavailable) {
                    finishPhotoSelection(null);
                }
                return true;
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                var url = request.getUrl();
                if (sameOrigin(url.getScheme(), url.getHost(), url.getPort())) return false;
                if (request.isForMainFrame() && request.hasGesture()
                        && ("https".equals(url.getScheme()) || "http".equals(url.getScheme()))) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, url));
                    } catch (ActivityNotFoundException ignored) {
                        showError("此手机没有可打开链接的浏览器。");
                    }
                }
                return true;
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError failure) {
                if (view == web && request.isForMainFrame()) {
                    showError("无法连接 OpenGym\n" + server
                            + "\n请确认手机和电脑连接同一 Wi-Fi，且电脑上的 OpenGym 正在运行。"
                            + "\n可点击「刷新」重试，或点「服务器」修改地址。");
                }
            }
        });
        content.addView(web, new FrameLayout.LayoutParams(-1, -1));

        error = new TextView(this);
        error.setGravity(Gravity.CENTER);
        error.setTextSize(16);
        error.setTextColor(INK);
        error.setBackgroundColor(Color.WHITE);
        error.setPadding(dp(24), dp(24), dp(24), dp(24));
        error.setVisibility(View.GONE);
        content.addView(error, new FrameLayout.LayoutParams(-1, -1));

        if (history == null || web.restoreState(history) == null) web.loadUrl(server.toString());
    }

    @SuppressWarnings("deprecation")
    private boolean openCamera() {
        File[] stale = getCacheDir().listFiles((dir, name) -> name.matches("capture-[0-9a-f-]{36}\\.jpg"));
        if (stale != null) {
            long cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L;
            for (File file : stale) {
                if (file.lastModified() < cutoff) file.delete();
            }
        }
        Uri output = Uri.parse("content://" + CAMERA_AUTHORITY + "/capture-" + UUID.randomUUID() + ".jpg");
        Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                .putExtra(MediaStore.EXTRA_OUTPUT, output)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri("OpenGym", output));
        try {
            startActivityForResult(intent, PICK_EXERCISE_PHOTO);
            cameraOutput = output;
            return true;
        } catch (ActivityNotFoundException unavailable) {
            return false;
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_EXERCISE_PHOTO) return;
        Uri selected = null;
        if (resultCode == RESULT_OK) {
            if (cameraOutput != null) {
                File photo = new File(getCacheDir(), cameraOutput.getLastPathSegment());
                if (photo.length() > 0) selected = cameraOutput;
            } else if (data != null && data.getData() != null
                    && "content".equals(data.getData().getScheme())
                    && !CAMERA_AUTHORITY.equals(data.getData().getAuthority())) {
                selected = data.getData();
            }
        }
        finishPhotoSelection(selected);
    }

    private void finishPhotoSelection(Uri selected) {
        if (cameraOutput != null) {
            revokeUriPermission(cameraOutput, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            if (selected == null) new File(getCacheDir(), cameraOutput.getLastPathSegment()).delete();
            cameraOutput = null;
        }
        var callback = photoCallback;
        photoCallback = null;
        if (callback != null) callback.onReceiveValue(selected == null ? null : new Uri[]{selected});
    }

    public static final class CameraPhotoProvider extends ContentProvider {
        @Override public boolean onCreate() { return true; }
        @Override public String getType(Uri uri) { return "image/jpeg"; }

        @Override
        public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            String name = uri.getLastPathSegment();
            if (uri.getPathSegments().size() != 1 || name == null || !name.matches("capture-[0-9a-f-]{36}\\.jpg")) {
                throw new FileNotFoundException();
            }
            return ParcelFileDescriptor.open(new File(getContext().getCacheDir(), name),
                    ParcelFileDescriptor.parseMode(mode));
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
            String name = uri.getLastPathSegment();
            if (name == null || !name.matches("capture-[0-9a-f-]{36}\\.jpg")) return null;
            var cursor = new android.database.MatrixCursor(new String[]{
                    android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE});
            cursor.addRow(new Object[]{name, new File(getContext().getCacheDir(), name).length()});
            return cursor;
        }

        @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
        @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
        @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    }

    private void editServer() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setText(server.toString());
        input.selectAll();

        LinearLayout field = new LinearLayout(this);
        field.setPadding(dp(24), dp(8), dp(24), 0);
        field.addView(input, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("服务器地址")
                .setMessage("输入 HTTPS 地址，或同一 Wi-Fi 下电脑的 HTTP 地址和端口。")
                .setView(field)
                .setNegativeButton("取消", null)
                .setPositiveButton("连接", null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                server = parseServer(input.getText().toString().trim());
            } catch (IllegalArgumentException invalid) {
                input.setError("请输入完整的服务器地址，例如 http://192.168.1.10:8000");
                return;
            }
            preferences.edit().putString(SERVER_KEY, server.toString()).apply();
            dialog.dismiss();
            openServer(null);
        });
    }

    static URI parseServer(String value) {
        URI url = URI.create(value);
        String scheme = url.getScheme() == null ? "" : url.getScheme().toLowerCase(Locale.ROOT);
        String host = url.getHost();
        int port = url.getPort();
        boolean allowed = "https".equals(scheme) || ("http".equals(scheme) && isPrivateIpv4(host));
        if (!allowed || host == null || port == 0 || port > 65535 || url.getUserInfo() != null
                || url.getRawQuery() != null || url.getRawFragment() != null
                || !("".equals(url.getRawPath()) || "/".equals(url.getRawPath()))) {
            throw new IllegalArgumentException("Invalid OpenGym server address");
        }
        return URI.create(scheme + "://" + host.toLowerCase(Locale.ROOT)
                + (port == -1 ? "" : ":" + port) + "/");
    }

    private static boolean isPrivateIpv4(String host) {
        if (host == null || !host.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}")) return false;
        String[] octets = host.split("\\.");
        for (String octet : octets) {
            if (Integer.parseInt(octet) > 255 || (octet.length() > 1 && octet.startsWith("0"))) return false;
        }
        int first = Integer.parseInt(octets[0]);
        int second = Integer.parseInt(octets[1]);
        return first == 10 || (first == 172 && second >= 16 && second <= 31)
                || (first == 192 && second == 168);
    }

    private boolean sameOrigin(String scheme, String host, int port) {
        return server.getScheme().equalsIgnoreCase(scheme) && server.getHost().equalsIgnoreCase(host)
                && effectivePort(scheme, port) == effectivePort(server.getScheme(), server.getPort());
    }

    private static int effectivePort(String scheme, int port) {
        return port == -1 ? ("https".equalsIgnoreCase(scheme) ? 443 : 80) : port;
    }

    private void showError(String message) {
        error.setText(message);
        error.setVisibility(View.VISIBLE);
        web.setVisibility(View.INVISIBLE);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (error.getVisibility() != View.VISIBLE) {
            Bundle history = new Bundle();
            web.saveState(history);
            outState.putBundle("web", history);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (error.getVisibility() != View.VISIBLE && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        destroyWebView();
        super.onDestroy();
    }

    private void destroyWebView() {
        if (web == null) return;
        finishPhotoSelection(null);
        content.removeView(web);
        var previous = web;
        web = null;
        previous.destroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
