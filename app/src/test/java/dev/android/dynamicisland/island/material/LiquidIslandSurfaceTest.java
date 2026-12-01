package dev.android.dynamicisland.island.material;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class LiquidIslandSurfaceTest {
    @Test public void theInitialBackdropFadesInWithoutOvershoot() {
        assertEquals(0, LiquidIslandSurface.captureFade(-1), 0);
        assertEquals(0, LiquidIslandSurface.captureFade(0), 0);
        float previous = 0;
        for (int time = 1; time <= 80; time++) {
            float next = LiquidIslandSurface.captureFade(time);
            assertTrue(next >= previous && next <= 1);
            previous = next;
        }
        assertEquals(1, previous, 0);
        assertEquals(1, LiquidIslandSurface.captureFade(1000), 0);
    }

    @Test public void shadeBlendStartsTransparentAndReachesFullCoverageGradually() {
        assertEquals(0f, LiquidIslandSurface.captureFade(0, 220), 0f);
        assertTrue(LiquidIslandSurface.captureFade(80, 220) < .4f);
        assertEquals(.5f, LiquidIslandSurface.captureFade(110, 220), .001f);
        assertEquals(1f, LiquidIslandSurface.captureFade(220, 220), 0f);
    }

    @Test public void blurRadiusIsContinuousAcrossTheSliderAndInDisplayPixels() {
        assertEquals(0, LiquidIslandSurface.blurRadius(0, 2.5f), 0);
        assertEquals(0, LiquidIslandSurface.blurRadius(-1, 2.5f), 0);
        float last = 0;
        for (int amount = 1; amount <= 100; amount++) {
            float next = LiquidIslandSurface.blurRadius(amount, 2.5f);
            assertTrue(next > last && next - last < 1f);
            last = next;
        }
        assertEquals(62.5f, last, 0);
        assertEquals(last, LiquidIslandSurface.blurRadius(101, 2.5f), 0);
    }

    @Test public void widerRefractionDevelopsContinuouslyAsTheIslandExpands() {
        assertEquals(0f, LiquidIslandSurface.cardDepth(34), 0);
        assertTrue(LiquidIslandSurface.cardDepth(64) > 0);
        assertTrue(LiquidIslandSurface.cardDepth(64) < LiquidIslandSurface.cardDepth(90));
        assertEquals(1f, LiquidIslandSurface.cardDepth(120), 0);
    }

    @Test public void foldedSideCardMatchesCompactOpticsAfterSwappingAxes() {
        float width = 32f, height = 118f, core = 12f, dp = 1f;
        assertEquals(LiquidIslandSurface.cardDepth(height, width, 0f),
                LiquidIslandSurface.cardDepth(width, height, 1f), .0001f);
        float compactCross = LiquidIslandSurface.cameraReach(width, core, dp, 1f);
        float compactAlong = LiquidIslandSurface.cameraReach(height, core, dp, 0f);
        assertEquals(width * .82f, compactCross, .0001f);
        assertEquals(height * .43f, compactAlong, .0001f);
        float fold = .999f;
        assertEquals(compactCross, LiquidIslandSurface.cameraReach(width, core, dp, fold), .02f);
        assertEquals(compactAlong, LiquidIslandSurface.cameraReach(height, core, dp, 1f - fold), .05f);
        assertEquals(LiquidIslandSurface.cardDepth(width, height, 1f),
                LiquidIslandSurface.cardDepth(width, height, fold), .0001f);
    }
}
