package com.example.tiltmouse;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.*;
import android.content.SharedPreferences;

public class MainActivity extends Activity {
    private SharedPreferences prefs;
    private EditText sensitivity, deadZone, acceleration, blockers;
    private CheckBox relativeMode, showPalette, enableBlockers;
    private Spinner clickMode;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("tiltmouse", MODE_PRIVATE);

        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(22, 20, 22, 28);
        scroll.addView(page);
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText("Tilt Mouse 2.0");
        title.setTextSize(27);
        title.setPadding(0, 0, 0, 8);
        page.addView(title);

        TextView intro = new TextView(this);
        intro.setText("Move the pointer by tilting the phone. The accessibility service performs taps and system navigation. Keep an emergency way to disable the service.");
        intro.setTextSize(14);
        page.addView(intro);

        section(page, "Permissions and service");
        button(page, "Open Accessibility settings", v ->
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        button(page, "Grant Modify System Settings", v -> {
            if (!Settings.System.canWrite(this))
                startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
            else toast("Permission already granted");
        });

        section(page, "Pointer movement");
        sensitivity = edit(page, "Sensitivity (suggested 900–1400)", "950");
        deadZone = edit(page, "Dead zone in degrees (suggested 1–4)", "1.5");
        acceleration = edit(page, "Acceleration (1.0 = linear; suggested 1.3)", "1.3");
        relativeMode = check(page, "Relative air-mouse mode (move while tilted)", prefs.getBoolean("relative", false));
        clickMode = new Spinner(this);
        clickMode.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
            new String[]{"Volume Up: click / double-click", "Volume Up: click; hold for long-press"}));
        clickMode.setSelection(prefs.getInt("clickMode", 0));
        page.addView(label("Volume button behavior"));
        page.addView(clickMode);

        section(page, "Touch blocking");
        enableBlockers = check(page, "Enable touch-blocking rectangles", prefs.getBoolean("blockersEnabled", false));
        blockers = edit(page, "Rectangles as x,y,width,height percentages; separate with semicolons",
            prefs.getString("blockers", "0,92,100,8"));
        TextView blockHelp = label("Example: 0,85,100,15 blocks the bottom 15%. Use 0–100 values. In the blocker editor, drag a rectangle to move it or drag its bottom-right corner to resize it.");
        page.addView(blockHelp);
        button(page, "Turn blocker editor ON", v -> {
            save();
            prefs.edit().putBoolean("editorMode", true).putBoolean("blockersEnabled", true).apply();
            toast("Editor enabled. Drag blocker rectangles; bottom-right corner resizes. Return here and press Finish editing.");
        });
        button(page, "Finish editing / apply blockers", v -> {
            save();
            prefs.edit().putBoolean("editorMode", false).putBoolean("blockersEnabled", enableBlockers.isChecked()).apply();
            toast("Blocker settings applied");
        });
        showPalette = check(page, "Show floating control palette", prefs.getBoolean("palette", true));

        section(page, "Cursor and emergency controls");
        button(page, "Save all settings", v -> save());
        button(page, "Recalibrate neutral tilt", v -> sendAction("recalibrate"));
        button(page, "Lock / unlock cursor", v -> sendAction("toggleLock"));
        button(page, "Show / hide cursor", v -> sendAction("toggleCursor"));
        button(page, "Disable all touch blockers now", v -> {
            prefs.edit().putBoolean("blockersEnabled", false).putBoolean("editorMode", false).apply();
            toast("Touch blockers disabled");
        });

        section(page, "Screen orientation");
        button(page, "Portrait (0°)", v -> rotate(0));
        button(page, "Landscape (90°)", v -> rotate(1));
        button(page, "Reverse portrait (180°)", v -> rotate(2));
        button(page, "Reverse landscape (270°)", v -> rotate(3));
        button(page, "Restore automatic rotation", v -> {
            if (!Settings.System.canWrite(this)) { requestRotationPermission(); return; }
            Settings.System.putInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 1);
            toast("Automatic rotation requested");
        });

        section(page, "Usage");
        TextView usage = label("Volume Up: tap (or double-tap for double-click). In long-press mode, hold Volume Up for a long-press. Volume Down: recalibrate. Press Volume Up + Volume Down together to disable blockers. The floating palette provides Back, Home, Recents, cursor lock, cursor visibility, and blocker toggle. Android may reserve volume keys for other accessibility services or system features.");
        page.addView(usage);
    }

    private void section(LinearLayout p, String s) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(18); t.setPadding(0, 20, 0, 8);
        p.addView(t);
        View line = new View(this);
        line.setBackgroundColor(0xFF888888);
        p.addView(line, new LinearLayout.LayoutParams(-1, 1));
    }
    private TextView label(String s) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(14); t.setPadding(0, 8, 0, 8); return t;
    }
    private EditText edit(LinearLayout p, String hint, String value) {
        p.addView(label(hint));
        EditText e = new EditText(this); e.setSingleLine(false); e.setText(value);
        e.setInputType(1 | 8192); p.addView(e); return e;
    }
    private CheckBox check(LinearLayout p, String text, boolean checked) {
        CheckBox c = new CheckBox(this); c.setText(text); c.setChecked(checked); p.addView(c); return c;
    }
    private void button(LinearLayout p, String text, View.OnClickListener l) {
        Button b = new Button(this); b.setText(text); b.setOnClickListener(l); p.addView(b);
    }
    private void save() {
        float s = parse(sensitivity, 950), d = parse(deadZone, 1.5f), a = parse(acceleration, 1.3f);
        s = Math.max(100, Math.min(3000, s));
        d = Math.max(0, Math.min(12, d));
        a = Math.max(1, Math.min(3, a));
        prefs.edit().putFloat("sensitivity", s).putFloat("deadZone", d)
            .putFloat("acceleration", a).putBoolean("relative", relativeMode.isChecked())
            .putInt("clickMode", clickMode.getSelectedItemPosition())
            .putString("blockers", blockers.getText().toString().trim())
            .putBoolean("blockersEnabled", enableBlockers.isChecked())
            .putBoolean("palette", showPalette.isChecked()).apply();
        toast("Settings saved");
    }
    private float parse(EditText e, float fallback) {
        try { return Float.parseFloat(e.getText().toString().trim()); } catch (Exception ex) { return fallback; }
    }
    private void sendAction(String action) {
        prefs.edit().putString("command", action).putLong("commandAt", System.currentTimeMillis()).apply();
        toast("Command sent to accessibility service");
    }
    private void rotate(int r) {
        if (!Settings.System.canWrite(this)) { requestRotationPermission(); return; }
        Settings.System.putInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0);
        boolean ok = Settings.System.putInt(getContentResolver(), Settings.System.USER_ROTATION, r);
        toast(ok ? "Rotation requested" : "Rotation change was rejected by Android");
    }
    private void requestRotationPermission() {
        startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName())));
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
