package id.pakkom.exambro;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.webkit.*;
import android.widget.Toast;
import org.json.JSONObject;
import org.json.JSONException;
import java.util.function.Consumer;

/** No native bridge. Only the fixed top-level portal can provide a result. */
final class CodeDialog {
    private final WebView portal;
    private final AlertDialog dialog;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final String entry;
    private final Consumer<String> success;
    private boolean closed;
    private boolean ready;

    CodeDialog(Activity activity, String code, Consumer<String> success) {
        this.success = success;
        entry = ExamNavigation.HOME + "apk-entry.html?native=1#" + code;
        portal = new WebView(activity);
        WebSettings settings = portal.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        dialog = new AlertDialog.Builder(activity).setTitle("Validasi kode ujian")
                .setView(portal).setNegativeButton("Batal", (d,w) -> close()).create();
        dialog.setOnCancelListener(d -> close());
        portal.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return req.isForMainFrame() || !ExamNavigation.validHttps(req.getUrl().toString());
            }
            @Override public void onPageFinished(WebView view, String url) {
                if (!closed && entry.equals(url)) poll();
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError e) {
                if (req.isForMainFrame()) handler.post(() -> fail());
            }
        });
    }

    void show() {
        dialog.show();
        handler.postDelayed(this::fail, 30000);
        portal.loadUrl(entry);
    }

    private void poll() {
        if (closed) return;
        if (!entry.equals(portal.getUrl())) { fail(); return; }
        portal.evaluateJavascript("location.href === " + JSONObject.quote(entry)
                + " && window.pakkomValidation", value -> {
            if (closed) return;
            try {
                if (value != null && !"null".equals(value)) {
                    JSONObject response = new JSONObject(value);
                    if (response.getInt("version") != 1 || !entry.equals(portal.getUrl())) {
                        fail(); return;
                    }
                    String status = response.getString("status");
                    if ("ok".equals(status)) {
                        String url = response.getString("url");
                        if (!ExamNavigation.validHttps(url)) { fail(); return; }
                        close();
                        success.accept(url);
                        return;
                    }
                    if ("login".equals(status)) {
                        handler.removeCallbacksAndMessages(null);
                        ready = true;
                    } else if ("pending".equals(status)) {
                        if (ready) handler.postDelayed(this::fail, 30000);
                        ready = false;
                    } else { fail(); return; }
                }
                handler.postDelayed(this::poll, 400);
            } catch (JSONException invalid) { fail(); }
        });
    }

    private void fail() {
        if (closed) return;
        Toast.makeText(portal.getContext(), "Ujian belum dibuka. Periksa kode, jadwal dan koneksi.", Toast.LENGTH_LONG).show();
        close();
    }

    void close() {
        if (closed) return;
        closed = true;
        handler.removeCallbacksAndMessages(null);
        dialog.dismiss();
        portal.stopLoading();
        if (portal.getParent() instanceof android.view.ViewGroup)
            ((android.view.ViewGroup) portal.getParent()).removeView(portal);
        portal.destroy();
    }
}
