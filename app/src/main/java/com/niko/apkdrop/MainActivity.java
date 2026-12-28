package com.niko.apkdrop;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import java.io.FileInputStream;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.widget.LinearLayout;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends AppCompatActivity {
    private static final String APK = "application/vnd.android.package-archive";
    private static final String VENDING = "com.android.vending";
    private static final String MICROG_ACTION = "org.microg.vending.action.INSTALL_PACKAGE";
    private static final String XAPK = "application/xapk-package-archive";
    private static final String APKM = "application/x-apkm";
    private static final String ZIP = "application/zip";
    private static final String[] MIMES = {APK, XAPK, APKM, ZIP, "application/octet-stream"};
    private static final String SPLIT_DONE = "com.niko.apkdrop.SPLIT_DONE";
    private static final int PICK = 1, RUN = 2, EXPORT = 3, SAVE = 4, STORAGE = 5;
    private final List<Uri> queue = new ArrayList<>();
    private int total;
    private String exportKind;
    private String lastPackage, lastVersion, lastSha, lastFile;
    private Uri apk;
    private TextView status;
    private File pendingSave;
    private final List<File> obb = new ArrayList<>();
    private boolean obbWaiting;
    private SharedPreferences prefs;
    private MaterialButton filling;
    private ClipDrawable fill;
    private ObjectAnimator sweep;
    private boolean busy;
    private static final int[] MODES = {AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            AppCompatDelegate.MODE_NIGHT_NO, AppCompatDelegate.MODE_NIGHT_YES};

    @Override
    protected void onCreate(Bundle state) {
        prefs = getPreferences(MODE_PRIVATE);
        AppCompatDelegate.setDefaultNightMode(MODES[prefs.getInt("theme", 0)]);
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 31 && prefs.getBoolean("dynamic", true)) {
            getTheme().applyStyle(com.google.android.material.R.style.ThemeOverlay_Material3_DynamicColors_DayNight, true);
        }
        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        if (night && prefs.getBoolean("black", false)) getTheme().applyStyle(R.style.PureBlack, true);
        setContentView(R.layout.main);
        findViewById(R.id.root).setBackground(new Backdrop(shapes()));
        pastel();
        androidx.core.view.WindowInsetsControllerCompat ctl =
                new androidx.core.view.WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        ctl.setAppearanceLightStatusBars(!night);
        ctl.setAppearanceLightNavigationBars(!night);
        linkHint();
        status = findViewById(R.id.status);
        status.setText(getString(R.string.no_apk_yet) + "\n" + microgInfo());
        action(R.id.pick, () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, MIMES)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), PICK));
        action(R.id.installer, this::pickInstaller);
        action(R.id.microg, this::triggerMicrog);
        action(R.id.settings, this::showSettings);
        action(R.id.extract, this::saveInstalled);
        action(R.id.log, this::showLog);
        IntentFilter filter = new IntentFilter(SPLIT_DONE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(splitResult, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(splitResult, filter);
        }
        showWhatsNew();
        String saved = state == null ? null : state.getString("apk");
        if (state == null && restoreQueue()) {
            // the saved batch continues on its own
        } else if (saved != null) setApk(Uri.parse(saved));
        else if (state == null && Intent.ACTION_VIEW.equals(getIntent().getAction())) setApk(getIntent().getData());
        else if (state == null && Intent.ACTION_SEND.equals(getIntent().getAction())) {
            setApk(getIntent().getParcelableExtra(Intent.EXTRA_STREAM));
        }
    }

    /** Shows the changelog once after an update, not on the first install. */
    private void showWhatsNew() {
        int now;
        try {
            PackageInfo p = getPackageManager().getPackageInfo(getPackageName(), 0);
            now = Build.VERSION.SDK_INT >= 28 ? (int) p.getLongVersionCode() : p.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return;
        }
        int seen = prefs.getInt("seen", 0);
        if (seen == now) return;
        prefs.edit().putInt("seen", now).apply();
        if (seen == 0) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.changelog_title)
                .setMessage(R.string.changelog_body)
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private int[] shapes() {
        int[] attrs = {com.google.android.material.R.attr.colorPrimaryContainer,
                com.google.android.material.R.attr.colorSecondaryContainer,
                com.google.android.material.R.attr.colorTertiaryContainer,
                android.R.attr.colorBackground};
        int[] out = new int[attrs.length];
        TypedArray a = getTheme().obtainStyledAttributes(attrs);
        for (int i = 0; i < out.length; i++) out[i] = a.getColor(i, 0);
        a.recycle();
        return out;
    }

    /** Makes AntiSplit-M in the bottom note a link to its GitHub page. */
    private void linkHint() {
        final String url = "https://github.com/AbdurazaaqMohammed/AntiSplit-M";
        TextView hint = findViewById(R.id.hint);
        android.text.SpannableString text =
                new android.text.SpannableString(hint.getText().toString());
        int start = text.toString().indexOf("AntiSplit-M");
        if (start < 0) return;
        int end = start + "AntiSplit-M".length();
        android.text.style.ClickableSpan link = new android.text.style.ClickableSpan() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            }
        };
        text.setSpan(link, start, end, 0);
        text.setSpan(new android.text.style.UnderlineSpan(), start, end, 0);
        hint.setText(text);
        hint.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
    }

    private static int mix(int from, int to, float t) {
        int a = Math.round(((from >> 24) & 0xFF) * (1 - t) + ((to >> 24) & 0xFF) * t);
        int r = Math.round(((from >> 16) & 0xFF) * (1 - t) + ((to >> 16) & 0xFF) * t);
        int g = Math.round(((from >> 8) & 0xFF) * (1 - t) + ((to >> 8) & 0xFF) * t);
        int b = Math.round((from & 0xFF) * (1 - t) + (to & 0xFF) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** Softens the Material You container colors so the buttons look pastel. */
    private void pastel() {
        int[] attrs = {com.google.android.material.R.attr.colorPrimaryContainer,
                com.google.android.material.R.attr.colorSecondaryContainer,
                com.google.android.material.R.attr.colorOnPrimaryContainer,
                com.google.android.material.R.attr.colorOnSecondaryContainer,
                android.R.attr.colorBackground};
        int[] c = new int[attrs.length];
        TypedArray a = getTheme().obtainStyledAttributes(attrs);
        for (int i = 0; i < c.length; i++) c[i] = a.getColor(i, 0);
        a.recycle();
        int softPrimary = mix(c[0], c[4], 0.45f);
        int softSecondary = mix(c[1], c[4], 0.45f);
        tint(R.id.pick, softPrimary, c[2]);
        tint(R.id.microg, softPrimary, c[2]);
        tint(R.id.installer, softSecondary, c[3]);
        tint(R.id.settings, softSecondary, c[3]);
        tint(R.id.extract, softSecondary, c[3]);
        tint(R.id.log, softSecondary, c[3]);
    }

    private void tint(int id, int background, int foreground) {
        MaterialButton b = findViewById(id);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(background));
        b.setTextColor(foreground);
    }

    private void action(int id, Runnable task) {
        MaterialButton b = findViewById(id);
        SpringAnimation x = spring(b, DynamicAnimation.SCALE_X);
        SpringAnimation y = spring(b, DynamicAnimation.SCALE_Y);
        b.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                if (prefs.getBoolean("haptics", true)) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (prefs.getBoolean("bounce", true)) { x.animateToFinalPosition(0.9f); y.animateToFinalPosition(0.9f); }
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                x.animateToFinalPosition(1f);
                y.animateToFinalPosition(1f);
            }
            return false;
        });
        b.setOnClickListener(v -> { if (!busy) task.run(); });
    }

    private SpringAnimation spring(View v, DynamicAnimation.ViewProperty property) {
        SpringAnimation a = new SpringAnimation(v, property, 1f);
        a.getSpring().setStiffness(SpringForce.STIFFNESS_MEDIUM)
                .setDampingRatio(SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY);
        return a;
    }

    private void startFill(int id, boolean loop) {
        stopFill();
        busy = true;
        filling = findViewById(id);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor((filling.getCurrentTextColor() & 0x00FFFFFF) | 0x40000000);
        shape.setCornerRadius(32 * getResources().getDisplayMetrics().density);
        fill = new ClipDrawable(shape, Gravity.START, ClipDrawable.HORIZONTAL);
        filling.setForeground(fill);
        if (loop) {
            sweep = ObjectAnimator.ofInt(fill, "level", 0, 10000).setDuration(1200);
            sweep.setRepeatCount(ValueAnimator.INFINITE);
            sweep.start();
        }
    }

    private void stopFill() {
        busy = false;
        if (sweep != null) sweep.cancel();
        if (filling != null) filling.setForeground(null);
        sweep = null;
        filling = null;
    }

    private void showSettings() {
        BottomSheetDialog sheet = new BottomSheetDialog(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        MaterialButton theme = new MaterialButton(this);
        theme.setText(getString(R.string.theme, themeName(prefs.getInt("theme", 0))));
        theme.setOnClickListener(v -> {
            int next = (prefs.getInt("theme", 0) + 1) % 3;
            prefs.edit().putInt("theme", next).apply();
            sheet.dismiss();
            AppCompatDelegate.setDefaultNightMode(MODES[next]);
        });
        box.addView(theme);
        toggle(box, sheet, R.string.dynamic_colors, "dynamic", true, true);
        toggle(box, sheet, R.string.pure_black, "black", false, true);
        toggle(box, sheet, R.string.bouncy, "bounce", true, false);
        toggle(box, sheet, R.string.haptics, "haptics", true, false);
        toggle(box, sheet, R.string.auto_trigger, "auto", false, false);
        MaterialButton export = new MaterialButton(this);
        export.setText(R.string.export_list);
        export.setOnClickListener(v -> { sheet.dismiss(); exportList(); });
        box.addView(export);
        MaterialButton help = new MaterialButton(this);
        help.setText(R.string.microg_help);
        help.setOnClickListener(v -> { sheet.dismiss(); showMicrogHelp(); });
        box.addView(help);
        sheet.setContentView(box);
        sheet.show();
    }

    private String themeName(int index) {
        return getString(index == 1 ? R.string.theme_light
                : index == 2 ? R.string.theme_dark : R.string.theme_system);
    }

    private void toggle(LinearLayout box, BottomSheetDialog sheet, int label, String key,
                        boolean fallback, boolean restyles) {
        MaterialSwitch s = new MaterialSwitch(this);
        s.setText(label);
        s.setMinHeight((int) (56 * getResources().getDisplayMetrics().density));
        s.setChecked(prefs.getBoolean(key, fallback));
        s.setOnCheckedChangeListener((v, on) -> {
            prefs.edit().putBoolean(key, on).apply();
            if (restyles) { sheet.dismiss(); recreate(); }
        });
        box.addView(s);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (apk != null) out.putString("apk", apk.toString());
    }

    private void setApk(Uri uri) {
        setApk(uri, "");
    }

    private void setApk(Uri uri, String prefix) {
        if (uri == null) return;
        apk = uri;
        lastFile = uri.getLastPathSegment();
        lastPackage = lastVersion = lastSha = null;
        String type = mimeOf(uri);
        if (!APK.equals(type)) {
            findViewById(R.id.microg).setVisibility(View.GONE);
            status.setText(prefix + getString(R.string.picked, lastFile) + "\n"
                    + getString(R.string.archive_picked, type) + "\n" + microgInfo());
            askSplits(uri, prefix);
            return;
        }
        status.setText(prefix + getString(R.string.picked, lastFile) + "\n"
                + getString(R.string.checking) + "\n" + microgInfo());
        findViewById(R.id.microg).setVisibility(View.VISIBLE);
        new Thread(() -> {
            String text = inspect(uri);
            runOnUiThread(() -> status.setText(prefix + getString(R.string.picked, lastFile)
                    + "\n" + text + "\n" + microgInfo()));
        }).start();
    }

    private static String mimeByName(String name) {
        String n = name == null ? "" : name.toLowerCase(java.util.Locale.US);
        if (n.endsWith(".xapk")) return XAPK;
        if (n.endsWith(".apkm")) return APKM;
        if (n.endsWith(".apks") || n.endsWith(".zip")) return ZIP;
        return APK;
    }

    private String mimeOf(Uri uri) {
        String byName = mimeByName(uri.getLastPathSegment());
        if (!APK.equals(byName)) return byName;
        try {
            String type = getContentResolver().getType(uri);
            if (XAPK.equals(type) || APKM.equals(type) || ZIP.equals(type)) return type;
        } catch (Exception ignored) {
            // the grant may be gone; treat the file as a plain apk
        }
        return APK;
    }

    private void setQueue(List<Uri> uris) {
        queue.clear();
        total = uris.size();
        queue.addAll(uris);
        next();
    }

    /** Keeps the batch in the prefs, so a restart does not lose it. */
    private void saveQueue() {
        StringBuilder sb = new StringBuilder();
        for (Uri u : queue) sb.append(u).append('\n');
        prefs.edit().putString("queue", sb.toString()).putInt("total", total).apply();
    }

    private boolean restoreQueue() {
        String savedQueue = prefs.getString("queue", "");
        if (savedQueue == null || savedQueue.isEmpty()) return false;
        List<Uri> uris = new ArrayList<>();
        for (String line : savedQueue.split("\n")) if (!line.isEmpty()) uris.add(Uri.parse(line));
        if (uris.isEmpty()) return false;
        queue.clear();
        queue.addAll(uris);
        total = prefs.getInt("total", uris.size());
        status.setText(R.string.batch_restored);
        next();
        return true;
    }

    private void next() {
        if (queue.isEmpty()) { saveQueue(); return; }
        Uri uri = queue.remove(0);
        saveQueue();
        String prefix = total > 1 ? getString(R.string.file_of, total - queue.size(), total) : "";
        setApk(uri, prefix);
        if (prefs.getBoolean("auto", false)) triggerMicrog();
    }

    private String inspect(Uri uri) {
        File copy = new File(getCacheDir(), "inspect.apk");
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) return getString(R.string.cannot_read_file);
            try (OutputStream out = new FileOutputStream(copy)) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) != -1; ) out.write(buf, 0, n);
            }
        } catch (Exception e) {
            return getString(R.string.cannot_read_file_reason, e.toString());
        }
        PackageManager pm = getPackageManager();
        String path = copy.getAbsolutePath();
        int flags = Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo info = Build.VERSION.SDK_INT >= 33
                ? pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(flags))
                : pm.getPackageArchiveInfo(path, flags);
        long size = copy.length();
        String abis = abisOf(copy);
        copy.delete();
        if (info == null) {
            return getString(R.string.no_package_info);
        }
        lastPackage = info.packageName;
        lastVersion = info.versionName + " (" + info.versionCode + ")";
        StringBuilder out = new StringBuilder();
        out.append(lastPackage).append(' ').append(lastVersion).append('\n');
        out.append(getString(R.string.size,
                String.format(java.util.Locale.US, "%.1f", size / 1048576f))).append('\n');
        if (info.applicationInfo != null) {
            out.append(getString(R.string.sdk, info.applicationInfo.minSdkVersion,
                    info.applicationInfo.targetSdkVersion)).append('\n');
        }
        out.append(getString(R.string.abis, abis)).append('\n');
        String[] perms = info.requestedPermissions;
        if (perms != null && perms.length > 0) {
            int shown = Math.min(perms.length, 8);
            StringBuilder names = new StringBuilder();
            for (int i = 0; i < shown; i++) {
                String p = perms[i];
                names.append(i == 0 ? "" : ", ").append(p.substring(p.lastIndexOf('.') + 1));
            }
            if (perms.length > shown) names.append(getString(R.string.more, perms.length - shown));
            out.append(getString(R.string.permissions, perms.length, names.toString()));
            out.append('\n');
        }
        Signature[] certs = Build.VERSION.SDK_INT >= 28 && info.signingInfo != null
                ? info.signingInfo.getApkContentsSigners() : info.signatures;
        if (certs == null || certs.length == 0) {
            out.append(getString(R.string.signer_unknown));
            return out.toString();
        }
        lastSha = sha256(certs[0]);
        out.append(getString(R.string.signer, holder(certs[0]))).append('\n');
        out.append(getString(R.string.sha256, lastSha)).append('\n');
        out.append(compareWithInstalled(certs));
        String older = versionWarning(info.versionCode);
        if (older != null) out.append('\n').append(older);
        return out.toString();
    }

    private String holder(Signature cert) {
        try {
            X509Certificate x = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new java.io.ByteArrayInputStream(cert.toByteArray()));
            return x.getSubjectX500Principal().getName();
        } catch (Exception e) {
            return getString(R.string.unknown_value);
        }
    }

    private static String sha256(Signature cert) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(cert.toByteArray());
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (Exception e) {
            return "unknown";
        }
    }

    private Signature[] installedCerts(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            if (Build.VERSION.SDK_INT >= 28) {
                PackageInfo p = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
                SigningInfo info = p.signingInfo;
                if (info == null) return null;
                return info.hasMultipleSigners()
                        ? info.getApkContentsSigners()
                        : info.getSigningCertificateHistory();
            }
            PackageInfo p = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
            return p.signatures;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private String compareWithInstalled(Signature[] apkCerts) {
        Signature[] old = installedCerts(lastPackage);
        if (old == null || old.length == 0) return getString(R.string.not_installed);
        for (Signature a : apkCerts) {
            for (Signature b : old) {
                if (a.equals(b)) return getString(R.string.signer_matches);
            }
        }
        return getString(R.string.signer_differs);
    }

    private void addLog(String result) {
        String when = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                .format(new java.util.Date());
        String row = when + '\t' + nz(lastPackage) + '\t' + nz(lastVersion) + '\t'
                + nz(lastSha) + '\t' + nz(lastFile) + '\t' + result + '\t' + (apk == null ? "" : apk.toString());
        String log = prefs.getString("log", "");
        if (log.length() > 200000) log = log.substring(log.length() - 100000);
        prefs.edit().putString("log", log + row + '\n').apply();
    }

    private static String nz(String s) { return s == null ? "" : s; }

    private List<String[]> logRows() {
        List<String[]> rows = new ArrayList<>();
        for (String line : prefs.getString("log", "").split("\n")) {
            if (line.isEmpty()) continue;
            String[] parts = line.split("\t", -1);
            String[] row = new String[7];
            for (int i = 0; i < 7; i++) row[i] = i < parts.length ? parts[i] : "";
            row[6] = "null".equals(row[6]) ? "" : row[6];
            rows.add(row);
        }
        return rows;
    }

    private void exportList() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.export_list)
                .setItems(new String[]{"JSON", "CSV"}, (d, which) -> {
                    exportKind = which == 0 ? "json" : "csv";
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType(which == 0 ? "application/json" : "text/csv")
                            .putExtra(Intent.EXTRA_TITLE, "apkdrop-installs." + exportKind), EXPORT);
                })
                .show();
    }

    private String exportBody() {
        List<String[]> rows = logRows();
        StringBuilder out = new StringBuilder();
        if ("json".equals(exportKind)) {
            out.append("[\n");
            for (int i = 0; i < rows.size(); i++) {
                String[] r = rows.get(i);
                out.append("  {\"when\":").append(json(r[0]))
                        .append(",\"package\":").append(json(r[1]))
                        .append(",\"version\":").append(json(r[2]))
                        .append(",\"signer_sha256\":").append(json(r[3]))
                        .append(",\"file\":").append(json(r[4]))
                        .append(",\"result\":").append(json(r[5])).append('}');
                out.append(i + 1 < rows.size() ? ",\n" : "\n");
            }
            out.append("]\n");
        } else {
            out.append("when,package,version,signer_sha256,file,result\n");
            for (String[] r : rows) {
                out.append(csv(r[0])).append(',').append(csv(r[1])).append(',').append(csv(r[2]))
                        .append(',').append(csv(r[3])).append(',').append(csv(r[4])).append(',')
                        .append(csv(r[5])).append('\n');
            }
        }
        return out.toString();
    }

    private static String json(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String csv(String s) {
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    private String microgInfo() {
        try {
            PackageManager pm = getPackageManager();
            pm.getActivityInfo(new ComponentName(VENDING, "org.microg.vending.installer.AppInstallActivity"),
                    PackageManager.MATCH_DISABLED_COMPONENTS);
            PackageInfo p = pm.getPackageInfo(VENDING, 0);
            return getString(R.string.microg_found, p.versionName);
        } catch (PackageManager.NameNotFoundException e) {
            return getString(R.string.microg_missing);
        }
    }

    private void triggerMicrog() {
        if (apk == null) { status.setText(R.string.pick_first); return; }
        if (!APK.equals(mimeOf(apk))) {
            status.setText(R.string.microg_apk_only);
            return;
        }
        for (int variant = 0; variant < 3; variant++) {
            Intent i = new Intent(MICROG_ACTION).setPackage(VENDING);
            if (variant == 0) i.setDataAndType(apk, APK);
            else if (variant == 1) i.setData(apk);
            List<ResolveInfo> found = getPackageManager().queryIntentActivities(i, 0);
            if (found.isEmpty()) continue;
            i.setComponent(new ComponentName(VENDING, found.get(0).activityInfo.name));
            i.setClipData(ClipData.newRawUri("apk", apk));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            run(i);
            return;
        }
        status.setText(getString(R.string.no_microg_handler, microgInfo()));
        showMicrogHelp();
    }

    private void pickInstaller() {
        if (apk == null) { status.setText(R.string.pick_first); return; }
        if (!askInstallPermission()) return;
        Map<String, Intent> targets = new LinkedHashMap<>();
        for (String action : new String[]{Intent.ACTION_VIEW, Intent.ACTION_INSTALL_PACKAGE}) {
            Intent base = new Intent(action).setDataAndType(apk, mimeOf(apk))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            base.setClipData(ClipData.newRawUri("package", apk));
            for (ResolveInfo r : getPackageManager().queryIntentActivities(base, PackageManager.MATCH_ALL)) {
                if (r.activityInfo.packageName.equals(getPackageName())) continue;
                ComponentName c = new ComponentName(r.activityInfo.packageName, r.activityInfo.name);
                String label = r.loadLabel(getPackageManager()) + "\n" + c.flattenToShortString();
                targets.put(label, new Intent(base).setComponent(c));
            }
        }
        if (targets.isEmpty()) { status.setText(R.string.no_installer); return; }
        List<String> labels = new ArrayList<>(targets.keySet());
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.pick_installer_title)
                .setItems(labels.toArray(new String[0]), (d, n) -> run(targets.get(labels.get(n))))
                .show();
    }

    private void run(Intent i) {
        try {
            status.setText(getString(R.string.opening, i.getComponent().flattenToShortString()));
            startFill(filling == null && MICROG_ACTION.equals(i.getAction()) ? R.id.microg : R.id.installer, true);
            startActivityForResult(i, RUN);
        } catch (RuntimeException e) {
            stopFill();
            status.setText(getString(R.string.failed, e.toString()));
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK && result == RESULT_OK && data != null) {
            List<Uri> uris = new ArrayList<>();
            ClipData clip = data.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    if (clip.getItemAt(i).getUri() != null) uris.add(clip.getItemAt(i).getUri());
                }
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            for (Uri uri : uris) {
                try {
                    getContentResolver().takePersistableUriPermission(uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {
                    // some pickers do not offer a lasting grant
                }
            }
            if (!uris.isEmpty()) setQueue(uris);
        }
        if (request == RUN) {
            stopFill();
            String name = resultName(result);
            addLog(name);
            if (queue.isEmpty()) {
                status.setText(getString(R.string.result_done, name));
            }
            next();
        }
        if (request == EXPORT) {
            if (result != RESULT_OK || data == null || data.getData() == null) {
                status.setText(R.string.export_cancelled);
                return;
            }
            try (OutputStream out = getContentResolver().openOutputStream(data.getData())) {
                if (out == null) { status.setText(R.string.export_no_file); return; }
                out.write(exportBody().getBytes(StandardCharsets.UTF_8));
                status.setText(getString(R.string.exported, logRows().size(), exportKind.toUpperCase(java.util.Locale.US)));
            } catch (Exception e) {
                status.setText(getString(R.string.export_failed, e.toString()));
            }
        }
        if (request == SAVE) {
            if (result != RESULT_OK || data == null || data.getData() == null || pendingSave == null) {
                status.setText(R.string.save_cancelled);
                return;
            }
            try (InputStream in = new FileInputStream(pendingSave);
                 OutputStream out = getContentResolver().openOutputStream(data.getData())) {
                if (out == null) { status.setText(R.string.save_no_file); return; }
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) != -1; ) out.write(buf, 0, n);
                status.setText(getString(R.string.saved, pendingSave.getName()));
            } catch (Exception e) {
                status.setText(getString(R.string.save_failed, e.toString()));
            } finally {
                pendingSave.delete();
                pendingSave = null;
            }
        }
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(splitResult);
        } catch (Exception ignored) {
            // not registered
        }
        super.onDestroy();
    }

    // ---- split archives -------------------------------------------------
    private void askSplits(Uri uri, String prefix) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.split_title)
                .setMessage(R.string.split_ask)
                .setPositiveButton(R.string.install, (d, w) -> installSplits(uri, prefix))
                .setNegativeButton(R.string.cancel, (d, w) -> status.setText(prefix
                        + getString(R.string.split_left, lastFile, mimeOf(uri))))
                .show();
    }

    private void installSplits(Uri uri, String prefix) {
        if (busy) return;
        if (!askInstallPermission()) return;
        status.setText(prefix + getString(R.string.reading, lastFile));
        startFill(R.id.installer, true);
        new Thread(() -> {
            List<File> parts = new ArrayList<>();
            String error = null;
            try {
                parts = unzipSplits(uri);
            } catch (Exception e) {
                error = e.toString();
            }
            final List<File> found = parts;
            final String err = error;
            runOnUiThread(() -> {
                if (err != null) { stopFill(); status.setText(prefix + getString(R.string.split_cannot_read, err)); return; }
                String problem = describeSplits(found);
                if (problem != null) { stopFill(); status.setText(prefix + problem); return; }
                startSession(found, prefix);
            });
        }).start();
    }

    private boolean askInstallPermission() {
        if (getPackageManager().canRequestPackageInstalls()) return true;
        status.setText(R.string.allow_installs);
        startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + getPackageName())));
        return false;
    }

    /** Checks the unpacked parts and puts the base apk first. Returns null when all is well. */
    private String describeSplits(List<File> parts) {
        if (parts.isEmpty()) return getString(R.string.split_no_parts);
        File base = null;
        PackageInfo baseInfo = null;
        List<File> splits = new ArrayList<>();
        List<File> unknown = new ArrayList<>();
        String pkg = null;
        for (File part : parts) {
            PackageInfo info = archiveInfo(part);
            if (info == null) { unknown.add(part); continue; }
            if (pkg == null) pkg = info.packageName;
            else if (!pkg.equals(info.packageName)) {
                return getString(R.string.split_two_apps, pkg, info.packageName);
            }
            if (info.splitNames != null && info.splitNames.length > 0) splits.add(part);
            else if (base == null) { base = part; baseInfo = info; }
            else unknown.add(part);
        }
        if (base == null) return getString(R.string.split_no_base);
        parts.clear();
        parts.add(base);
        parts.addAll(splits);
        parts.addAll(unknown);
        lastPackage = pkg;
        lastVersion = nz(baseInfo.versionName) + " (" + baseInfo.versionCode + ")";
        Signature[] certs = baseInfo.signingInfo != null
                ? baseInfo.signingInfo.getApkContentsSigners() : baseInfo.signatures;
        lastSha = certs != null && certs.length > 0 ? sha256(certs[0]) : null;
        return null;
    }

    private PackageInfo archiveInfo(File apk) {
        try {
            int flags = Build.VERSION.SDK_INT >= 28
                    ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
            return getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        } catch (Exception e) {
            return null;
        }
    }

    /** Unpacks the .apk parts and the OBB data of an archive. */
    private List<File> unzipSplits(Uri uri) throws Exception {
        File dir = new File(getCacheDir(), "splits");
        File obbDir = new File(getCacheDir(), "obb");
        clear(dir);
        clear(obbDir);
        if (!dir.exists() && !dir.mkdirs()) throw new Exception(getString(R.string.no_work_folder));
        List<File> parts = new ArrayList<>();
        obb.clear();
        InputStream raw = getContentResolver().openInputStream(uri);
        if (raw == null) throw new Exception(getString(R.string.cannot_read_file));
        try (java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(raw)) {
            byte[] buf = new byte[65536];
            for (java.util.zip.ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                if (e.isDirectory()) continue;
                String name = new File(e.getName()).getName();
                String lower = name.toLowerCase(java.util.Locale.US);
                if (lower.endsWith(".obb")) {
                    if (!obbDir.exists() && !obbDir.mkdirs()) continue;
                    File data = free(obbDir, name);
                    try (OutputStream out = new FileOutputStream(data)) {
                        for (int read; (read = zip.read(buf)) != -1; ) out.write(buf, 0, read);
                    }
                    obb.add(data);
                    continue;
                }
                if (!lower.endsWith(".apk")) continue;
                File part = free(dir, name);
                try (OutputStream out = new FileOutputStream(part)) {
                    for (int read; (read = zip.read(buf)) != -1; ) out.write(buf, 0, read);
                }
                parts.add(part);
            }
        }
        return parts;
    }

    private static void clear(File dir) {
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) f.delete();
    }

    private static File free(File dir, String name) {
        File file = new File(dir, name);
        int n = 1;
        while (file.exists()) file = new File(dir, n++ + "_" + name);
        return file;
    }

    // ---- OBB data from an .xapk ------------------------------------------
    private boolean hasStorage() {
        if (Build.VERSION.SDK_INT >= 30) return android.os.Environment.isExternalStorageManager();
        return checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestStorage() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (RuntimeException e) {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
            status.append("\n" + getString(R.string.allow_all_files));
        } else {
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, STORAGE);
        }
    }

    /** Copies the OBB data of the last archive into Android/obb/<package>. */
    private void copyObb() {
        if (obb.isEmpty() || lastPackage == null) return;
        if (!hasStorage()) {
            obbWaiting = true;
            requestStorage();
            return;
        }
        obbWaiting = false;
        status.append("\n" + getString(R.string.copying_obb));
        final String pkg = lastPackage;
        final List<File> files = new ArrayList<>(obb);
        new Thread(() -> {
            File dir = new File(android.os.Environment.getExternalStorageDirectory(),
                    "Android/obb/" + pkg);
            int done = 0;
            String error = null;
            try {
                if (!dir.exists() && !dir.mkdirs()) throw new Exception(getString(R.string.no_work_folder));
                for (File data : files) {
                    copy(data, new File(dir, data.getName()));
                    done++;
                }
            } catch (Exception e) {
                error = e.toString();
            }
            final int copied = done;
            final String err = error;
            runOnUiThread(() -> {
                obb.clear();
                status.append("\n" + (err == null
                        ? getString(R.string.obb_copied, copied, pkg)
                        : getString(R.string.obb_failed, err)));
            });
        }).start();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == STORAGE && obbWaiting && hasStorage()) copyObb();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (obbWaiting && hasStorage()) copyObb();
    }

    private void startSession(List<File> parts, String prefix) {
        PackageInstaller pi = getPackageManager().getPackageInstaller();
        int id = -1;
        try {
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            id = pi.createSession(params);
            try (PackageInstaller.Session s = pi.openSession(id)) {
                for (File part : parts) {
                    try (OutputStream out = s.openWrite(part.getName(), 0, part.length());
                         InputStream in = new FileInputStream(part)) {
                        byte[] buf = new byte[65536];
                        for (int n; (n = in.read(buf)) != -1; ) out.write(buf, 0, n);
                        s.fsync(out);
                    }
                }
                PendingIntent done = PendingIntent.getBroadcast(this, id, new Intent(SPLIT_DONE),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
                s.commit(done.getIntentSender());
            }
            status.setText(prefix + getString(R.string.split_sent, parts.size()));
        } catch (Exception e) {
            if (id != -1) {
                try { pi.abandonSession(id); } catch (Exception ignored) { /* nothing left to clean */ }
            }
            stopFill();
            status.setText(prefix + getString(R.string.split_failed, e.toString()));
        }
    }

    private final BroadcastReceiver splitResult = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            int code = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (code == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent ask = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (ask == null) return;
                try {
                    startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (RuntimeException e) {
                    stopFill();
                    status.setText(R.string.split_from_notification);
                }
                return;
            }
            stopFill();
            boolean ok = code == PackageInstaller.STATUS_SUCCESS;
            String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            String name = ok ? "1 (success)" : "failed (" + code + ")";
            lastFile = lastFile == null ? getString(R.string.split_file) : lastFile;
            addLog(name);
            status.setText(getString(R.string.split_result, name) + (ok || msg == null ? "" : "\n" + msg));
            if (ok) copyObb();
        }
    };

    // ---- save an installed APK ------------------------------------------
    private void saveInstalled() {
        android.widget.EditText input = new android.widget.EditText(this);
        input.setHint(R.string.save_hint);
        if (lastPackage != null) input.setText(lastPackage);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.save_title)
                .setMessage(R.string.save_text)
                .setView(input)
                .setPositiveButton(R.string.save, (d, w) -> prepareInstalled(input.getText().toString().trim()))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void prepareInstalled(String pkg) {
        if (pkg.isEmpty()) { status.setText(R.string.type_package); return; }
        status.setText(getString(R.string.reading, pkg));
        new Thread(() -> {
            File out = null;
            String error = null;
            String title = pkg + ".apk";
            try {
                PackageInfo p = getPackageManager().getPackageInfo(pkg, 0);
                List<String> paths = new ArrayList<>();
                paths.add(p.applicationInfo.sourceDir);
                if (p.applicationInfo.splitSourceDirs != null) {
                    for (String split : p.applicationInfo.splitSourceDirs) paths.add(split);
                }
                File dir = new File(getCacheDir(), "save");
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) f.delete();
                if (!dir.exists() && !dir.mkdirs()) throw new Exception(getString(R.string.no_work_folder));
                String base = pkg + "-" + p.versionName;
                if (paths.size() == 1) {
                    title = base + ".apk";
                    out = new File(dir, title);
                    copy(new File(paths.get(0)), out);
                } else {
                    title = base + ".apks";
                    out = new File(dir, title);
                    try (java.util.zip.ZipOutputStream zip =
                                 new java.util.zip.ZipOutputStream(new FileOutputStream(out))) {
                        for (String path : paths) {
                            File f = new File(path);
                            zip.putNextEntry(new java.util.zip.ZipEntry(f.getName()));
                            try (InputStream in = new FileInputStream(f)) {
                                byte[] buf = new byte[65536];
                                for (int n; (n = in.read(buf)) != -1; ) zip.write(buf, 0, n);
                            }
                            zip.closeEntry();
                        }
                    }
                }
            } catch (Exception e) {
                error = e.toString();
            }
            final File file = out;
            final String err = error;
            final String name = title;
            runOnUiThread(() -> {
                if (file == null) { status.setText(getString(R.string.cannot_read_pkg, pkg, err)); return; }
                pendingSave = file;
                status.setText(getString(R.string.choose_where, name));
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/octet-stream")
                        .putExtra(Intent.EXTRA_TITLE, name), SAVE);
            });
        }).start();
    }

    private static void copy(File from, File to) throws Exception {
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) != -1; ) out.write(buf, 0, n);
        }
    }

    // ---- install log -----------------------------------------------------
    private void showLog() {
        List<String[]> rows = logRows();
        if (rows.isEmpty()) { status.setText(R.string.log_empty); return; }
        List<String[]> newest = new ArrayList<>(rows);
        java.util.Collections.reverse(newest);
        String[] labels = new String[newest.size()];
        for (int i = 0; i < labels.length; i++) {
            String[] r = newest.get(i);
            String who = r[1].isEmpty() ? r[4] : r[1];
            labels[i] = (who + " " + r[2]).trim() + "\n" + r[0] + "  ->  " + r[5];
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.log_title, rows.size()))
                .setItems(labels, (d, n) -> resend(newest.get(n)))
                .setNeutralButton(R.string.export, (d, w) -> exportList())
                .setNegativeButton(R.string.close, null)
                .show();
    }

    private void resend(String[] row) {
        String uri = row.length > 6 ? row[6] : "";
        if (uri.isEmpty()) { status.setText(R.string.log_no_file); return; }
        try {
            setApk(Uri.parse(uri), getString(R.string.log_prefix));
        } catch (Exception e) {
            status.setText(getString(R.string.log_cannot_open, e.toString()));
        }
    }

    private void showMicrogHelp() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.microg_not_found)
                .setMessage(R.string.microg_not_found_text)
                .setPositiveButton(R.string.microg_page, (d, w) -> startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/microg/GmsCore/releases"))))
                .setNegativeButton(R.string.close, null)
                .show();
    }

    private String abisOf(File apk) {
        java.util.TreeSet<String> found = new java.util.TreeSet<>();
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(apk)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> e = zip.entries();
            while (e.hasMoreElements()) {
                String name = e.nextElement().getName();
                if (!name.startsWith("lib/")) continue;
                String[] parts = name.split("/");
                if (parts.length > 2) found.add(parts[1]);
            }
        } catch (Exception e) {
            return getString(R.string.unknown_value);
        }
        return found.isEmpty() ? "none (Java only)" : String.join(", ", found);
    }

    private String versionWarning(long newCode) {
        try {
            PackageInfo p = getPackageManager().getPackageInfo(lastPackage, 0);
            long old = Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
            if (newCode < old) {
                return getString(R.string.older_version, old);
            }
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
        return null;
    }

    private static final class Backdrop extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] colors;

        Backdrop(int[] colors) { this.colors = colors; }

        private static int tint(int color, int alpha) {
            return (color & 0x00FFFFFF) | (alpha << 24);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float w = b.width(), h = b.height();
            paint.setColor(colors[3]);
            canvas.drawRect(b, paint);
            paint.setColor(tint(colors[0], 0x2E));
            canvas.drawCircle(w * 0.95f, h * 0.04f, w * 0.62f, paint);
            paint.setColor(tint(colors[1], 0x24));
            canvas.save();
            canvas.rotate(-16f, w * 0.5f, h * 0.8f);
            canvas.drawRoundRect(new RectF(-w * 0.35f, h * 0.55f, w * 0.62f, h * 1.02f),
                    w * 0.10f, w * 0.10f, paint);
            canvas.restore();
            paint.setColor(tint(colors[2], 0x22));
            canvas.drawCircle(w * 0.08f, h * 0.36f, w * 0.26f, paint);
            paint.setColor(tint(colors[0], 0x1C));
            canvas.drawRoundRect(new RectF(w * 0.55f, h * 0.42f, w * 1.05f, h * 0.72f),
                    w * 0.08f, w * 0.08f, paint);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private static String resultName(int result) {
        if (result == RESULT_OK) return "1 (success)";
        if (result == RESULT_CANCELED) return "0 (cancelled)";
        return "unknown (" + result + ")";
    }
}
