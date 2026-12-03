package com.hjoel.logistics.lastmile;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.net.Uri;
import android.webkit.JavascriptInterface;
import android.app.Dialog;
import android.widget.LinearLayout;
import android.widget.Button;
import android.widget.Toast;
import android.view.ViewGroup;
import com.google.zxing.BarcodeFormat;
import com.journeyapps.barcodescanner.DecoratedBarcodeView;
import com.journeyapps.barcodescanner.DefaultDecoderFactory;
import java.util.Arrays;
import org.json.JSONObject;
import android.content.Intent;

public class MainActivity extends Activity {
    private static final int CAMERA_REQUEST = 1001;
    private static final int FILE_CHOOSER_REQUEST = 1002;
    private WebView webView;
    private static final int SN_CAMERA_REQUEST = 1003;
    private Dialog scanDialog;
    private DecoratedBarcodeView barcodeView;
    private PermissionRequest pendingPermissionRequest;
    private ValueCallback<Uri[]> filePathCallback;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);

        webView.addJavascriptInterface(new Object() {
            @JavascriptInterface public void scanSN() {
                runOnUiThread(() -> openSNScanner());
            }
        }, "HJoelScanner");
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme();
                if ("http".equals(scheme) || "https".equals(scheme) || "file".equals(scheme)) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> {
                    pendingPermissionRequest = request;
                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        request.grant(request.getResources());
                        pendingPermissionRequest = null;
                    } else {
                        requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_REQUEST);
                    }
                });
            }

            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> callback, FileChooserParams fileChooserParams) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = callback;
                Intent intent = fileChooserParams.createIntent();
                try {
                    startActivityForResult(intent, FILE_CHOOSER_REQUEST);
                    return true;
                } catch (Exception e) {
                    filePathCallback = null;
                    return false;
                }
            }
        });

        if (savedInstanceState == null) {
            webView.loadUrl("file:///android_asset/www/index.html");
        } else {
            webView.restoreState(savedInstanceState);
        }
    }

    private void openSNScanner() {
        if (isFinishing() || scanDialog != null) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, SN_CAMERA_REQUEST);
            return;
        }
        try {
            scanDialog = new Dialog(this);
            LinearLayout layout = new LinearLayout(this);
            layout.setOrientation(LinearLayout.VERTICAL);
            barcodeView = new DecoratedBarcodeView(this);
            barcodeView.getBarcodeView().setDecoderFactory(new DefaultDecoderFactory(Arrays.asList(
                BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.CODE_93, BarcodeFormat.ITF,
                BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E)));
            barcodeView.getBarcodeView().setFramingRectSize(new com.journeyapps.barcodescanner.Size(1000, 280));
            barcodeView.setStatusText("Arahkan kamera ke seluruh barcode SN");
            android.widget.TextView counter = new android.widget.TextView(this);
            counter.setPadding(20,16,20,16);
            counter.setText("Siap scan SN");
            layout.addView(counter, new LinearLayout.LayoutParams(-1,-2));
            final java.util.HashMap<String, Long> recent = new java.util.HashMap<>();
            final boolean[] pending = {false};
            layout.addView(barcodeView, new LinearLayout.LayoutParams(-1, 0, 1));
            Button close = new Button(this);
            close.setText("KEMBALI KE INBOUND");
            layout.addView(close, new LinearLayout.LayoutParams(-1, -2));
            close.setOnClickListener(v -> closeSNScanner());
            scanDialog.setContentView(layout);
            scanDialog.setOnDismissListener(d -> {
                if (barcodeView != null) barcodeView.pause();
                barcodeView = null;
                scanDialog = null;
            });
            barcodeView.getBarcodeView().addStateListener(new com.journeyapps.barcodescanner.CameraPreview.StateListener() {
                public void previewSized() {}
                public void previewStarted() {}
                public void previewStopped() {}
                public void cameraClosed() {}
                public void cameraError(Exception e) { runOnUiThread(() -> { closeSNScanner(); scannerError("Kamera gagal dibuka. Periksa izin kamera atau input SN manual."); }); }
            });
            barcodeView.decodeContinuous(new com.journeyapps.barcodescanner.BarcodeCallback() {
                @Override public void barcodeResult(com.journeyapps.barcodescanner.BarcodeResult result) {
                    if (result == null || result.getText() == null || pending[0]) return;
                    String value = result.getText().trim();
                    if (!value.matches("[A-Za-z0-9-]+")) return;
                    long now = android.os.SystemClock.elapsedRealtime();
                    Long last = recent.put(value, now);
                    if (last != null && now - last < 1500) return;
                    pending[0] = true;
                    webView.evaluateJavascript("window.onNativeSN(" + JSONObject.quote(value) + ");", reply -> {
                        pending[0] = false;
                        if (barcodeView == null) return;
                        try {
                            JSONObject data = new JSONObject(reply);
                            boolean accepted = data.optBoolean("accepted");
                            counter.setText((accepted ? "SN berhasil: " : "SN duplikat: ") + value + "\nTotal: " + data.optInt("total"));
                            if (accepted) {
                                android.media.ToneGenerator tone = new android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 80);
                                tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 120);
                                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(tone::release, 200);
                                counter.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                            }
                        } catch (Exception ignored) { counter.setText("Periksa daftar INBOUND"); }
                    });
                }
                @Override public void possibleResultPoints(java.util.List<com.google.zxing.ResultPoint> points) {}
            });
            scanDialog.show();
            if (scanDialog.getWindow() != null) scanDialog.getWindow().setLayout(-1, -1);
            barcodeView.resume();
        } catch (Exception e) {
            closeSNScanner();
            scannerError("Scanner gagal dibuka: " + e.getMessage());
        }
    }

    private void scannerError(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        webView.evaluateJavascript("window.onNativeSNError(" + JSONObject.quote(message) + ");", null);
    }

    private void closeSNScanner() {
        if (barcodeView != null) barcodeView.pause();
        if (scanDialog != null) scanDialog.dismiss();
    }

    @Override protected void onPause() {
        if (barcodeView != null) barcodeView.pause();
        super.onPause();
    }
    @Override protected void onResume() {
        super.onResume();
        if (barcodeView != null && scanDialog != null && scanDialog.isShowing()) barcodeView.resume();
    }
    @Override protected void onDestroy() {
        closeSNScanner();
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == SN_CAMERA_REQUEST) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) openSNScanner();
            else scannerError("Izin kamera ditolak. Aktifkan izin kamera di pengaturan Android.");
            return;
        }
        if (requestCode == CAMERA_REQUEST && pendingPermissionRequest != null) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                pendingPermissionRequest.grant(pendingPermissionRequest.getResources());
            } else {
                pendingPermissionRequest.deny();
            }
            pendingPermissionRequest = null;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_CHOOSER_REQUEST && filePathCallback != null) {
            Uri[] results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        webView.saveState(outState);
        super.onSaveInstanceState(outState);
    }
}
