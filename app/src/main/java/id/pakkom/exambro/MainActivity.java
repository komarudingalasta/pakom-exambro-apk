package id.pakkom.exambro;

import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import static id.pakkom.exambro.ExamNavigation.validHttps;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

public class MainActivity extends AppCompatActivity {

    private static final String EXAM_URL = ExamNavigation.HOME;
    private CodeDialog codeDialog;
    private static final String KEY_START = "start_url";
    private static final String KEY_PIN = "session_pin";
    private final java.util.concurrent.ExecutorService pinWorker =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final String PREFS = "pakkom_exambro_state";
    private static final String KEY_EXAM_ACTIVE = "exam_active";
    private static final String KEY_LAST_URL = "last_url";

    private ScrollView homeScroll;
    private LinearLayout examPanel, finishPanel, connectionPanel;
    private TextView networkStatus, batteryStatus, readinessSummary, examStatus;
    private WebView webView;
    private Button startButton;
    private android.widget.RadioGroup examMode;
    private EditText examInput;
    private TextView modeHint;
    private String selectedUrl = EXAM_URL;
    private boolean externalMode = false;
    private static final String KEY_EXTERNAL = "external_mode";

    private SharedPreferences prefs;
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;

    private boolean examActive = false;
    private boolean pageLoadedOnce = false;
    private boolean mainFrameError = false;
    private int logoTapCount = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable resetLogoTap = () -> logoTapCount = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Cegah screenshot/rekam layar aplikasi melalui mekanisme standar Android.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        bindViews();
        setupWebView();
        setupNetworkMonitoring();
        setupActions();
        refreshReadiness();

        examActive = prefs.getBoolean(KEY_EXAM_ACTIVE, false);
        externalMode = prefs.getBoolean(KEY_EXTERNAL, false);
        if (examActive) {
            restoreExamSession();
        } else {
            showHome();
        }
    }

    private void bindViews() {
        homeScroll = findViewById(R.id.homeScroll);
        examPanel = findViewById(R.id.examPanel);
        finishPanel = findViewById(R.id.finishPanel);
        connectionPanel = findViewById(R.id.connectionPanel);
        networkStatus = findViewById(R.id.networkStatus);
        batteryStatus = findViewById(R.id.batteryStatus);
        readinessSummary = findViewById(R.id.readinessSummary);
        examStatus = findViewById(R.id.examStatus);
        webView = findViewById(R.id.webView);
        startButton = findViewById(R.id.startButton);
        examMode = findViewById(R.id.examMode);
        examInput = findViewById(R.id.examInput);
        modeHint = findViewById(R.id.modeHint);
    }

    private void setupActions() {
        examMode.setOnCheckedChangeListener((group, id) -> {
            examInput.setText("");
            examInput.setVisibility(id == R.id.modeWeb ? View.GONE : View.VISIBLE);
            examInput.setInputType(id == R.id.modeLink ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
            examInput.setHint(id == R.id.modeLink ? "https://..." : "Contoh: MTK926");
            examInput.setFilters(id == R.id.modeCode ? new android.text.InputFilter[]{new android.text.InputFilter.AllCaps(), new android.text.InputFilter.LengthFilter(6)} : new android.text.InputFilter[]{});
            modeHint.setText(id == R.id.modeWeb ? "Masuk ke portal resmi PakKom Exambro." : id == R.id.modeLink ? "Masukkan alamat HTTPS dari guru." : "Masukkan kode akses dari guru.");
            startButton.setText(id == R.id.modeWeb ? "Buka PakKom Exambro" : "Masuk ujian");
        });
        startButton.setOnClickListener(v -> {
            if (examMode.getCheckedRadioButtonId() == R.id.modeCode) {
                String code = examInput.getText().toString().trim();
                if (!code.matches("[A-Z0-9]{6}")) {
                    examInput.setError("Masukkan 6 huruf atau angka");
                    return;
                }
                if (!hasValidatedInternet()) { Toast.makeText(this, "Internet belum siap.", Toast.LENGTH_LONG).show(); return; }
                externalMode = true;
                showStartConfirmation(record -> {
                    codeDialog = new CodeDialog(this, code, url -> {
                        if (isFinishing() || isDestroyed() || examActive) return;
                        selectedUrl = url;
                        startExam(record);
                    });
                    codeDialog.show();
                });
                return;
            }
            refreshReadiness();
            if (!hasValidatedInternet()) {
                Toast.makeText(this, "Internet belum siap.", Toast.LENGTH_LONG).show();
                return;
            }
            externalMode = examMode.getCheckedRadioButtonId() == R.id.modeLink;
            selectedUrl = externalMode ? examInput.getText().toString().trim() : EXAM_URL;
            if (!validHttps(selectedUrl)) {
                examInput.setError("Masukkan URL HTTPS yang valid");
                return;
            }
            showStartConfirmation(this::startExam);
        });

        findViewById(R.id.closeButton).setOnClickListener(v -> finishAndRemoveTask());
        findViewById(R.id.retryButton).setOnClickListener(v -> retryWeb());
        findViewById(R.id.studentHelp).setOnClickListener(v -> showStudentHelp());
        findViewById(R.id.teacherAccess).setOnClickListener(v -> showTeacherMenu());
        findViewById(R.id.homeTeacherButton).setOnClickListener(v -> showTeacherMenu());

        findViewById(R.id.examLogo).setOnClickListener(v -> registerEmergencyTap());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (examActive) {
                    Toast.makeText(
                            MainActivity.this,
                            "Mode ujian aktif. Gunakan BANTUAN jika halaman bermasalah.",
                            Toast.LENGTH_SHORT
                    ).show();
                } else {
                    finish();
                }
            }
        });
    }

    private void setupWebView() {
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setSafeBrowsingEnabled(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setUserAgentString(s.getUserAgentString() + " PakKomExambro/" + BuildConfig.VERSION_NAME);
        webView.setBackgroundColor(Color.WHITE);
        // Native bridge is never installed for external exams.
        webView.setWebChromeClient(new WebChromeClient());

        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                return request.isForMainFrame() ? !ExamNavigation.allowed(selectedUrl, url, externalMode)
                        : !validHttps(url);
            }
            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                if (examActive && !"about:blank".equals(url) && !ExamNavigation.allowed(selectedUrl, url, externalMode)) {
                    view.stopLoading();
                    mainFrameError = true;
                    showConnectionPanel("Navigasi dibatasi", "Kembali ke halaman ujian dengan Coba Lagi.");
                    return;
                }
                mainFrameError = false;
                updateExamStatus();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (examActive && !mainFrameError && ExamNavigation.allowed(selectedUrl, url, externalMode)) {
                    pageLoadedOnce = true;
                    prefs.edit().putString(KEY_LAST_URL, url).apply();
                    hideConnectionPanel();
                }
                updateExamStatus();
            }

            @Override
            public void onReceivedError(
                    WebView view,
                    WebResourceRequest request,
                    WebResourceError error
            ) {
                if (examActive && request.isForMainFrame()) {
                    mainFrameError = true;
                    showConnectionPanel(
                            hasValidatedInternet()
                                    ? "Halaman Belum Dapat Dimuat"
                                    : "Koneksi Terputus",
                            "Sesi ujian tetap disimpan. Periksa koneksi lalu tekan Coba Lagi."
                    );
                }
            }
        });
    }

    private void setupNetworkMonitoring() {
        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) {
                runOnUiThread(() -> {
                    refreshReadiness();
                    updateExamStatus();
                    if (examActive && connectionPanel.getVisibility() == View.VISIBLE) {
                        scheduleRecovery();
                    }
                });
            }

            @Override public void onLost(Network network) {
                runOnUiThread(() -> {
                    refreshReadiness();
                    updateExamStatus();
                    if (examActive && !pageLoadedOnce && !hasValidatedInternet()) {
                        showConnectionPanel(
                                "Koneksi Terputus",
                                "Sesi ujian tetap dipertahankan. Exambro akan mencoba menyambung kembali."
                        );
                    }
                });
            }

            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                runOnUiThread(() -> {
                    refreshReadiness();
                    updateExamStatus();
                    if (examActive && hasValidatedInternet() && connectionPanel.getVisibility() == View.VISIBLE) scheduleRecovery();
                });
            }
        };

        try {
            connectivityManager.registerDefaultNetworkCallback(networkCallback);
        } catch (Exception ignored) { }
    }

    private final Runnable recovery = () -> {
        if (examActive && hasValidatedInternet() && connectionPanel.getVisibility() == View.VISIBLE) retryWeb();
    };

    private void scheduleRecovery() {
        handler.removeCallbacks(recovery);
        handler.postDelayed(recovery, 900);
    }

    private void showStartConfirmation(java.util.function.Consumer<String> action) {
        String battery = getBatteryPercent() + "%";
        new AlertDialog.Builder(this)
                .setTitle("Siap Memulai Ujian?")
                .setMessage(
                        "Pembatasan navigasi mengikuti dukungan Android. Mode kode menunggu validasi sebelum penguncian.\n\n" +
                        "✓ Internet siap\n" +
                        "✓ Anti-screenshot aktif\n" +
                        "✓ Baterai " + battery + "\n\n" +
                        "Jika terjadi gangguan, guru dapat menggunakan AKSES GURU."
                )
                .setNegativeButton("Kembali", null)
                .setPositiveButton("Lanjut ke pengawas", (d, w) -> pinDialog(true, action))
                .show();
    }

    private void startExam(String record) {
        if (!hasValidatedInternet()) {
            Toast.makeText(this, "Internet belum siap.", Toast.LENGTH_LONG).show();
            return;
        }
        if (examActive || !SessionPin.usable(record)) return;
        pageLoadedOnce = false;
        boolean saved = prefs.edit()
                .putString(KEY_PIN, record)
                .remove("pin_failures").remove("pin_retry_after")
                .putBoolean(KEY_EXAM_ACTIVE, true)
                .putString(KEY_START, selectedUrl)
                .putString(KEY_LAST_URL, selectedUrl)
                .putBoolean(KEY_EXTERNAL, externalMode)
                .commit();
        if (!saved) {
            teacherReturnHome();
            Toast.makeText(this, "Sesi gagal disimpan. Periksa ruang penyimpanan.", Toast.LENGTH_LONG).show();
            return;
        }
        examActive = true;

        showExam();
        enterImmersiveMode();
        tryStartLockTask();
        webView.loadUrl(selectedUrl);
    }

    private void restoreExamSession() {
        String lastUrl = prefs.getString(KEY_LAST_URL, EXAM_URL);
        selectedUrl = prefs.getString(KEY_START, lastUrl);
        // Discard legacy, unvalidated RC1 portal sessions before locking.
        if (!SessionPin.usable(prefs.getString(KEY_PIN, null))
                || !ExamNavigation.allowed(selectedUrl, lastUrl, externalMode)
                || selectedUrl.startsWith(EXAM_URL + "apk-entry.html#")) {
            teacherReturnHome();
            Toast.makeText(this, "Sesi lama tidak dapat dikunci. Mulai kembali bersama pengawas.", Toast.LENGTH_LONG).show();
            return;
        }
        showExam();
        enterImmersiveMode();
        tryStartLockTask();

        if (hasValidatedInternet()) {
            webView.loadUrl(lastUrl);
        } else {
            showConnectionPanel(
                    "Menunggu Koneksi",
                    "Sesi ujian sebelumnya ditemukan. Sambungkan internet untuk melanjutkan."
            );
        }
    }

    private void showHome() {
        homeScroll.setVisibility(View.VISIBLE);
        examPanel.setVisibility(View.GONE);
        finishPanel.setVisibility(View.GONE);
        connectionPanel.setVisibility(View.GONE);
    }

    private void showExam() {
        homeScroll.setVisibility(View.GONE);
        finishPanel.setVisibility(View.GONE);
        examPanel.setVisibility(View.VISIBLE);
        updateExamStatus();
    }

    /**
     * Safe exit:
     * 1) tandai sesi tidak aktif terlebih dahulu,
     * 2) hentikan loading,
     * 3) lepaskan Lock Task,
     * 4) pulihkan system UI,
     * 5) baru tampilkan halaman selesai.
     */
    private void completeExamAndUnlock() {
        prefs.edit()
                .putBoolean(KEY_EXAM_ACTIVE, false)
                .remove(KEY_PIN).remove("pin_failures").remove("pin_retry_after")
                .remove(KEY_START)
                .remove(KEY_LAST_URL)
                .remove(KEY_EXTERNAL)
                .apply();
        examActive = false;

        webView.stopLoading();
        hideConnectionPanel();
        stopLockTaskSafely();
        exitImmersiveMode();

        examPanel.setVisibility(View.GONE);
        homeScroll.setVisibility(View.GONE);
        finishPanel.setVisibility(View.VISIBLE);
    }

    private void teacherExitToDevice() {
        prefs.edit()
                .putBoolean(KEY_EXAM_ACTIVE, false)
                .remove(KEY_PIN).remove("pin_failures").remove("pin_retry_after")
                .remove(KEY_START)
                .remove(KEY_LAST_URL)
                .remove(KEY_EXTERNAL)
                .apply();
        examActive = false;

        webView.stopLoading();
        try { stopLockTask(); } catch (Exception ignored) { }
        exitImmersiveMode();
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(home);
        } catch (Exception ignored) { }
        finishAndRemoveTask();
    }

    private void teacherReturnHome() {
        prefs.edit()
                .putBoolean(KEY_EXAM_ACTIVE, false)
                .remove(KEY_PIN).remove("pin_failures").remove("pin_retry_after")
                .remove(KEY_START)
                .remove(KEY_LAST_URL)
                .remove(KEY_EXTERNAL)
                .apply();
        examActive = false;

        webView.stopLoading();
        hideConnectionPanel();
        stopLockTaskSafely();
        exitImmersiveMode();
        webView.loadUrl("about:blank");
        showHome();
        refreshReadiness();
    }


    private void showStudentHelp() {
        final float density = getResources().getDisplayMetrics().density;
        int pad = (int) (20 * density);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(pad, (int)(8*density), pad, (int)(8*density));

        TextView status = new TextView(this);
        status.setText(
                "Internet: " + (hasValidatedInternet() ? "Terhubung" : "Tidak terhubung") +
                "\nMode ujian: " + (examActive ? "Aktif" : "Tidak aktif") +
                "\nPakKom Exambro V" + BuildConfig.VERSION_NAME
        );
        status.setTextSize(14);
        status.setTextColor(getColor(R.color.muted));
        status.setPadding(0, 0, 0, (int)(14*density));
        panel.addView(status);

        Button refresh = createHelpButton("↻  REFRESH HALAMAN");
        Button connection = createHelpButton("●  CEK KONEKSI");
        Button info = createHelpButton("ⓘ  INFO APLIKASI");
        Button emergency = createHelpButton("⚠  KELUAR DARURAT");

        panel.addView(refresh);
        panel.addView(connection);
        panel.addView(info);
        panel.addView(emergency);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Bantuan Ujian")
                .setView(panel)
                .setNegativeButton("KEMBALI KE UJIAN", null)
                .create();

        refresh.setOnClickListener(v -> {
            dialog.dismiss();
            retryWeb();
        });

        connection.setOnClickListener(v -> {
            status.setText(
                    "Internet: " + (hasValidatedInternet()
                            ? "Terhubung dan tervalidasi ✓"
                            : "Belum terhubung/tervalidasi !") +
                    "\nMode ujian: " + (examActive ? "Aktif" : "Tidak aktif") +
                    "\nPakKom Exambro V" + BuildConfig.VERSION_NAME
            );
        });

        info.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Info PakKom Exambro")
                .setMessage( "Versi " + BuildConfig.VERSION_NAME + "\nAnti-screenshot: Aktif\nMode ujian: " +
                        (examActive ? "Aktif" : "Tidak aktif") +
                        "\n\nWeb utama: PakKom Exambro")
                .setPositiveButton("OK", null)
                .show());

        emergency.setOnClickListener(v -> {
            dialog.dismiss();
            showStudentEmergencyExit();
        });

        dialog.show();
    }

    private Button createHelpButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(14);
        button.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (int) (54 * getResources().getDisplayMetrics().density)
        );
        lp.setMargins(0, 0, 0, (int)(8 * getResources().getDisplayMetrics().density));
        button.setLayoutParams(lp);
        return button;
    }

    private void showStudentEmergencyExit() {
        if (!examActive) {
            Toast.makeText(this, "Mode ujian tidak sedang aktif.", Toast.LENGTH_SHORT).show();
            return;
        }

        final float density = getResources().getDisplayMetrics().density;
        int pad = (int)(18 * density);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(pad, (int)(4*density), pad, (int)(4*density));

        TextView info = new TextView(this);
        info.setText("Pilih alasan keluar darurat:");
        info.setTextSize(14);
        info.setTextColor(getColor(R.color.text));
        info.setPadding(0, 0, 0, (int)(12*density));
        panel.addView(info);

        String[] reasons = new String[] {
                "Aplikasi/halaman bermasalah",
                "Koneksi bermasalah",
                "Perangkat bermasalah",
                "Atas arahan guru",
                "Lainnya"
        };

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("⚠ Keluar Darurat")
                .setMessage("Memerlukan PIN guru. Gunakan hanya jika ujian tidak dapat dilanjutkan. Refresh halaman terlebih dahulu bila memungkinkan.")
                .setView(panel)
                .setNegativeButton("Batal", null)
                .create();

        for (String reason : reasons) {
            Button reasonButton = createHelpButton(reason);
            panel.addView(reasonButton);
            reasonButton.setOnClickListener(v -> {
                dialog.dismiss();
                confirmStudentEmergencyExit(reason);
            });
        }

        dialog.show();
    }

    private void confirmStudentEmergencyExit(String reason) {
        new AlertDialog.Builder(this)
                .setTitle("Konfirmasi Keluar Darurat")
                .setMessage("Ujian belum dinyatakan selesai.\n\nAlasan: " + reason +
                        "\n\nKeluar hanya jika Anda benar-benar tidak dapat melanjutkan ujian.")
                .setNegativeButton("Kembali", null)
                .setPositiveButton("Keluar Darurat", (d, w) -> requestTeacherPin(() -> studentEmergencyExit(reason))).show();
    }

    private void studentEmergencyExit(String reason) {
        prefs.edit()
                .putString("last_emergency_exit_reason", reason)
                .putLong("last_emergency_exit_time", System.currentTimeMillis())
                .putBoolean(KEY_EXAM_ACTIVE, false)
                .remove(KEY_PIN).remove("pin_failures").remove("pin_retry_after")
                .remove(KEY_START)
                .remove(KEY_LAST_URL)
                .remove(KEY_EXTERNAL)
                .apply();

        examActive = false;

        try {
            webView.stopLoading();
        } catch (Exception ignored) { }

        // Lepaskan Lock Task tanpa bergantung pada pemeriksaan state.
        // Beberapa perangkat tidak melaporkan state dengan konsisten.
        try {
            stopLockTask();
        } catch (Exception ignored) { }

        // Pulihkan system UI dan hapus flag fullscreen jika ada.
        try {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            exitImmersiveMode();
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        } catch (Exception ignored) { }

        Toast.makeText(
                this,
                "Keluar darurat: mode ujian dilepas. Segera laporkan kepada guru.",
                Toast.LENGTH_LONG
        ).show();

        // Beri Android waktu singkat untuk memulihkan navigation bar setelah stopLockTask.
        handler.postDelayed(() -> {
            try {
                Intent home = new Intent(Intent.ACTION_MAIN);
                home.addCategory(Intent.CATEGORY_HOME);
                home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(home);
            } catch (Exception ignored) { }

            try {
                finishAndRemoveTask();
            } catch (Exception e) {
                finish();
            }
        }, 350);
    }

    private void showTeacherMenu() {
        if (!examActive) {
            Toast.makeText(this, "Pengawas membuat PIN setelah siswa memilih ujian.", Toast.LENGTH_LONG).show();
            return;
        }
        requestTeacherPin(() -> {
            final String[] items = examActive && externalMode
                    ? new String[] {"Muat ulang halaman ujian", "Kembali ke beranda Exambro", "Keluar dari Exambro", "Akhiri sesi eksternal"}
                    : examActive
                    ? new String[] {
                        "Muat ulang halaman ujian",
                        "Kembali ke beranda Exambro",
                        "Keluar dari Exambro",
                        "Akhiri sesi ujian"
                    }
                    : new String[] {
                        "Tutup aplikasi"
                    };

            new AlertDialog.Builder(this)
                    .setTitle("Menu Guru")
                    .setItems(items, (dialog, which) -> {
                        if (!examActive) {
                            finishAndRemoveTask();
                            return;
                        }
                        if (which == 3) {
                            confirmTeacherAction("Akhiri sesi ujian?", "Pastikan jawaban telah dikirim pada website ujian. Exambro tidak dapat memverifikasi pengiriman jawaban eksternal.", this::completeExamAndUnlock);
                        } else if (which == 0) {
                            retryWeb();
                        } else if (which == 1) {
                            confirmTeacherAction(
                                    "Kembali ke Beranda?",
                                    "Mode ujian akan dilepas dan sesi Exambro di perangkat ini diakhiri.",
                                    this::teacherReturnHome
                            );
                        } else {
                            confirmTeacherAction(
                                    "Keluar dari Exambro?",
                                    "Mode ujian akan dilepas sebelum aplikasi ditutup.",
                                    this::teacherExitToDevice
                            );
                        }
                    })
                    .show();
        });
    }

    private void requestTeacherPin(Runnable onSuccess) {
        if (examActive) pinDialog(false, ignored -> onSuccess.run());
    }

    private EditText pinField(String label) {
        EditText field = new EditText(this);
        field.setHint(label);
        field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        field.setSaveEnabled(false);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(12)});
        return field;
    }

    private void pinDialog(boolean setup, java.util.function.Consumer<String> success) {
        String stored = prefs.getString(KEY_PIN, null);
        EditText pin = pinField("PIN pengawas");
        EditText repeat = pinField("Ulangi PIN");
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(18 * getResources().getDisplayMetrics().density);
        panel.setPadding(pad, 0, pad, 0);
        panel.addView(pin);
        if (setup) panel.addView(repeat);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(setup ? "Serahkan perangkat ke pengawas" : "Akses pengawas")
                .setMessage(setup ? "Pengawas wajib membuat PIN acak 8–12 angka untuk sesi ini. Simpan dengan aman. PIN tidak dapat direset saat ujian."
                        : "Masukkan PIN pengawas sesi ini.")
                .setView(panel)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Lanjut", null)
                .create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        Button submit = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        submit.setOnClickListener(v -> {
            long remaining = prefs.getLong("pin_retry_after", 0) - System.currentTimeMillis();
            if (!setup && remaining > 0 && remaining <= 60000) {
                pin.setError("Tunggu " + ((remaining + 999) / 1000) + " detik.");
                return;
            }
            String input = pin.getText().toString();
            if (!SessionPin.valid(input)) {
                pin.setError("Gunakan 8–12 angka.");
                return;
            }
            if (setup && !input.equals(repeat.getText().toString())) {
                repeat.setError("PIN tidak sama.");
                return;
            }
            pin.setText("");
            repeat.setText("");
            submit.setEnabled(false);
            submit.setText("Memproses…");
            pinWorker.execute(() -> {
                String result;
                try {
                    result = setup ? SessionPin.create(input)
                            : (SessionPin.matches(input, stored) ? stored : null);
                } catch (java.security.GeneralSecurityException error) {
                    result = "";
                }
                String record = result;
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing() || setup == examActive) return;
                    if (!setup && !java.util.Objects.equals(stored, prefs.getString(KEY_PIN, null))) return;
                    if (record == null) {
                        int failures = prefs.getInt("pin_failures", 0) + 1;
                        prefs.edit().putInt("pin_failures", failures)
                                .putLong("pin_retry_after", System.currentTimeMillis() + SessionPin.cooldown(failures)).apply();
                    }
                    if (!dialog.isShowing()) return;
                    if (record == null || record.isEmpty()) {
                        submit.setEnabled(true);
                        submit.setText("Lanjut");
                        pin.setError(record == null ? "PIN salah" : "Perangkat gagal memproses PIN");
                        return;
                    }
                    prefs.edit().remove("pin_retry_after").remove("pin_failures").apply();
                    dialog.dismiss();
                    success.accept(record);
                });
            });
        });
    }

    private void confirmTeacherAction(String title, String message, Runnable action) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Ya", (d, w) -> action.run())
                .show();
    }

    private void registerEmergencyTap() {
        logoTapCount++;
        handler.removeCallbacks(resetLogoTap);
        handler.postDelayed(resetLogoTap, 2500);

        if (logoTapCount >= 5) {
            logoTapCount = 0;
            handler.removeCallbacks(resetLogoTap);
            showTeacherMenu();
        }
    }

    private void tryStartLockTask() {
        try {
            startLockTask();
        } catch (Exception e) {
            Toast.makeText(
                    this,
                    "Screen pinning tidak dapat diaktifkan otomatis pada perangkat ini.",
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    private void stopLockTaskSafely() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null && am.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE) {
                stopLockTask();
            }
        } catch (Exception ignored) { }
    }

    private void enterImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
                View.SYSTEM_UI_FLAG_FULLSCREEN |
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        );
    }

    private void exitImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
    }

    private void refreshReadiness() {
        boolean internet = hasValidatedInternet();
        int battery = getBatteryPercent();
        boolean batteryOk = battery >= 15 || battery < 0;

        if (internet) {
            networkStatus.setText("✓ Internet terhubung dan tervalidasi");
            networkStatus.setTextColor(getColor(R.color.green));
        } else {
            networkStatus.setText("! Internet belum siap");
            networkStatus.setTextColor(getColor(R.color.amber));
        }

        if (battery < 0) {
            batteryStatus.setText("• Status baterai tidak tersedia");
            batteryStatus.setTextColor(getColor(R.color.muted));
        } else if (batteryOk) {
            batteryStatus.setText("✓ Baterai " + battery + "%");
            batteryStatus.setTextColor(getColor(R.color.green));
        } else {
            batteryStatus.setText("! Baterai rendah: " + battery + "%");
            batteryStatus.setTextColor(getColor(R.color.amber));
        }

        if (internet && batteryOk) {
            readinessSummary.setText("Perangkat siap digunakan.");
            readinessSummary.setTextColor(getColor(R.color.green));
            startButton.setEnabled(true);
            startButton.setAlpha(1f);
        } else {
            readinessSummary.setText(
                    !internet
                            ? "Hubungkan internet sebelum memulai."
                            : "Sebaiknya isi daya perangkat sebelum ujian."
            );
            readinessSummary.setTextColor(getColor(R.color.amber));
            startButton.setEnabled(internet); // baterai rendah memberi peringatan, tidak memblokir darurat.
            startButton.setAlpha(internet ? 1f : 0.55f);
        }
    }

    private boolean hasValidatedInternet() {
        if (connectivityManager == null) {
            connectivityManager =
                    (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        }
        if (connectivityManager == null) return false;

        Network network = connectivityManager.getActiveNetwork();
        if (network == null) return false;

        NetworkCapabilities caps = connectivityManager.getNetworkCapabilities(network);
        return caps != null
                && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private int getBatteryPercent() {
        try {
            BatteryManager bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
            if (bm == null) return -1;
            return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        } catch (Exception e) {
            return -1;
        }
    }

    private void updateExamStatus() {
        if (examStatus == null) return;
        if (hasValidatedInternet()) {
            examStatus.setText("● MODE UJIAN • ONLINE");
            examStatus.setTextColor(Color.parseColor("#78E09B"));
        } else {
            examStatus.setText("● MODE UJIAN • OFFLINE");
            examStatus.setTextColor(Color.parseColor("#FFC15A"));
        }
    }

    private void showConnectionPanel(String title, String message) {
        findViewById(R.id.connectionTitle);
        ((TextView) findViewById(R.id.connectionTitle)).setText(title);
        ((TextView) findViewById(R.id.connectionMessage)).setText(message);
        connectionPanel.setVisibility(View.VISIBLE);
    }

    private void hideConnectionPanel() {
        connectionPanel.setVisibility(View.GONE);
    }

    private void retryWeb() {
        if (!examActive) return;
        handler.removeCallbacks(recovery);
        if (!hasValidatedInternet()) {
            showConnectionPanel(
                    "Belum Ada Internet",
                    "Sambungkan perangkat ke internet. Sesi ujian tidak dihapus."
            );
            return;
        }

        connectionPanel.setVisibility(View.GONE);
        if (pageLoadedOnce && !mainFrameError && ExamNavigation.allowed(selectedUrl, webView.getUrl(), externalMode)) {
            webView.reload();
        } else {
            String lastUrl = prefs.getString(KEY_LAST_URL, EXAM_URL);
            if (ExamNavigation.allowed(selectedUrl, lastUrl, externalMode)) webView.loadUrl(lastUrl);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshReadiness();

        if (examActive) {
            enterImmersiveMode();
            updateExamStatus();
        }
    }

    @Override
    protected void onDestroy() {
        // Jangan otomatis melepas mode ujian di onDestroy.
        // Jika proses Android dihentikan, SharedPreferences mempertahankan sesi untuk recovery.
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) { }
        }

        pinWorker.shutdownNow();
        handler.removeCallbacksAndMessages(null);

        if (webView != null) {
            if (codeDialog != null) codeDialog.close();
            webView.destroy();
        }

        super.onDestroy();
    }

}
