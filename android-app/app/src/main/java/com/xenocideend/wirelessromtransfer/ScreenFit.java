package com.xenocideend.wirelessromtransfer;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;

/** Fits screens to any display size: how many library panes fit, and rows that stack on a narrow screen. */
final class ScreenFit {
    /** Systems list, games, and the details panel side by side, or fewer as the screen narrows. */
    enum Panes { ONE, TWO, THREE }

    static final float TWO_PANES_DP = 600;
    static final float THREE_PANES_DP = 720;
    static final float NARROW_ROWS_DP = 600;
    static final float SHORT_DP = 420;

    private ScreenFit() {}

    static Panes panes(float widthDp) {
        if (widthDp >= THREE_PANES_DP) {
            return Panes.THREE;
        }
        return widthDp >= TWO_PANES_DP ? Panes.TWO : Panes.ONE;
    }

    /** The window's width in dp at the size the app draws at, so a bigger UI size counts as a narrower screen. */
    static float widthDp(Activity activity) {
        int pixels = activity.getWindowManager().getCurrentWindowMetrics().getBounds().width();
        return pixels / activity.getResources().getDisplayMetrics().density;
    }

    static float heightDp(Activity activity) {
        int pixels = activity.getWindowManager().getCurrentWindowMetrics().getBounds().height();
        return pixels / activity.getResources().getDisplayMetrics().density;
    }

    /** Rows stack only on a narrow upright screen. A short wide one has no height to spare for it. */
    static boolean stackRows(float widthDp, float heightDp) {
        return widthDp < NARROW_ROWS_DP && heightDp >= widthDp;
    }

    static boolean narrow(Activity activity) {
        return stackRows(widthDp(activity), heightDp(activity));
    }

    /** Too short for the button help line as well as the library. */
    static boolean isShort(float heightDp) {
        return heightDp < SHORT_DP;
    }

    /** Lays a row of things out as a column on a narrow screen, and back as a row on a wide one. */
    static void stack(LinearLayout row, boolean narrow) {
        row.setOrientation(narrow ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) child.getLayoutParams();
            float[] wide = (float[]) child.getTag(R.id.fit_row_width);
            if (wide == null) {
                wide = new float[] {params.width, params.weight};
                child.setTag(R.id.fit_row_width, wide);
            }
            // a stretchy part of the row would get no width at all in a column
            boolean stretches = wide[1] > 0;
            params.width = narrow && stretches ? LinearLayout.LayoutParams.MATCH_PARENT : (int) wide[0];
            params.weight = narrow ? 0 : wide[1];
            child.setLayoutParams(params);
        }
    }
}
