package com.xenocideend.wirelessromtransfer;

/** How big text, tiles and buttons are drawn, on top of the screen's own size. */
enum UiSize {
    SMALL("Small", 0.85f),
    NORMAL("Normal", 1f),
    LARGE("Large", 1.15f),
    EXTRA_LARGE("Extra large", 1.3f);

    final String label;
    final float scale;

    UiSize(String label, float scale) {
        this.label = label;
        this.scale = scale;
    }

    static UiSize parse(String name) {
        for (UiSize size : values()) {
            if (size.name().equals(name)) {
                return size;
            }
        }
        return NORMAL;
    }

    /** The screen density to draw at, never below the lowest Android knows. */
    int densityFor(int deviceDensity) {
        return Math.max(120, Math.round(deviceDensity * scale));
    }
}
