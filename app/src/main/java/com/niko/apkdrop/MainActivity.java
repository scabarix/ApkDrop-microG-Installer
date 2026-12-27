package com.niko.apkdrop;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.SharedPreferences;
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
    private static final int PICK = 1, RUN = 2, EXPORT = 3;
    private final List<Uri> queue = new ArrayList<>();
    private int total;
    private String exportKind;
    private String lastPackage, lastVersion, lastSha, lastFile;
    private Uri apk;
    private TextView status;
    private SharedPreferences prefs;
    private MaterialButton filling;
    private ClipDrawable fill;
    private ObjectAnimator sweep;
    private boolean busy;
    private static final String[] THEMES = {"System", "Light", "Dark"};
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
        status.setText("No APK yet\n" + microgInfo());
        action(R.id.pick, () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, MIMES)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), PICK));
        action(R.id.installer, this::pickInstaller);
        action(R.id.microg, this::triggerMicrog);
        action(R.id.settings, this::showSettings);
        String saved = state == null ? null : state.getString("apk");
        if (saved != null) setApk(Uri.parse(saved));
        else if (state == null && Intent.ACTION_VIEW.equals(getIntent().getAction())) setApk(getIntent().getData());
        else if (state == null && Intent.ACTION_SEND.equals(getIntent().getAction())) {
            setApk(getIntent().getParcelableExtra(Intent.EXTRA_STREAM));
        }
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
        theme.setText("Theme: " + THEMES[prefs.getInt("theme", 0)]);
        theme.setOnClickListener(v -> {
            int next = (prefs.getInt("theme", 0) + 1) % 3;
            prefs.edit().putInt("theme", next).apply();
            sheet.dismiss();
            AppCompatDelegate.setDefaultNightMode(MODES[next]);
        });
        box.addView(theme);
        toggle(box, sheet, "Material You colors", "dynamic", true, true);
        toggle(box, sheet, "Pure black in dark mode", "black", false, true);
        toggle(box, sheet, "Bouncy buttons", "bounce", true, false);
        toggle(box, sheet, "Haptic feedback", "haptics", true, false);
        toggle(box, sheet, "Trigger microG right after picking", "auto", false, false);
        MaterialButton export = new MaterialButton(this);
        export.setText("Export install list");
        export.setOnClickListener(v -> { sheet.dismiss(); exportList(); });
        box.addView(export);
        sheet.setContentView(box);
        sheet.show();
    }

    private void toggle(LinearLayout box, BottomSheetDialog sheet, String label, String key,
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
            status.setText(prefix + "Picked: " + lastFile + "\nArchive " + type
                    + ". Use Pick installer with an installer that handles split packages." + "\n" + microgInfo());
            return;
        }
        status.setText(prefix + "Picked: " + lastFile + "\nChecking signature...\n" + microgInfo());
        findViewById(R.id.microg).setVisibility(View.VISIBLE);
        new Thread(() -> {
            String text = inspect(uri);
            runOnUiThread(() -> status.setText(prefix + "Picked: " + lastFile + "\n" + text + "\n" + microgInfo()));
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
        String type = getContentResolver().getType(uri);
        if (XAPK.equals(type) || APKM.equals(type) || ZIP.equals(type)) return type;
        return APK;
    }

    private void setQueue(List<Uri> uris) {
        queue.clear();
        total = uris.size();
        queue.addAll(uris);
        next();
    }

    private void next() {
        if (queue.isEmpty()) return;
        Uri uri = queue.remove(0);
        String prefix = total > 1 ? "File " + (total - queue.size()) + " of " + total + "\n" : "";
        setApk(uri, prefix);
        if (prefs.getBoolean("auto", false)) triggerMicrog();
    }

    private String inspect(Uri uri) {
        File copy = new File(getCacheDir(), "inspect.apk");
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) return "Cannot read this file";
            try (OutputStream out = new FileOutputStream(copy)) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) != -1; ) out.write(buf, 0, n);
            }
        } catch (Exception e) {
            return "Cannot read this file: " + e;
        }
        PackageManager pm = getPackageManager();
        String path = copy.getAbsolutePath();
        int flags = Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo info = Build.VERSION.SDK_INT >= 33
                ? pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(flags))
                : pm.getPackageArchiveInfo(path, flags);
        copy.delete();
        if (info == null) {
            return "Cannot read the package info."
                    + "\nThis file may be a split package. Use Pick installer for it.";
        }
        lastPackage = info.packageName;
        lastVersion = info.versionName + " (" + info.versionCode + ")";
        StringBuilder out = new StringBuilder();
        out.append(lastPackage).append(' ').append(lastVersion).append('\n');
        Signature[] certs = Build.VERSION.SDK_INT >= 28 && info.signingInfo != null
                ? info.signingInfo.getApkContentsSigners() : info.signatures;
        if (certs == null || certs.length == 0) {
            out.append("Signer: unknown (split APK, not read yet)");
            return out.toString();
        }
        lastSha = sha256(certs[0]);
        out.append("Signer: ").append(holder(certs[0])).append('\n');
        out.append("SHA-256: ").append(lastSha).append('\n');
        out.append(compareWithInstalled(certs));
        return out.toString();
    }

    private String holder(Signature cert) {
        try {
            X509Certificate x = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new java.io.ByteArrayInputStream(cert.toByteArray()));
            return x.getSubjectX500Principal().getName();
        } catch (Exception e) {
            return "unknown";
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
        if (old == null || old.length == 0) return "Not installed yet";
        for (Signature a : apkCerts) {
            for (Signature b : old) {
                if (a.equals(b)) return "Signer matches the installed version";
            }
        }
        return "Signer DIFFERS from the installed version. Android will refuse this update.";
    }

    private void addLog(String result) {
        String when = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                .format(new java.util.Date());
        String row = when + '\t' + nz(lastPackage) + '\t' + nz(lastVersion) + '\t'
                + nz(lastSha) + '\t' + nz(lastFile) + '\t' + result;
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
            String[] row = new String[6];
            for (int i = 0; i < 6; i++) row[i] = i < parts.length ? parts[i] : "";
            rows.add(row);
        }
        return rows;
    }

    private void exportList() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Export install list")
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
            return "MicroG installer found (" + p.versionName + ")";
        } catch (PackageManager.NameNotFoundException e) {
            return "MicroG installer not found (needs microG Companion 0.3.10+)";
        }
    }

    private void triggerMicrog() {
        if (apk == null) { status.setText("Pick an APK first"); return; }
        if (!APK.equals(mimeOf(apk))) {
            status.setText("Trigger microG takes one .apk file only.\nUse Pick installer for archives.");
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
        status.setText("Nothing answers the microG install action\n" + microgInfo());
    }

    private void pickInstaller() {
        if (apk == null) { status.setText("Pick an APK first"); return; }
        if (!getPackageManager().canRequestPackageInstalls()) {
            status.setText("Allow installs for ApkDrop, then tap Pick installer again");
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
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
        if (targets.isEmpty()) { status.setText("No installer found"); return; }
        List<String> labels = new ArrayList<>(targets.keySet());
        new MaterialAlertDialogBuilder(this)
                .setTitle("Pick installer")
                .setItems(labels.toArray(new String[0]), (d, n) -> run(targets.get(labels.get(n))))
                .show();
    }

    private void run(Intent i) {
        try {
            status.setText("Opening " + i.getComponent().flattenToShortString());
            startFill(filling == null && MICROG_ACTION.equals(i.getAction()) ? R.id.microg : R.id.installer, true);
            startActivityForResult(i, RUN);
        } catch (RuntimeException e) {
            stopFill();
            status.setText("Failed: " + e);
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
            if (!uris.isEmpty()) setQueue(uris);
        }
        if (request == RUN) {
            stopFill();
            String name = resultName(result);
            addLog(name);
            if (queue.isEmpty()) {
                status.setText("Installer closed. Result: " + name
                        + "\nSaved to the install log on this device."
                        + "\nSettings > Export install list gives JSON or CSV.");
            }
            next();
        }
        if (request == EXPORT) {
            if (result != RESULT_OK || data == null || data.getData() == null) {
                status.setText("Export cancelled");
                return;
            }
            try (OutputStream out = getContentResolver().openOutputStream(data.getData())) {
                if (out == null) { status.setText("Export failed: cannot open the file"); return; }
                out.write(exportBody().getBytes(StandardCharsets.UTF_8));
                status.setText("Exported " + logRows().size() + " entries to " + exportKind.toUpperCase());
            } catch (Exception e) {
                status.setText("Export failed: " + e);
            }
        }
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
