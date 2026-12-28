package com.jamakr4.abettrnav;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

/**
 * One plate behind the map buttons on the left. The original Telenav buttons stay in place as views and
 * keep their behavior. Before each frame this view closes gaps between the visible ones and draws the
 * plate and the dividers behind them.
 */
public final class ButtonGroupView extends View implements ViewTreeObserver.OnPreDrawListener {
    private static final int EDGE = 20, GAP = 1, RADIUS = 28, DIVIDER_INSET = 18;
    /** Telenav removes one of the two variants when it creates the screen. */
    private static final String[] COLLAPSIBLE = {"sideBarSwitchButton", "favoriteButton", "expandableMapSettings"};
    private static final String[] NORMAL = {"sideBarSwitchButton", "favoriteButton", "trafficButton", "rangeButton",
            "teamTravelView", "mapOptionButton"};

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final int[] collapsible, normal;
    private Palette palette;
    private Drawable shadow;

    /** Plate in pixels: left, top, right, bottom, then the position of each divider. */
    private int[] plate = new int[4 + NORMAL.length];
    private int[] nextPlate = new int[4 + NORMAL.length];
    private int buttons;

    public ButtonGroupView(Context context, AttributeSet attributes) {
        super(context, attributes);
        density = getResources().getDisplayMetrics().density;
        collapsible = ids(COLLAPSIBLE);
        normal = ids(NORMAL);
    }

    private int[] ids(String[] names) {
        int[] ids = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            ids[i] = getResources().getIdentifier(names[i], "id", getContext().getPackageName());
        }
        return ids;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnPreDrawListener(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnPreDrawListener(this);
        super.onDetachedFromWindow();
    }

    @Override
    public boolean onPreDraw() {
        if (!(getParent() instanceof ViewGroup)) return true;
        ViewGroup parent = (ViewGroup) getParent();
        int[] members = parent.findViewById(collapsible[2]) != null ? collapsible : normal;

        boolean changed = false;
        for (int id : members) changed |= trim(parent.findViewById(id));
        // Skip this frame, the layout pass requested by trim() comes first.
        if (changed) return false;

        int count = 0;
        int next = Integer.MIN_VALUE;
        int[] now = nextPlate;
        for (int id : members) {
            View box = parent.findViewById(id);
            View button = content(box);
            if (button == null || button.getHeight() == 0) continue;
            boolean visible = isVisible(box, parent);
            // The hidden search button keeps its place, all others only count while they are visible.
            if (!visible && id != members[0]) continue;

            int left = -getLeft(), top = -getTop();
            for (View v = button; v != parent; v = (View) v.getParent()) {
                left += v.getLeft();
                top += v.getTop();
            }
            int target = next == Integer.MIN_VALUE ? top : next;
            if (box.getTranslationY() != target - top) box.setTranslationY(target - top);
            next = target + button.getHeight() + GAP;
            if (!visible) continue;
            if (count == 0) {
                now[0] = left;
                now[1] = target;
                now[2] = left + button.getWidth();
            } else {
                now[3 + count] = target - GAP;
            }
            now[3] = target + button.getHeight();
            count++;
        }

        Palette current = Palette.of(getContext(), palette);
        boolean redraw = current != palette || count != buttons;
        for (int i = 0; i < 3 + count && !redraw; i++) redraw = now[i] != plate[i];
        if (redraw) {
            if (current != palette) shadow = shadow();
            palette = current;
            buttons = count;
            nextPlate = plate;
            plate = now;
            invalidate();
        }
        return true;
    }

    /**
     * Removes the single shadow and the vertical padding of a button. Otherwise the invisible edge of
     * one button would take touches from its neighbor. Telenav restores both when the theme or the menu
     * changes, so this is checked before each frame. Returns true if a new layout is needed.
     */
    private static boolean trim(View box) {
        View button = content(box);
        if (button == null) return false;
        if (box.getBackground() != null) box.setBackground(null);
        boolean changed = false;
        if (box.getPaddingTop() != 0 || box.getPaddingBottom() != 0) {
            box.setPadding(box.getPaddingLeft(), 0, box.getPaddingRight(), 0);
            changed = true;
        }
        ViewGroup.LayoutParams outer = box.getLayoutParams();
        int height = button.getLayoutParams().height;
        if (outer.height > 0 && height > 0 && outer.height != height) {
            outer.height = height;
            box.setLayoutParams(outer);
            changed = true;
        }
        // A hidden view gets no layout pass that matters for this frame.
        return changed && box.isShown();
    }

    /** The visible part of a button: its image, or the open menu instead of the three dots. */
    private static View content(View box) {
        if (!(box instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) box;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() == VISIBLE) return child;
        }
        return null;
    }

    private static boolean isVisible(View view, View parent) {
        for (View v = view; v != parent; v = (View) v.getParent()) {
            if (v.getVisibility() != VISIBLE) return false;
        }
        return true;
    }

    private Drawable shadow() {
        TypedValue value = Palette.attribute(getContext(), "shadow_over_map");
        return value == null || value.resourceId == 0 ? null : getContext().getDrawable(value.resourceId);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (buttons == 0) return;
        int edge = Math.round(EDGE * density);
        if (shadow != null) {
            shadow.setBounds(plate[0] - edge, plate[1] - edge, plate[2] + edge, plate[3] + edge);
            shadow.draw(canvas);
        }
        fill.setColor(palette.surface);
        canvas.drawRoundRect(plate[0], plate[1], plate[2], plate[3], RADIUS * density, RADIUS * density, fill);
        fill.setColor(palette.divider);
        float inset = DIVIDER_INSET * density;
        for (int i = 1; i < buttons; i++) {
            canvas.drawRect(plate[0] + inset, plate[3 + i], plate[2] - inset, plate[3 + i] + GAP, fill);
        }
    }
}
