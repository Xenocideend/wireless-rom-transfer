package com.xenocideend.wirelessromtransfer;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.os.Build;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

/** A screen a controller can work. A chooses, B goes back and each screen adds its own buttons. */
public abstract class GamepadActivity extends Activity {
    private UiSize drawnAt = UiSize.NORMAL;
    private boolean catchingBack;
    private OnBackInvokedCallback backCallback;

    /** Draws the screen at the UI size picked in Settings, by drawing at a higher or lower density. */
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        drawnAt = new AppSettings(base).uiSize();
        if (drawnAt != UiSize.NORMAL) {
            Configuration size = new Configuration();
            size.densityDpi = drawnAt.densityFor(base.getResources().getConfiguration().densityDpi);
            applyOverrideConfiguration(size);
        }
    }

    /** Redraws a screen left open underneath while the UI size was changed. */
    @Override
    protected void onRestart() {
        super.onRestart();
        if (new AppSettings(this).uiSize() != drawnAt) {
            recreate();
        }
    }

    /** While on, the touch back gesture runs onPadBack instead of leaving the screen. */
    protected void catchBack(boolean on) {
        catchingBack = on;
        if (Build.VERSION.SDK_INT < 33) {
            return;
        }
        if (on && backCallback == null) {
            backCallback = this::onPadBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        } else if (!on && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
            backCallback = null;
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (catchingBack) {
            onPadBack();
        } else {
            super.onBackPressed();
        }
    }

    /** The screen's own buttons. True when the key was used. */
    protected boolean onPadKey(KeyEvent event) {
        return false;
    }

    protected void onPadBack() {
        finish();
    }

    protected static boolean pressed(KeyEvent event) {
        return event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0;
    }

    /** Puts the controller's cursor on a view once the screen is laid out, which an early request can lose. */
    protected static void startFocusOn(View view) {
        view.post(view::requestFocus);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (onPadKey(event)) {
            return true;
        }
        if (Gamepad.handle(event, getWindow(), this::onPadBack, super::dispatchKeyEvent)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    /** Keeps the screen clear of the status bar and the gesture bar, which Android 15 and later draw over apps. */
    @Override
    public void onContentChanged() {
        super.onContentChanged();
        View root = ((ViewGroup) findViewById(android.R.id.content)).getChildAt(0);
        if (root == null) {
            return;
        }
        int left = root.getPaddingLeft();
        int top = root.getPaddingTop();
        int right = root.getPaddingRight();
        int bottom = root.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom);
            return insets;
        });
    }
}
