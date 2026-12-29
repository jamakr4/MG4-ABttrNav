package com.jamakr4.abettrnav;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Color;
import android.util.TypedValue;

/** Colors for the current day or night theme. Telenav changes the theme of the running activity. */
final class Palette {
    final int surface, item, pressed, primary, secondary, inactive, divider, delay;

    private Palette(int surface) {
        this.surface = surface;
        boolean dark = Color.red(surface) + Color.green(surface) + Color.blue(surface) < 384;
        // Same values as abn_night_panel, abn_primary and abn_day_panel in theme/ui.json.
        item = dark ? 0xFF191B1E : 0xFFF0F2F4;
        pressed = dark ? 0xFF184279 : 0xFFDDE2E6;
        primary = dark ? 0xFFEDF0F2 : 0xFF20262B;
        secondary = dark ? 0xFFADB7C0 : 0xFF5B6670;
        inactive = dark ? 0xFF46515B : 0xFFC2C8CE;
        divider = dark ? 0xFF3B4148 : 0xFFDDE2E6;
        delay = dark ? 0xFFE8A24A : 0xFF8A5200;
    }

    /** Returns the previous palette if the theme has not changed. */
    static Palette of(Context context, Palette previous) {
        int surface = 0xFF25292E;
        TypedValue value = attribute(context, "map_button_bg_color");
        if (value != null && value.type >= TypedValue.TYPE_FIRST_COLOR_INT
                && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
            surface = value.data;
        }
        return previous != null && previous.surface == surface ? previous : new Palette(surface);
    }

    static TypedValue attribute(Context context, String name) {
        Resources resources = context.getResources();
        int id = resources.getIdentifier(name, "attr", context.getPackageName());
        TypedValue value = new TypedValue();
        return id != 0 && context.getTheme().resolveAttribute(id, value, true) ? value : null;
    }
}
