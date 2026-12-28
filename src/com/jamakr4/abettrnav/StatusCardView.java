package com.jamakr4.abettrnav;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Status card for the top right corner of the map: outside temperature, time, Bluetooth, Wi-Fi and
 * mobile reception. It replaces the system status bar that is hidden in full screen.
 */
public final class StatusCardView extends View {
    private static final long POLL_MS = 3_000;
    private static final float HEIGHT = 64, RADIUS = 28, PADDING = 20, ICON = 24, TEXT = 25, SMALL_TEXT = 20;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path bluetoothIcon = new Path();
    private final Path wifiIcon = new Path();
    private final TypedValue typedValue = new TypedValue();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final float density;
    private final int surfaceAttribute;

    private StatusReader reader;
    private HandlerThread thread;
    private Handler worker;
    private StatusReader.Status status = new StatusReader.Status();
    private String time = "";
    private int surface;

    public StatusCardView(Context context, AttributeSet attributes) {
        super(context, attributes);
        density = getResources().getDisplayMetrics().density;
        surfaceAttribute = getResources().getIdentifier("map_button_bg_color", "attr", context.getPackageName());
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(1.6f);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);

        // Both icons use a 24 x 24 grid, as in the launcher.
        bluetoothIcon.moveTo(7, 7);
        bluetoothIcon.lineTo(17, 17);
        bluetoothIcon.lineTo(12, 22);
        bluetoothIcon.lineTo(12, 2);
        bluetoothIcon.lineTo(17, 7);
        bluetoothIcon.lineTo(7, 17);
        wifiIcon.moveTo(2, 8);
        wifiIcon.cubicTo(7, 3, 17, 3, 22, 8);
        wifiIcon.moveTo(5, 11);
        wifiIcon.cubicTo(9, 7, 15, 7, 19, 11);
        wifiIcon.moveTo(8, 14);
        wifiIcon.cubicTo(10, 12, 14, 12, 16, 14);
        wifiIcon.moveTo(12, 18);
        wifiIcon.lineTo(12, 18.2f);
        refresh(status);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        reader = new StatusReader(getContext());
        thread = new HandlerThread("ABttrNav status");
        thread.start();
        worker = new Handler(thread.getLooper());
        if (getWindowVisibility() == VISIBLE) start();
    }

    @Override
    protected void onDetachedFromWindow() {
        pause();
        if (thread != null) thread.quitSafely();
        thread = null;
        worker = null;
        reader = null;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (worker == null) return;
        if (visibility == VISIBLE) start();
        else pause();
    }

    private void start() {
        main.removeCallbacks(poll);
        main.post(poll);
    }

    private void pause() {
        main.removeCallbacks(poll);
        if (reader != null) reader.unbind();
    }

    /** Main thread: keep the services bound, then read on the worker. */
    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            final StatusReader source = reader;
            if (source == null || worker == null) return;
            source.bind();
            worker.post(new Runnable() {
                @Override
                public void run() {
                    final StatusReader.Status next = source.read();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (source == reader) refresh(next);
                        }
                    });
                }
            });
            main.postDelayed(this, POLL_MS);
        }
    };

    private void refresh(StatusReader.Status next) {
        status = next;
        time = new SimpleDateFormat("HH:mm", Locale.GERMANY).format(new Date());
        // Telenav changes the theme of the running activity for day and night.
        surface = 0xFF25292E;
        if (surfaceAttribute != 0
                && getContext().getTheme().resolveAttribute(surfaceAttribute, typedValue, true)
                && typedValue.type >= TypedValue.TYPE_FIRST_COLOR_INT
                && typedValue.type <= TypedValue.TYPE_LAST_COLOR_INT) {
            surface = typedValue.data;
        }
        // A layout pass covers the whole map screen, so only request one if the card changes its size.
        if ((int) Math.ceil(paint(null) * density) != getMeasuredWidth()) requestLayout();
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = (int) Math.ceil(paint(null) * density);
        setMeasuredDimension(resolveSize(width, widthSpec), resolveSize(Math.round(HEIGHT * density), heightSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.save();
        canvas.scale(density, density);
        paint(canvas);
        canvas.restore();
    }

    /** Lays out the card in dp and returns its width. Only draws if a canvas is given. */
    private float paint(Canvas canvas) {
        boolean dark = Color.red(surface) + Color.green(surface) + Color.blue(surface) < 384;
        int primary = dark ? 0xFFEDF0F2 : 0xFF20262B;
        int secondary = dark ? 0xFFADB7C0 : 0xFF5B6670;
        int inactive = dark ? 0xFF46515B : 0xFFC2C8CE;
        if (canvas != null) {
            fill.setColor(surface);
            canvas.drawRoundRect(0, 0, getWidth() / density, HEIGHT, RADIUS, RADIUS, fill);
        }

        float x = PADDING;
        if (!Float.isNaN(status.temperature)) {
            NumberFormat format = NumberFormat.getNumberInstance(getResources().getConfiguration().locale);
            format.setMaximumFractionDigits(1);
            float value = Math.abs(status.temperature) < 0.05f ? 0f : status.temperature;
            x += label(canvas, format.format(value) + " °C", x, TEXT, secondary) + 16;
        }
        x += label(canvas, time, x, TEXT, primary);
        if (status.bluetooth) x = icon(canvas, bluetoothIcon, x + 10, secondary);
        if (status.wifi) x = icon(canvas, wifiIcon, x + 10, secondary);
        if (status.network != null) x += 12 + label(canvas, status.network, x + 12, SMALL_TEXT, secondary);
        if (status.signal >= 0) {
            x += status.network != null ? 8 : 12;
            if (canvas != null) {
                for (int i = 0; i < 4; i++) {
                    fill.setColor(i < status.signal ? secondary : inactive);
                    float left = x + i * 7;
                    float bottom = HEIGHT / 2 + 11;
                    canvas.drawRoundRect(left, bottom - 6 - i * 5, left + 4, bottom, 1, 1, fill);
                }
            }
            x += 25;
        }
        return x + PADDING;
    }

    private float label(Canvas canvas, String value, float x, float size, int color) {
        text.setTextSize(size);
        if (canvas != null) {
            text.setColor(color);
            canvas.drawText(value, x, HEIGHT / 2 - (text.ascent() + text.descent()) / 2, text);
        }
        return text.measureText(value);
    }

    private float icon(Canvas canvas, Path path, float x, int color) {
        if (canvas != null) {
            stroke.setColor(color);
            canvas.save();
            canvas.translate(x, (HEIGHT - ICON) / 2);
            canvas.scale(ICON / 24, ICON / 24);
            canvas.drawPath(path, stroke);
            canvas.restore();
        }
        return x + ICON;
    }
}
