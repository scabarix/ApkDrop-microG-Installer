package com.niko.apkdrop;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.drawable.ClipDrawable;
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
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends AppCompatActivity {
    private static final String APK = "application/vnd.android.package-archive";
    private static final String VENDING = "com.android.vending";
    private static final String MICROG_ACTION = "org.microg.vending.action.INSTALL_PACKAGE";
    private static final int PICK = 1, RUN = 2;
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
        status = findViewById(R.id.status);
        status.setText("No APK yet\n" + microgInfo());
        if (prefs.getBoolean("remember", true)) {
            ((EditText) findViewById(R.id.pkg)).setText(prefs.getString("pkg", VENDING));
        }
        action(R.id.pick, () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(APK), PICK));
        action(R.id.installer, this::pickInstaller);
        action(R.id.force, this::forceInstall);
        action(R.id.microg, this::triggerMicrog);
        action(R.id.settings, this::showSettings);
        String saved = state == null ? null : state.getString("apk");
        if (saved != null) setApk(Uri.parse(saved));
        else if (state == null && Intent.ACTION_VIEW.equals(getIntent().getAction())) setApk(getIntent().getData());
        else if (state == null && Intent.ACTION_SEND.equals(getIntent().getAction())) {
            setApk(getIntent().getParcelableExtra(Intent.EXTRA_STREAM));
        }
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
        toggle(box, sheet, "Remember installer package", "remember", true, false);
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
        if (uri == null) return;
        apk = uri;
        status.setText("Picked: " + uri.getLastPathSegment() + "\n" + microgInfo());
        findViewById(R.id.microg).setVisibility(View.VISIBLE);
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
            Intent base = new Intent(action).setDataAndType(apk, APK)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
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
            setApk(data.getData());
            if (prefs.getBoolean("auto", false)) triggerMicrog();
        }
        if (request == RUN) {
            stopFill();
            String extra = data == null || data.getExtras() == null ? "" : "\n" + data.getExtras().keySet();
            status.setText("Installer closed, result: " + resultName(result) + extra);
        }
    }

    private static String resultName(int result) {
        if (result == RESULT_OK) return "1 (success)";
        if (result == RESULT_CANCELED) return "0 (cancelled)";
        return "unknown (" + result + ")";
    }

    private void forceInstall() {
        Uri uri = apk;
        EditText field = findViewById(R.id.pkg);
        String pkg = field.getText().toString().trim();
        if (uri == null) { status.setText("Pick an APK first"); return; }
        if (!pkg.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) { status.setText("Bad package name"); return; }
        status.setText("Installing as " + pkg);
        if (prefs.getBoolean("remember", true)) prefs.edit().putString("pkg", pkg).apply();
        startFill(R.id.force, false);
        ClipDrawable bar = fill;
        new Thread(() -> {
            String out;
            try {
                File f = new File(getCacheDir(), "pick.apk");
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    Files.copy(in, f.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                Process p = new ProcessBuilder("su", "-c", "pm install -r -i " + pkg + " -S " + f.length())
                        .redirectErrorStream(true).start();
                try (OutputStream o = p.getOutputStream()) {
                    try (InputStream src = new FileInputStream(f)) {
                        byte[] buf = new byte[65536];
                        long sent = 0;
                        for (int n; (n = src.read(buf)) != -1; ) {
                            o.write(buf, 0, n);
                            sent += n;
                            int level = (int) (sent * 9000 / f.length());
                            runOnUiThread(() -> bar.setLevel(level));
                        }
                    }
                } catch (IOException ignored) {
                    // pm quit early; its message is read below
                }
                StringBuilder text = new StringBuilder();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    for (String line; (line = r.readLine()) != null; ) text.append(line).append('\n');
                }
                out = text + "Exit " + p.waitFor();
                f.delete();
            } catch (Exception e) {
                out = "Failed: " + e;
            }
            String shown = out;
            runOnUiThread(() -> { stopFill(); status.setText(shown); });
        }).start();
    }
}
