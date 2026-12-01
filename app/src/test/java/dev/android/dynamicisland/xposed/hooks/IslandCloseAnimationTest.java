package dev.android.dynamicisland.xposed.hooks;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;

import java.util.WeakHashMap;

import org.junit.Test;

public class IslandCloseAnimationTest {
    @Test public void landscapeCapsulesAreRecognizedOnBothSidesAndAtTheTop() {
        assertEquals(IslandCloseAnimation.LEFT, IslandCloseAnimation.cameraEdge(14, 415, 82, 665, 2340, 1080));
        assertEquals(IslandCloseAnimation.RIGHT, IslandCloseAnimation.cameraEdge(2258, 415, 2326, 665, 2340, 1080));
        assertEquals(IslandCloseAnimation.TOP, IslandCloseAnimation.cameraEdge(1010, 24, 1330, 95, 2340, 1080));
        assertEquals(IslandCloseAnimation.NO_EDGE, IslandCloseAnimation.cameraEdge(1010, 920, 1330, 995, 2340, 1080));
        assertEquals(IslandCloseAnimation.NO_EDGE, IslandCloseAnimation.cameraEdge(0, 0, 0, 0, 2340, 1080));
        assertEquals(IslandCloseAnimation.TOP, IslandCloseAnimation.cameraEdge(410, 12, 670, 95, 1080, 2340));
    }

    @Test public void sidewaysApproachTurnsTheTopEdgeTowardTheCapsule() {
        assertEquals(0, IslandCloseAnimation.approachAngle(0, 90, 30, 1), .001f);
        assertEquals(0, IslandCloseAnimation.approachAngle(120, 90, 30, 0), .001f);
        assertEquals(13.2825f, IslandCloseAnimation.approachAngle(40, 80, 30, .5f), .001f);
        assertEquals(-38, IslandCloseAnimation.approachAngle(-120, 10, 30, 1), .001f);
    }

    @Test
    public void holdsTheWindowUntilTheApproachAndGivesWayAtContact() {
        assertEquals(0.95f, IslandCloseAnimation.lateAlpha(0.0f, 3.0f), 0.001f);
        float approaching = IslandCloseAnimation.lateAlpha(0.0f, 1.4f);
        assertTrue(approaching > 0.4f && approaching < 0.8f);
        assertEquals(0.0f, IslandCloseAnimation.lateAlpha(0.0f, 0.0f), 0.001f);
        assertEquals(0.85f, IslandCloseAnimation.lateAlpha(0.85f, 0.0f), 0.001f);
    }

    @Test
    public void retainsNearbyDirectionAndSignalsOnceEvenIfTheWindowRecenters() {
        var armed = new WeakHashMap<Object, Float>();
        Object player = new Object();
        assertNull(IslandCloseAnimation.contactDirection(armed, player, 1f, 1.5f));
        assertNull(IslandCloseAnimation.contactDirection(armed, player, 12f, 2f));
        assertNull(IslandCloseAnimation.contactDirection(armed, player, 4f, .04f));
        assertEquals(0f, IslandCloseAnimation.contactDirection(armed, player, 3.2f, 0f), .001f);
        for (float direction : new float[]{-1, 1}) {
            assertNull(IslandCloseAnimation.contactDirection(armed, player, 6f, 1.5f * direction));
            assertNull(IslandCloseAnimation.contactDirection(armed, player, 3.4f, .2f * direction));
            assertEquals(direction, IslandCloseAnimation.contactDirection(armed, player, 3.2f, 0f), .001f);
            assertNull(IslandCloseAnimation.contactDirection(armed, player, .5f, 0f));
        }
    }

    @Test
    public void upperEdgeIsPulledContinuouslyTowardTheCapsule() {
        assertEquals(0f, IslandCloseAnimation.approachPull(100f, 7f, 1f), .001f);
        assertEquals(0f, IslandCloseAnimation.approachPull(0f, 1f, 1f), .001f);
        assertEquals(50f, IslandCloseAnimation.approachPull(100f, 4f, 1f), .001f);
        assertEquals(-100f, IslandCloseAnimation.approachPull(-100f, 1f, 1f), .001f);
    }

    @Test
    public void theWindowStartsNarrowingGentlyFromFullScreen() {
        assertEquals(0.0f, IslandCloseAnimation.squeezeStrength(18.0f, 18.0f), 0.001f);
        float firstPart = IslandCloseAnimation.squeezeStrength(16.0f, 18.0f);
        assertTrue(firstPart > 0.0f && firstPart < 0.08f);
        assertEquals(0.5f, IslandCloseAnimation.squeezeStrength(9.9f, 18.0f), 0.001f);
        assertEquals(0.5f, IslandCloseAnimation.squeezeStrength(12.9f, 24.0f), 0.001f);
        assertEquals(1.0f, IslandCloseAnimation.squeezeStrength(1.8f, 18.0f), 0.001f);
    }

    @Test
    public void blurBeginsEarlierAndBuildsDuringTheApproach() {
        assertEquals(0.0f, IslandWindowBlur.blurAlpha(13.4f), 0.001f);
        assertEquals(0.5f, IslandWindowBlur.blurAlpha(8.4f), 0.001f);
        assertTrue(IslandWindowBlur.blurAlpha(7.0f) > 0.7f);
        assertEquals(1.0f, IslandWindowBlur.blurAlpha(3.4f), 0.001f);
    }

    @Test
    public void sharpFrameDisappearsWhenTheSoftOutlineTakesOver() {
        assertEquals(0.8f, IslandWindowBlur.remainingLiveAlpha(0.8f, 0.0f), 0.001f);
        float live = IslandWindowBlur.remainingLiveAlpha(0.8f, 0.5f);
        assertEquals(0.8f, 0.4f + live * (1.0f - 0.4f), 0.001f);
        assertEquals(0.0f, IslandWindowBlur.remainingLiveAlpha(0.8f, 1.0f), 0.001f);
    }

    @Test
    public void theApproachNarrowsOversizedFramesToTheCapsule() {
        assertEquals(1.0f, IslandCloseAnimation.approachScale(400.0f, 150.0f, 0.0f), 0.001f);
        assertEquals(0.375f, IslandCloseAnimation.approachScale(400.0f, 150.0f, 1.0f), 0.001f);
        assertEquals(1.0f, IslandCloseAnimation.approachScale(100.0f, 150.0f, 1.0f), 0.001f);
    }

    @Test
    public void windowStaysTallOnApproachAndShortensAtContact() {
        assertEquals(185.0f, IslandCloseAnimation.approachHeight(100.0f, 3.0f), 0.001f);
        assertEquals(185.0f, IslandCloseAnimation.approachHeight(100.0f, 1.35f), 0.001f);
        assertEquals(137.5f, IslandCloseAnimation.approachHeight(100.0f, 0.725f), 0.001f);
        assertEquals(90.0f, IslandCloseAnimation.approachHeight(100.0f, 0.25f), 0.001f);
    }

    @Test
    public void softBlurPrecedesTheStrongerBlurAndNewLayersFadeIn() {
        assertTrue(IslandWindowBlur.blurAlpha(7.0f) > 0.0f);
        assertEquals(0.0f, IslandWindowBlur.strongBlurAlpha(8.0f), 0.001f);
        assertEquals(0.5f, IslandWindowBlur.strongBlurAlpha(4.95f), 0.001f);
        assertEquals(1.0f, IslandWindowBlur.strongBlurAlpha(1.9f), 0.001f);
        assertEquals(0.0f, IslandWindowBlur.readinessAlpha(0), 0.001f);
        assertEquals(0.5f, IslandWindowBlur.readinessAlpha(55), 0.001f);
        assertEquals(1.0f, IslandWindowBlur.readinessAlpha(110), 0.001f);
    }

    @Test
    public void silhouetteStaysOpaqueThroughContactAndFitsInsideTheCapsule() {
        assertEquals(0.6f, IslandWindowBlur.silhouetteAlpha(4.0f, 0.6f), 0.001f);
        assertEquals(0.98f, IslandWindowBlur.silhouetteAlpha(1.35f, 0.3f), 0.001f);
        assertEquals(0.0f, IslandWindowBlur.capsuleMerge(1.55f), 0.001f);
        assertEquals(0.5f, IslandWindowBlur.capsuleMerge(0.925f), 0.001f);
        assertEquals(1.0f, IslandWindowBlur.capsuleMerge(0.25f), 0.001f);
    }

    @Test
    public void topDocksBeforeTheLowerEdgeRetracts() {
        assertEquals(0.0f, IslandWindowBlur.capsuleDock(3.65f), 0.001f);
        assertTrue(IslandWindowBlur.capsuleDock(2.0f) > 0.5f);
        assertEquals(0.0f, IslandWindowBlur.capsuleMerge(2.0f), 0.001f);
        assertEquals(1.0f, IslandWindowBlur.capsuleDock(1.25f), 0.001f);
        assertTrue(IslandWindowBlur.capsuleMerge(1.25f) < 0.5f);
    }
}
