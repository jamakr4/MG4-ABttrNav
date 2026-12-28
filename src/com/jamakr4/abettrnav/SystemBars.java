package com.jamakr4.abettrnav;

import android.app.Activity;
import android.app.Dialog;
import android.app.DialogFragment;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.PopupWindow;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Keeps the MG side bar and the Android status bar hidden. Android decides by the focused window, so
 * every dialog and popup needs the full-screen flags as well, not only the map. This follows
 * LauncherSystemBars and LauncherConfirmDialog in MG4-ABttrLnchr. All methods run on the main thread.
 */
public final class SystemBars implements ViewTreeObserver.OnWindowFocusChangeListener,
        ViewTreeObserver.OnGlobalLayoutListener, View.OnSystemUiVisibilityChangeListener,
        View.OnAttachStateChangeListener, Runnable {
    private static final int HIDDEN = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN;
    private static final int FLAGS = HIDDEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
    private static final int NOT_FOCUSABLE = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
    private static final long MIN_INTERVAL_MS = 100, RETRY_MS = 500, SLOW_RETRY_MS = 5_000;
    private static final int FAST_RETRIES = 6;

    private static final Set<View> watched = Collections.newSetFromMap(new WeakHashMap<View, Boolean>());
    /** Dialogs that only get the focus after their bars are hidden. */
    private static final Set<Dialog> focusLater = Collections.newSetFromMap(new WeakHashMap<Dialog, Boolean>());

    private final View decor;
    private ViewTreeObserver observer;
    private boolean pending;
    private int retries;
    private long lastRun;

    private SystemBars(View decor) {
        this.decor = decor;
        decor.addOnAttachStateChangeListener(this);
        decor.setOnSystemUiVisibilityChangeListener(this);
        if (decor.isAttachedToWindow()) observe();
    }

    /** Called from MainActivity.onResume. */
    public static void resume(Activity activity) {
        hide(activity.getWindow());
    }

    /** Called right before a dialog or a dialog fragment shows its window. */
    public static void beforeShow(Object source) {
        Dialog dialog = dialog(source);
        Window window = dialog == null ? null : dialog.getWindow();
        if (window == null || dialog.isShowing()) return;
        // Do not touch the decor view here. The dialog may still have to request window features.
        setAttribute(window);
        // A window that takes the focus at once shows the bars before it can hide them.
        if ((window.getAttributes().flags & NOT_FOCUSABLE) == 0) {
            window.addFlags(NOT_FOCUSABLE);
            focusLater.add(dialog);
        }
    }

    /** Called right after the dialog or dialog fragment is shown. */
    public static void afterShow(Object source) {
        Dialog dialog = dialog(source);
        Window window = dialog == null ? null : dialog.getWindow();
        if (window == null) return;
        boolean focus = focusLater.remove(dialog);
        if (dialog.isShowing()) hide(window);
        if (focus) window.clearFlags(NOT_FOCUSABLE);
    }

    /** Replaces PopupWindow.showAtLocation. */
    public static void showAtLocation(PopupWindow popup, View parent, int gravity, int x, int y) {
        View content = popup.getContentView();
        if (content != null) content.setSystemUiVisibility(content.getSystemUiVisibility() | FLAGS);
        boolean focus = popup.isFocusable();
        if (focus) popup.setFocusable(false);
        popup.showAtLocation(parent, gravity, x, y);
        if (focus) {
            popup.setFocusable(true);
            popup.update();
        }
    }

    private static Dialog dialog(Object source) {
        if (source instanceof DialogFragment) return ((DialogFragment) source).getDialog();
        return source instanceof Dialog ? (Dialog) source : null;
    }

    private static void setAttribute(Window window) {
        WindowManager.LayoutParams attributes = window.getAttributes();
        if ((attributes.systemUiVisibility & FLAGS) == FLAGS) return;
        attributes.systemUiVisibility |= FLAGS;
        window.setAttributes(attributes);
    }

    private static void hide(Window window) {
        setAttribute(window);
        View decor = window.getDecorView();
        decor.setSystemUiVisibility(decor.getSystemUiVisibility() | FLAGS);
        if (watched.add(decor)) new SystemBars(decor);
    }

    private void observe() {
        stopObserving();
        observer = decor.getViewTreeObserver();
        observer.addOnWindowFocusChangeListener(this);
        observer.addOnGlobalLayoutListener(this);
    }

    private void stopObserving() {
        if (observer != null && observer.isAlive()) {
            observer.removeOnWindowFocusChangeListener(this);
            observer.removeOnGlobalLayoutListener(this);
        }
        observer = null;
    }

    @Override
    public void onViewAttachedToWindow(View view) {
        observe();
        schedule(0);
    }

    @Override
    public void onViewDetachedFromWindow(View view) {
        cancel();
        stopObserving();
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        if (focused) schedule(0);
        else cancel();
    }

    @Override
    public void onSystemUiVisibilityChange(int visibility) {
        if ((visibility & HIDDEN) != HIDDEN) schedule(0);
    }

    @Override
    public void onGlobalLayout() {
        if (barsVisible()) schedule(MIN_INTERVAL_MS);
    }

    @Override
    public void run() {
        pending = false;
        if (!decor.isAttachedToWindow() || !decor.hasWindowFocus()) return;
        lastRun = SystemClock.uptimeMillis();
        int flags = decor.getSystemUiVisibility() | FLAGS;
        if (barsVisible()) {
            // Android ignores a value that has not changed. Toggle a harmless flag to make it look again.
            flags ^= View.SYSTEM_UI_FLAG_LOW_PROFILE;
            schedule(++retries <= FAST_RETRIES ? RETRY_MS : SLOW_RETRY_MS);
        } else {
            retries = 0;
        }
        decor.setSystemUiVisibility(flags);
    }

    /** Bars that the user swipes in lie on top of the app and do not count. */
    private boolean barsVisible() {
        WindowInsets insets = decor.getRootWindowInsets();
        return insets != null && (insets.getSystemWindowInsetLeft() > 0 || insets.getSystemWindowInsetTop() > 0
                || insets.getSystemWindowInsetRight() > 0);
    }

    private void schedule(long delay) {
        if (pending || !decor.isAttachedToWindow() || !decor.hasWindowFocus()) return;
        pending = true;
        decor.postDelayed(this, Math.max(delay, lastRun + MIN_INTERVAL_MS - SystemClock.uptimeMillis()));
    }

    private void cancel() {
        decor.removeCallbacks(this);
        pending = false;
        retries = 0;
    }
}
