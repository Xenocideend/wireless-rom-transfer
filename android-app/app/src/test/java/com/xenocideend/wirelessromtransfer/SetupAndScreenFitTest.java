package com.xenocideend.wirelessromtransfer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SetupAndScreenFitTest {
    @Test
    public void aFreshInstallStartsAtTheWelcome() {
        assertEquals(SetupActivity.WELCOME, SetupActivity.firstMissingStep(false, false, false));
        assertEquals(SetupActivity.WELCOME, SetupActivity.firstMissingStep(true, false, false));
    }

    @Test
    public void aPartlySetUpAppStartsAtWhatsMissing() {
        assertEquals(SetupActivity.FILES, SetupActivity.firstMissingStep(false, true, true));
        assertEquals(SetupActivity.FILES, SetupActivity.firstMissingStep(false, false, true));
        assertEquals(SetupActivity.FOLDERS, SetupActivity.firstMissingStep(true, false, true));
        assertEquals(SetupActivity.PAIR, SetupActivity.firstMissingStep(true, true, false));
    }

    @Test
    public void aSetUpAppSkipsSetup() {
        assertEquals(SetupActivity.DONE, SetupActivity.firstMissingStep(true, true, true));
    }

    @Test
    public void panesDropAsTheScreenNarrows() {
        assertEquals(ScreenFit.Panes.THREE, ScreenFit.panes(960));
        assertEquals(ScreenFit.Panes.THREE, ScreenFit.panes(720));
        assertEquals(ScreenFit.Panes.TWO, ScreenFit.panes(719));
        assertEquals(ScreenFit.Panes.TWO, ScreenFit.panes(600));
        assertEquals(ScreenFit.Panes.ONE, ScreenFit.panes(599));
        assertEquals(ScreenFit.Panes.ONE, ScreenFit.panes(360));
    }

    @Test
    public void rowsStackOnlyOnANarrowUprightScreen() {
        assertTrue(ScreenFit.stackRows(411, 891));
        assertFalse("a short wide screen keeps its rows", ScreenFit.stackRows(548, 308));
        assertFalse(ScreenFit.stackRows(768, 432));
        assertTrue(ScreenFit.isShort(308));
        assertFalse(ScreenFit.isShort(432));
    }

    @Test
    public void uiSizeScalesTheDensity() {
        assertEquals(420, UiSize.NORMAL.densityFor(420));
        assertEquals(546, UiSize.EXTRA_LARGE.densityFor(420));
        assertEquals(357, UiSize.SMALL.densityFor(420));
        assertEquals("never below the lowest density", 120, UiSize.SMALL.densityFor(120));
    }

    @Test
    public void anUnknownStoredSizeFallsBackToNormal() {
        assertEquals(UiSize.LARGE, UiSize.parse("LARGE"));
        assertEquals(UiSize.NORMAL, UiSize.parse("HUGE"));
        assertEquals(UiSize.NORMAL, UiSize.parse(null));
    }
}
