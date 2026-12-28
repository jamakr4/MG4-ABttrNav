package com.jamakr4.abettrnav;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * Content of the arrival card: arrival time, travel time and distance at the same time. Telenav only
 * shows one of the two times. The card surface itself is the original container.
 */
public final class ArrivalCardView extends View {
    private static final float PADDING = 28, VALUE = 38, LABEL = 20, MIN_GAP = 28;

    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String[] values = {"", "", ""};
    private final float density;
    private TextView original;
    private boolean waypoint;
    private Palette palette;

    public ArrivalCardView(Context context, AttributeSet attributes) {
        super(context, attributes);
        density = getResources().getDisplayMetrics().density;
    }

    /**
     * Called by the patched Telenav fragment whenever it updates its own arrival text.
     *
     * @param distance the original, now invisible distance text of the same card
     * @param waypointIcon visible while the next destination is a waypoint
     */
    public static void update(TextView distance, String arrival, String duration, View waypointIcon) {
        if (distance == null || !(distance.getParent() instanceof View)) return;
        Object container = ((View) distance.getParent()).getParent();
        if (!(container instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) container;
        for (int i = 0; i < group.getChildCount(); i++) {
            if (group.getChildAt(i) instanceof ArrivalCardView) {
                ((ArrivalCardView) group.getChildAt(i)).show(distance, arrival, duration,
                        waypointIcon != null && waypointIcon.getVisibility() == VISIBLE);
            }
        }
    }

    private void show(TextView distance, String arrival, String duration, boolean toWaypoint) {
        original = distance;
        waypoint = toWaypoint;
        values[0] = arrival == null ? "" : arrival;
        values[1] = duration == null ? "" : duration;
        values[2] = String.valueOf(distance.getText());
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        // Telenav clears its own text at the end of a route.
        if (original == null || original.getText().length() == 0) return;
        palette = Palette.of(getContext(), palette);
        canvas.save();
        canvas.scale(density, density);
        paint(canvas, getWidth() / density, getHeight() / density);
        canvas.restore();
    }

    private void paint(Canvas canvas, float width, float height) {
        boolean german = "de".equals(getResources().getConfiguration().locale.getLanguage());
        String[] labels = german
                ? new String[] {waypoint ? "Zwischenziel" : "Ankunft", "Fahrzeit", "Strecke"}
                : new String[] {waypoint ? "Waypoint" : "Arrival", "Duration", "Distance"};

        // Long values such as "12 Std 35 Min" shrink until all three columns fit.
        float size = VALUE;
        float[] columns = new float[3];
        float gap;
        while (true) {
            float sum = 0;
            for (int i = 0; i < 3; i++) {
                columns[i] = Math.max(measure(values[i], size), measure(labels[i], LABEL));
                sum += columns[i];
            }
            gap = (width - 2 * PADDING - sum) / 2;
            if (gap >= MIN_GAP || size <= 24) break;
            size -= 1;
        }

        float x = PADDING;
        for (int i = 0; i < 3; i++) {
            draw(canvas, values[i], x, height / 2 + 4, size, palette.primary);
            draw(canvas, labels[i], x, height / 2 + 34, LABEL, palette.secondary);
            x += columns[i] + gap;
        }
    }

    private float measure(String value, float size) {
        text.setTextSize(size);
        return text.measureText(value);
    }

    private void draw(Canvas canvas, String value, float x, float baseline, float size, int color) {
        text.setTextSize(size);
        text.setColor(color);
        canvas.drawText(value, x, baseline, text);
    }
}
