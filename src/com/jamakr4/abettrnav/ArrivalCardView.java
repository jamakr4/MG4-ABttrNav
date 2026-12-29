package com.jamakr4.abettrnav;

import android.content.Context;
import android.graphics.Canvas;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * Texts of the trip card: arrival time, travel time, distance, destination and traffic delay. The card
 * surface is the original Telenav container. The traffic bar below the texts is the original
 * TrafficIndicator in its horizontal mode.
 */
public final class ArrivalCardView extends View {
    private static final float PADDING = 32, ARRIVAL = 46, VALUE = 34, LINE = 24, GAP = 28;
    /** Baselines in the 176 px high card. Without the traffic bar both lines move to the middle. */
    private static final float FIRST_BASELINE = 62, SECOND_BASELINE = 100, NO_BAR_OFFSET = 20;

    private final TextPaint text = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
    private final float density;
    private final int barId;
    private String arrival = "", duration = "", distance = "", delay = "", place = "";
    private TextView original;
    private boolean waypoint;
    private Palette palette;

    public ArrivalCardView(Context context, AttributeSet attributes) {
        super(context, attributes);
        density = getResources().getDisplayMetrics().density;
        barId = getResources().getIdentifier("glViewMapRightPane", "id", context.getPackageName());
    }

    /**
     * Called by the patched Telenav fragment whenever it updates its own arrival text.
     *
     * @param distance the original, now invisible distance text of the same card
     * @param delay traffic delay with a plus sign, empty if there is none
     * @param place name of the next waypoint or the destination, may be empty
     * @param waypointIcon visible while the next destination is a waypoint
     */
    public static void update(TextView distance, String arrival, String duration, String delay, String place,
            View waypointIcon) {
        if (distance == null || !(distance.getParent() instanceof View)) return;
        Object container = ((View) distance.getParent()).getParent();
        if (!(container instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) container;
        for (int i = 0; i < group.getChildCount(); i++) {
            if (!(group.getChildAt(i) instanceof ArrivalCardView)) continue;
            ArrivalCardView card = (ArrivalCardView) group.getChildAt(i);
            card.original = distance;
            card.waypoint = waypointIcon != null && waypointIcon.getVisibility() == VISIBLE;
            card.arrival = clean(arrival);
            card.duration = clean(duration);
            card.distance = String.valueOf(distance.getText());
            card.delay = clean(delay);
            card.place = clean(place);
            card.invalidate();
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        // Telenav clears its own text at the end of a route.
        if (original == null || original.getText().length() == 0) return;
        palette = Palette.of(getContext(), palette);
        View bar = getRootView().findViewById(barId);
        canvas.save();
        canvas.scale(density, density);
        if (bar == null || !bar.isShown()) canvas.translate(0, NO_BAR_OFFSET);
        paint(canvas, getWidth() / density);
        canvas.restore();
    }

    private void paint(Canvas canvas, float width) {
        boolean german = "de".equals(getResources().getConfiguration().locale.getLanguage());
        float right = width - PADDING;

        draw(canvas, arrival, PADDING, FIRST_BASELINE, ARRIVAL, palette.primary);
        // Long values such as "12 Std 35 Min" shrink until they fit next to the arrival time.
        float space = right - PADDING - measure(arrival, ARRIVAL) - GAP;
        float size = VALUE;
        while (size > 22 && measure(duration, size) + GAP + measure(distance, size) > space) size -= 1;
        float x = right - measure(distance, size);
        draw(canvas, distance, x, FIRST_BASELINE, size, palette.primary);
        draw(canvas, duration, x - GAP - measure(duration, size), FIRST_BASELINE, size, palette.primary);

        String jam = delay.isEmpty() ? "" : delay + (german ? " Stau" : " delay");
        float jamWidth = measure(jam, LINE);
        draw(canvas, jam, right - jamWidth, SECOND_BASELINE, LINE, palette.delay);

        String name = !place.isEmpty() ? place
                : german ? (waypoint ? "Zwischenziel" : "Ankunft") : (waypoint ? "Waypoint" : "Arrival");
        space = right - PADDING - (jam.isEmpty() ? 0 : jamWidth + GAP);
        text.setTextSize(LINE);
        name = TextUtils.ellipsize(name, text, space, TextUtils.TruncateAt.END).toString();
        draw(canvas, name, PADDING, SECOND_BASELINE, LINE, palette.secondary);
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
