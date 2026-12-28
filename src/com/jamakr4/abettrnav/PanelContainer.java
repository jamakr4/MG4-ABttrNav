package com.jamakr4.abettrnav;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.LinearLayout;
import android.widget.ListView;

/**
 * Holds all Telenav pages next to the map. Turns every side panel into a floating card and draws a plate
 * behind each list row. The pages themselves stay unchanged, only their margins and list decoration.
 */
public final class PanelContainer extends LinearLayout implements ViewTreeObserver.OnScrollChangedListener {
    private static final int MARGIN = 20, RADIUS = 28;
    private static final int ROW_INSET_X = 12, ROW_INSET_Y = 4, ROW_RADIUS = 20, MIN_ROW_HEIGHT = 40;
    private static final String RECYCLER_VIEW = "androidx.recyclerview.widget.RecyclerView";

    private final float density;
    private final int disabledAreaId;
    private Palette palette;

    private final ViewOutlineProvider card = new ViewOutlineProvider() {
        @Override
        public void getOutline(View view, Outline outline) {
            outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), RADIUS * density);
        }
    };

    public PanelContainer(Context context, AttributeSet attributes) {
        super(context, attributes);
        density = getResources().getDisplayMetrics().density;
        disabledAreaId = getResources().getIdentifier("right_disable_area", "id", context.getPackageName());
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnScrollChangedListener(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnScrollChangedListener(this);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        palette = Palette.of(getContext(), palette);
        int width = MeasureSpec.getSize(widthSpec);
        for (int i = 0; i < getChildCount(); i++) {
            View page = getChildAt(i);
            View panel = panel(page, width);
            if (panel == null) continue;
            style(panel);
            decorateLists(panel);
            // Telenav dims the map next to wide panels. The dark block would show the edge of the old panel.
            View area = page.findViewById(disabledAreaId);
            if (area != null) area.setAlpha(0);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    /** The page itself or its first child if it covers only a part of the screen over the full height. */
    private View panel(View page, int width) {
        if (page.getOutlineProvider() == card || isPanel(page, width)) return page;
        if (!(page instanceof ViewGroup) || ((ViewGroup) page).getChildCount() == 0) return null;
        View first = ((ViewGroup) page).getChildAt(0);
        return first.getOutlineProvider() == card || isPanel(first, width) ? first : null;
    }

    private boolean isPanel(View view, int width) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        return params instanceof MarginLayoutParams && params.height == ViewGroup.LayoutParams.MATCH_PARENT
                && params.width >= 400 * density && params.width <= width * 0.8f;
    }

    private void style(View panel) {
        if (panel.getOutlineProvider() == card) return;
        int margin = Math.round(MARGIN * density);
        MarginLayoutParams params = (MarginLayoutParams) panel.getLayoutParams();
        // The right edge stays where it was, the map controls are placed next to it.
        params.width -= margin;
        params.setMarginStart(margin);
        params.leftMargin = margin;
        params.topMargin = margin;
        params.bottomMargin = margin;
        params.resolveLayoutDirection(getLayoutDirection());
        panel.setOutlineProvider(card);
        panel.setClipToOutline(true);
        panel.forceLayout();
    }

    private void decorateLists(View view) {
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        if (group instanceof ListView) {
            ListView list = (ListView) group;
            if (!(list.getDivider() instanceof NoDivider)) {
                int height = list.getDividerHeight();
                list.setDivider(new NoDivider());
                list.setDividerHeight(height);
            }
            if (!(list.getSelector() instanceof Highlight)) list.setSelector(new Highlight());
            addPlates(list);
        } else if (isRecyclerView(group)) {
            addPlates(group);
        } else {
            for (int i = 0; i < group.getChildCount(); i++) decorateLists(group.getChildAt(i));
        }
    }

    private void addPlates(ViewGroup list) {
        if (list.getBackground() instanceof Plates) return;
        int left = list.getPaddingLeft(), top = list.getPaddingTop();
        int right = list.getPaddingRight(), bottom = list.getPaddingBottom();
        list.setBackground(new Plates(list));
        list.setPadding(left, top, right, bottom);
    }

    private static boolean isRecyclerView(View view) {
        for (Class<?> type = view.getClass(); type != null; type = type.getSuperclass()) {
            if (RECYCLER_VIEW.equals(type.getName())) return true;
        }
        return false;
    }

    /** A RecyclerView moves its rows without drawing its own background again. */
    @Override
    public void onScrollChanged() {
        for (int i = 0; i < getChildCount(); i++) redrawPlates(getChildAt(i));
    }

    private static void redrawPlates(View view) {
        if (view.getBackground() instanceof Plates) {
            if (!(view instanceof ListView)) view.invalidate();
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) redrawPlates(group.getChildAt(i));
        }
    }

    private void plate(Canvas canvas, Paint paint, float left, float top, float right, float bottom) {
        float x = ROW_INSET_X * density, y = ROW_INSET_Y * density, radius = ROW_RADIUS * density;
        canvas.drawRoundRect(left + x, top + y, right - x, bottom - y, radius, radius, paint);
    }

    /** Keeps the height of the old divider without drawing a line. */
    private static final class NoDivider extends ColorDrawable {
        NoDivider() {
            super(0);
        }
    }

    private abstract static class Simple extends Drawable {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** List background with one plate behind each visible row. */
    private final class Plates extends Simple {
        private final ViewGroup list;

        Plates(ViewGroup list) {
            this.list = list;
        }

        @Override
        public void draw(Canvas canvas) {
            palette = Palette.of(getContext(), palette);
            paint.setColor(palette.item);
            canvas.save();
            canvas.clipRect(list.getScrollX(), list.getScrollY(),
                    list.getScrollX() + list.getWidth(), list.getScrollY() + list.getHeight());
            for (int i = 0; i < list.getChildCount(); i++) {
                View row = list.getChildAt(i);
                if (row.getVisibility() != VISIBLE || row.getHeight() < MIN_ROW_HEIGHT * density) continue;
                plate(canvas, paint, row.getX(), row.getY(), row.getX() + row.getWidth(), row.getY() + row.getHeight());
            }
            canvas.restore();
        }
    }

    /** Pressed or focused row, in the shape of the plate. */
    private final class Highlight extends Simple {
        private boolean active;

        @Override
        public boolean isStateful() {
            return true;
        }

        @Override
        protected boolean onStateChange(int[] states) {
            boolean next = false;
            for (int state : states) {
                next |= state == android.R.attr.state_pressed || state == android.R.attr.state_focused
                        || state == android.R.attr.state_selected;
            }
            if (next == active) return false;
            active = next;
            invalidateSelf();
            return true;
        }

        @Override
        public void draw(Canvas canvas) {
            if (!active) return;
            Rect bounds = getBounds();
            palette = Palette.of(getContext(), palette);
            paint.setColor(palette.pressed);
            plate(canvas, paint, bounds.left, bounds.top, bounds.right, bounds.bottom);
        }
    }
}
