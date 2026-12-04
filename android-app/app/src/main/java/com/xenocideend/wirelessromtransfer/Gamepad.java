package com.xenocideend.wirelessromtransfer;

import android.app.AlertDialog;
import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.SpinnerAdapter;
import android.widget.TextView;

/** Controller handling for every screen and dialog. A chooses, B goes back and a drop-down opens as a list. */
final class Gamepad {
    static final String DIALOG_HINT = "D-pad move  ·  A choose  ·  B close";

    interface Dispatch {
        boolean dispatch(KeyEvent event);
    }

    private Gamepad() {}

    /**
     * Handles A and B for one window. Returns true when the key was used, false to let it go on as usual.
     * Both act when the button comes up, so the release can't land in a window they just opened or closed.
     */
    static boolean handle(KeyEvent event, Window window, Runnable back, Dispatch pass) {
        boolean up = event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled();
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_BUTTON_A: {
                View focused = window.getCurrentFocus();
                if (focused instanceof Spinner) {
                    if (up) chooseFrom((Spinner) focused);
                    return true;
                }
                return pass.dispatch(new KeyEvent(event.getDownTime(), event.getEventTime(), event.getAction(),
                    KeyEvent.KEYCODE_DPAD_CENTER, event.getRepeatCount(), event.getMetaState()));
            }
            case KeyEvent.KEYCODE_BUTTON_B:
                if (up && !hideKeyboard(window)) back.run();
                return true;
            default:
                return false;
        }
    }

    /** Closes the on-screen keyboard if it is up. True when it was. */
    static boolean hideKeyboard(Window window) {
        View focused = window.getCurrentFocus();
        WindowInsets insets = window.getDecorView().getRootWindowInsets();
        if (!(focused instanceof EditText) || insets == null || !insets.isVisible(WindowInsets.Type.ime())) {
            return false;
        }
        InputMethodManager keyboard = focused.getContext().getSystemService(InputMethodManager.class);
        keyboard.hideSoftInputFromWindow(focused.getWindowToken(), 0);
        return true;
    }

    /** Shows a drop-down's choices as a list dialog, which a controller can work, and picks the chosen one. */
    static void chooseFrom(Spinner spinner) {
        SpinnerAdapter adapter = spinner.getAdapter();
        if (adapter == null || adapter.getCount() == 0) {
            return;
        }
        CharSequence[] labels = new CharSequence[adapter.getCount()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = String.valueOf(adapter.getItem(i));
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(spinner.getContext())
            .setSingleChoiceItems(labels, spinner.getSelectedItemPosition(), (dialog, which) -> {
                spinner.setSelection(which);
                dialog.dismiss();
            });
        Object label = spinner.getTag();
        AlertDialog dialog = show(builder, label == null ? "Choose" : label.toString());
        ListView list = dialog.getListView();
        int chosen = spinner.getSelectedItemPosition();
        // the list isn't laid out yet when show() returns, so the cursor is placed once it is
        list.post(() -> {
            list.requestFocus();
            list.setSelection(chosen);
        });
    }

    /** Shows a dialog with its title, the button help under it, and A and B wired up. */
    static AlertDialog show(AlertDialog.Builder builder, String title) {
        builder.setCustomTitle(titleView(builder.getContext(), title));
        AlertDialog dialog = builder.create();
        dialog.setOnKeyListener((shown, code, event) ->
            handle(event, dialog.getWindow(), dialog::cancel, dialog.getWindow()::superDispatchKeyEvent));
        dialog.show();
        if (dialog.getListView() == null) {
            // a question starts on the safe answer, so a stray A press can't delete anything
            Button safe = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            if (safe == null || safe.getVisibility() != View.VISIBLE) {
                safe = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            }
            if (safe != null) {
                Button button = safe;
                button.post(button::requestFocus);
            }
        }
        return dialog;
    }

    private static View titleView(Context context, String title) {
        float dp = context.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (24 * dp), (int) (18 * dp), (int) (24 * dp), (int) (6 * dp));
        TextView name = new TextView(context);
        name.setText(title);
        name.setTextSize(20);
        name.setTextColor(0xFFFFFFFF);
        TextView hint = new TextView(context);
        hint.setText(DIALOG_HINT);
        hint.setTextSize(12);
        hint.setTextColor(context.getColor(R.color.muted));
        box.addView(name);
        box.addView(hint);
        return box;
    }
}
