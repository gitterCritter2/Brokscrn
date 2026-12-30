package com.example.tiltmouse;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.*;
import android.hardware.*;
import android.os.*;
import android.content.*;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.widget.*;
import android.graphics.drawable.GradientDrawable;
import java.util.*;

public class CursorAccessibilityService extends AccessibilityService
        implements SensorEventListener, SharedPreferences.OnSharedPreferenceChangeListener {

    private WindowManager wm;
    private SensorManager sensors;
    private Sensor rotationSensor;
    private SharedPreferences prefs;
    private Handler handler;
    private CursorView cursor;
    private WindowManager.LayoutParams cursorLp;
    private LinearLayout palette;
    private WindowManager.LayoutParams paletteLp;
    private final ArrayList<BlockerView> blockerViews = new ArrayList<>();
    private final ArrayList<WindowManager.LayoutParams> blockerLps = new ArrayList<>();

    private int screenW, screenH;
    private float cursorX, cursorY, neutralPitch = Float.NaN, neutralRoll = Float.NaN;
    private float sensitivity = 950, deadZone = 1.5f, acceleration = 1.3f;
    private boolean relativeMode, cursorLocked, cursorShown = true, blockersEnabled, editorMode;
    private boolean volumeUp, volumeDown;
    private long volumeUpDownAt;
    private long lastUpTap;
    private Runnable pendingSingleClick;
    private float previousDx, previousDy, lastPitch = Float.NaN, lastRoll = Float.NaN;
    private Path recordedDrag;
    private float dragStartX, dragStartY;
    private boolean dragMoved;
    private String lastCommand = "";

    @Override public void onServiceConnected() {
        super.onServiceConnected();
        wm = (WindowManager)getSystemService(WINDOW_SERVICE);
        sensors = (SensorManager)getSystemService(SENSOR_SERVICE);
        rotationSensor = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        prefs = getSharedPreferences("tiltmouse", MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(this);
        handler = new Handler(Looper.getMainLooper());
        refreshMetrics();
        cursorX = screenW / 2f; cursorY = screenH / 2f;
        loadSettings();
        addCursor();
        addPalette();
        rebuildBlockers();
        if (rotationSensor != null) sensors.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_GAME);
        handler.post(commandPoll);
        Toast.makeText(this, "Tilt Mouse active", Toast.LENGTH_LONG).show();
    }

    private void loadSettings() {
        sensitivity = prefs.getFloat("sensitivity", 950);
        deadZone = prefs.getFloat("deadZone", 1.5f);
        acceleration = prefs.getFloat("acceleration", 1.3f);
        relativeMode = prefs.getBoolean("relative", false);
        blockersEnabled = prefs.getBoolean("blockersEnabled", false);
        editorMode = prefs.getBoolean("editorMode", false);
    }
    private void refreshMetrics() {
        android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        screenW = dm.widthPixels; screenH = dm.heightPixels;
        cursorX = clamp(cursorX, 12, screenW - 12); cursorY = clamp(cursorY, 12, screenH - 12);
    }
    private int overlayType() { return WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY; }

    private void addCursor() {
        cursor = new CursorView();
        cursorLp = new WindowManager.LayoutParams(42, 42, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE |
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        cursorLp.gravity = Gravity.TOP | Gravity.LEFT;
        updateCursorPosition();
        try { wm.addView(cursor, cursorLp); } catch (Exception ignored) {}
    }
    private void updateCursorPosition() {
        if (cursorLp == null || cursor == null) return;
        cursorLp.x = Math.round(cursorX - 21); cursorLp.y = Math.round(cursorY - 21);
        try { wm.updateViewLayout(cursor, cursorLp); cursor.invalidate(); } catch (Exception ignored) {}
    }

    private void addPalette() {
        palette = new LinearLayout(this);
        palette.setOrientation(LinearLayout.VERTICAL);
        palette.setPadding(5, 5, 5, 5);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xDD20242A); bg.setCornerRadius(18); bg.setStroke(2, 0xFF00CFEA);
        palette.setBackground(bg);
        addPaletteButton("Back", () -> performGlobalAction(GLOBAL_ACTION_BACK));
        addPaletteButton("Home", () -> performGlobalAction(GLOBAL_ACTION_HOME));
        addPaletteButton("Recents", () -> performGlobalAction(GLOBAL_ACTION_RECENTS));
        addPaletteButton("Lock cursor", () -> { cursorLocked = !cursorLocked; });
        addPaletteButton("Cursor on/off", () -> {
            cursorShown = !cursorShown; if (cursor != null) cursor.setVisibility(cursorShown ? View.VISIBLE : View.GONE);
        });
        addPaletteButton("Blockers on/off", () -> {
            blockersEnabled = !blockersEnabled;
            prefs.edit().putBoolean("blockersEnabled", blockersEnabled).apply();
            rebuildBlockers();
        });
        paletteLp = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        paletteLp.gravity = Gravity.TOP | Gravity.RIGHT;
        paletteLp.x = 8; paletteLp.y = 120;
        try {
            if (prefs.getBoolean("palette", true)) wm.addView(palette, paletteLp);
        } catch (Exception ignored) {}
    }
    private void addPaletteButton(String title, Runnable action) {
        Button b = new Button(this); b.setText(title); b.setTextSize(10);
        b.setMinHeight(34); b.setPadding(5, 0, 5, 0);
        b.setOnClickListener(v -> action.run()); palette.addView(b);
    }

    private void rebuildBlockers() {
        if (wm == null || prefs == null) return;
        for (BlockerView v : blockerViews) try { wm.removeView(v); } catch (Exception ignored) {}
        blockerViews.clear(); blockerLps.clear();
        if (!blockersEnabled) return;
        refreshMetrics();
        String spec = prefs.getString("blockers", "").trim();
        if (spec.isEmpty()) return;
        String[] entries = spec.split(";");
        for (int i = 0; i < entries.length; i++) {
            try {
                String[] a = entries[i].trim().split(",");
                if (a.length != 4) continue;
                float x = clamp(Float.parseFloat(a[0].trim()), 0, 99);
                float y = clamp(Float.parseFloat(a[1].trim()), 0, 99);
                float w = clamp(Float.parseFloat(a[2].trim()), 1, 100 - x);
                float h = clamp(Float.parseFloat(a[3].trim()), 1, 100 - y);
                int left = Math.round(screenW * x / 100f), top = Math.round(screenH * y / 100f);
                int width = Math.max(24, Math.round(screenW * w / 100f));
                int height = Math.max(24, Math.round(screenH * h / 100f));
                BlockerView view = new BlockerView(blockerViews.size(), x, y, w, h);
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(width, height, overlayType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.TOP | Gravity.LEFT; lp.x = left; lp.y = top;
                wm.addView(view, lp); blockerViews.add(view); blockerLps.add(lp);
            } catch (Exception ignored) {}
        }
    }
    private void saveBlockers() {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < blockerViews.size(); i++) {
            BlockerView v = blockerViews.get(i);
            if (i > 0) out.append(';');
            out.append(String.format(Locale.US, "%.1f,%.1f,%.1f,%.1f", v.xPct, v.yPct, v.wPct, v.hPct));
        }
        prefs.edit().putString("blockers", out.toString()).apply();
    }

    private final Runnable commandPoll = new Runnable() {
        @Override public void run() {
            if (prefs != null) {
                String command = prefs.getString("command", "");
                long at = prefs.getLong("commandAt", 0);
                if (at > 0 && at > commandPollLast && !command.equals(lastCommand)) {
                    lastCommand = command; commandPollLast = at; handleCommand(command);
                }
            }
            if (handler != null) handler.postDelayed(this, 350);
        }
    };
    private long commandPollLast = 0;
    private void handleCommand(String c) {
        if ("recalibrate".equals(c)) recalibrate();
        else if ("toggleLock".equals(c)) cursorLocked = !cursorLocked;
        else if ("toggleCursor".equals(c)) {
            cursorShown = !cursorShown;
            if (cursor != null) cursor.setVisibility(cursorShown ? View.VISIBLE : View.GONE);
        }
    }

    @Override public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() != Sensor.TYPE_ROTATION_VECTOR || cursorLocked) return;
        float[] r = new float[9], rr = new float[9];
        SensorManager.getRotationMatrixFromVector(r, e.values);
        int rot = wm.getDefaultDisplay().getRotation();
        switch (rot) {
            case Surface.ROTATION_90: SensorManager.remapCoordinateSystem(r, SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X, rr); break;
            case Surface.ROTATION_180: SensorManager.remapCoordinateSystem(r, SensorManager.AXIS_MINUS_X, SensorManager.AXIS_MINUS_Y, rr); break;
            case Surface.ROTATION_270: SensorManager.remapCoordinateSystem(r, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, rr); break;
            default: System.arraycopy(r, 0, rr, 0, 9);
        }
        float[] o = new float[3]; SensorManager.getOrientation(rr, o);
        float pitch = o[1], roll = o[2];
        if (Float.isNaN(neutralPitch) || Float.isNaN(neutralRoll)) {
            neutralPitch = pitch; neutralRoll = roll; return;
        }
        float dx, dy;
        if (relativeMode) {
            if (Float.isNaN(lastPitch) || Float.isNaN(lastRoll)) {
                lastPitch = pitch; lastRoll = roll; return;
            }
            dx = wrap(roll - lastRoll);
            dy = wrap(pitch - lastPitch);
            lastPitch = pitch; lastRoll = roll;
        } else {
            dx = wrap(roll - neutralRoll);
            dy = wrap(pitch - neutralPitch);
        }
        float dz = (float)Math.toRadians(deadZone) * (relativeMode ? 0.05f : 1.0f);
        if (Math.abs(dx) < dz) dx = 0; else dx = Math.signum(dx) * (Math.abs(dx) - dz);
        if (Math.abs(dy) < dz) dy = 0; else dy = Math.signum(dy) * (Math.abs(dy) - dz);
        dx = (float)(Math.signum(dx) * Math.pow(Math.abs(dx), acceleration));
        dy = (float)(Math.signum(dy) * Math.pow(Math.abs(dy), acceleration));
        if (relativeMode) {
            cursorX += dx * sensitivity * 0.12f;
            cursorY += dy * sensitivity * 0.12f;
        } else {
            cursorX = screenW / 2f + dx * sensitivity;
            cursorY = screenH / 2f + dy * sensitivity;
        }
        if (volumeUp && recordedDrag != null) {
            recordedDrag.lineTo(cursorX, cursorY);
            if (Math.abs(cursorX - dragStartX) + Math.abs(cursorY - dragStartY) > 18) dragMoved = true;
        }
        cursorX = clamp(cursorX, 12, screenW - 12); cursorY = clamp(cursorY, 12, screenH - 12);
        updateCursorPosition();
    }
    private float wrap(float a) {
        while (a > Math.PI) a -= (float)(2 * Math.PI);
        while (a < -Math.PI) a += (float)(2 * Math.PI);
        return a;
    }
    private float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }
    private void recalibrate() {
        neutralPitch = Float.NaN; neutralRoll = Float.NaN;
        lastPitch = Float.NaN; lastRoll = Float.NaN;
        Toast.makeText(this, "Tilt recalibrated", Toast.LENGTH_SHORT).show();
    }

    private void tap(float x, float y, long duration) {
        Path p = new Path(); p.moveTo(x, y); p.lineTo(x + 0.5f, y + 0.5f);
        GestureDescription g = new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(p, 0, duration)).build();
        dispatchGesture(g, null, handler);
    }
    private void doubleTap() {
        tap(cursorX, cursorY, 60);
        handler.postDelayed(() -> tap(cursorX, cursorY, 60), 130);
    }
    private void longPress() { tap(cursorX, cursorY, 850); }

    @Override protected boolean onKeyEvent(KeyEvent e) {
        int key = e.getKeyCode();
        if (key != KeyEvent.KEYCODE_VOLUME_UP && key != KeyEvent.KEYCODE_VOLUME_DOWN)
            return super.onKeyEvent(e);

        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (key == KeyEvent.KEYCODE_VOLUME_UP) volumeUp = down;
        if (key == KeyEvent.KEYCODE_VOLUME_DOWN) volumeDown = down;

        // Emergency chord: both volume keys held together disables blockers immediately.
        if (volumeUp && volumeDown) {
            blockersEnabled = false;
            prefs.edit().putBoolean("blockersEnabled", false).putBoolean("editorMode", false).apply();
            rebuildBlockers();
            return true;
        }

        if (down) {
            if (e.getRepeatCount() == 0) {
                if (key == KeyEvent.KEYCODE_VOLUME_UP) {
                    volumeUpDownAt = SystemClock.uptimeMillis();
                    dragStartX = cursorX; dragStartY = cursorY;
                    recordedDrag = new Path();
                    recordedDrag.moveTo(cursorX, cursorY);
                    dragMoved = false;
                } else {
                    recalibrate();
                }
            }
            return true;
        }

        if (key == KeyEvent.KEYCODE_VOLUME_UP) {
            long held = SystemClock.uptimeMillis() - volumeUpDownAt;
            if (held >= 500 && dragMoved && recordedDrag != null) {
                // Android accessibility gestures are dispatched as a completed stroke.
                // The cursor path is recorded while the key is held, then replayed as a drag.
                recordedDrag.lineTo(cursorX, cursorY);
                Path pathToSend = recordedDrag;
                long duration = Math.max(250, Math.min(3000, held));
                GestureDescription gesture = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(pathToSend, 0, duration))
                    .build();
                dispatchGesture(gesture, null, handler);
            } else if (held >= 500) {
                longPress();
            } else {
                long now = SystemClock.uptimeMillis();
                if (pendingSingleClick != null && now - lastUpTap < 300) {
                    handler.removeCallbacks(pendingSingleClick);
                    pendingSingleClick = null;
                    doubleTap();
                } else {
                    lastUpTap = now;
                    pendingSingleClick = () -> { tap(cursorX, cursorY, 65); pendingSingleClick = null; };
                    handler.postDelayed(pendingSingleClick, 300);
                }
            }
            recordedDrag = null;
        }
        return true;
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        loadSettings();
        if ("blockers".equals(key) || "blockersEnabled".equals(key) || "editorMode".equals(key))
            handler.post(this::rebuildBlockers);
        if ("palette".equals(key) && palette != null) {
            try { wm.removeView(palette); } catch (Exception ignored) {}
            if (p.getBoolean("palette", true)) try { wm.addView(palette, paletteLp); } catch (Exception ignored) {}
        }
    }

    @Override public void onAccuracyChanged(Sensor s, int accuracy) {}
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}

    @Override public void onDestroy() {
        if (sensors != null) sensors.unregisterListener(this);
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(this);
        if (handler != null) handler.removeCallbacksAndMessages(null);
        if (wm != null) {
            try { if (cursor != null) wm.removeView(cursor); } catch (Exception ignored) {}
            try { if (palette != null) wm.removeView(palette); } catch (Exception ignored) {}
            for (View v : blockerViews) try { wm.removeView(v); } catch (Exception ignored) {}
        }
        super.onDestroy();
    }

    private class CursorView extends View {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        CursorView() { super(CursorAccessibilityService.this); }
        @Override protected void onDraw(Canvas c) {
            float x = getWidth()/2f, y = getHeight()/2f;
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3); p.setColor(0xFF00D7FF);
            c.drawCircle(x, y, 12, p); c.drawLine(x-19,y,x+19,y,p); c.drawLine(x,y-19,x,y+19,p);
            p.setStyle(Paint.Style.FILL); p.setColor(0xFFFFFFFF); c.drawCircle(x,y,2.5f,p);
        }
    }

    private class BlockerView extends View {
        float xPct, yPct, wPct, hPct, downX, downY;
        boolean resize;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final int index;
        BlockerView(int i, float x, float y, float w, float h) {
            super(CursorAccessibilityService.this); index=i; xPct=x; yPct=y; wPct=w; hPct=h;
            setBackgroundColor(0x00000000);
        }
        @Override protected void onDraw(Canvas c) {
            if (!editorMode) return;
            paint.setColor(0x5533B5E5); paint.setStyle(Paint.Style.FILL);
            c.drawRect(0,0,getWidth(),getHeight(),paint);
            paint.setColor(0xFF00CFEA); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(4);
            c.drawRect(2,2,getWidth()-2,getHeight()-2,paint);
            paint.setStyle(Paint.Style.FILL); c.drawRect(getWidth()-28,getHeight()-28,getWidth(),getHeight(),paint);
            paint.setColor(0xFFFFFFFF); paint.setTextSize(22);
            c.drawText("Zone " + (index+1), 8, 26, paint);
        }
        @Override public boolean onTouchEvent(android.view.MotionEvent ev) {
            if (!editorMode) return true;
            switch (ev.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    downX=ev.getRawX(); downY=ev.getRawY();
                    resize = ev.getX() > getWidth()-36 && ev.getY() > getHeight()-36;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx=ev.getRawX()-downX, dy=ev.getRawY()-downY;
                    downX=ev.getRawX(); downY=ev.getRawY();
                    WindowManager.LayoutParams lp=blockerLps.get(index);
                    if (resize) {
                        lp.width=(int)clamp(lp.width+dx, 24, screenW-lp.x);
                        lp.height=(int)clamp(lp.height+dy, 24, screenH-lp.y);
                    } else {
                        lp.x=(int)clamp(lp.x+dx, 0, screenW-lp.width);
                        lp.y=(int)clamp(lp.y+dy, 0, screenH-lp.height);
                    }
                    try { wm.updateViewLayout(this,lp); } catch(Exception ignored){}
                    return true;
                case MotionEvent.ACTION_UP:
                    WindowManager.LayoutParams lp2=blockerLps.get(index);
                    xPct=100f*lp2.x/screenW; yPct=100f*lp2.y/screenH;
                    wPct=100f*lp2.width/screenW; hPct=100f*lp2.height/screenH;
                    saveBlockers(); invalidate(); return true;
            }
            return true;
        }
    }
}
