package dev.android.dynamicisland.island.view;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import dev.android.dynamicisland.island.graphics.Spring;
import org.junit.Test;

public final class CardSwipeOpacityTest {
    @Test public void aPageFadesBeforeItReachesItsRemovalPointOnEitherSide() {
        assertEquals(1f, Card.swipeOpacity(0f), 0f);
        assertEquals(1f, Card.swipeOpacity(.30f), 0f);
        float previous = 1f;
        for (int step = 31; step <= 100; step++) {
            float distance = step / 100f;
            float alpha = Card.swipeOpacity(distance);
            assertEquals(alpha, Card.swipeOpacity(-distance), 0f);
            assertTrue(alpha < previous && previous - alpha < .03f);
            previous = alpha;
        }
        assertEquals(0f, previous, 0f);
        assertEquals(0f, Card.swipeOpacity(1.05f), 0f);
    }

    @Test public void aShortSwipeCanReturnToTheSameOpacity() {
        Spring offset = new Spring(210f, .3f, .9f);
        float dragged = Card.swipeOpacity(offset.value() / 360f);
        assertTrue(dragged > 0f && dragged < 1f);
        offset.animateTo(0f);
        assertEquals(dragged, Card.swipeOpacity(offset.value() / 360f), 0f);
        for (int frame = 0; frame < 60 && !offset.isAtRest(); frame++) offset.step(1f / 60f);
        assertEquals(1f, Card.swipeOpacity(offset.value() / 360f), 0f);
    }

    @Test public void aCommittedSwipeIsInvisibleByTheTimeThePositionSettles() {
        Spring offset = new Spring(100f, .34f, .9f);
        offset.animateTo(360f);
        boolean invisibleBeforeRest = false;
        for (int frame = 0; frame < 120 && !offset.isAtRest(); frame++) {
            offset.step(1f / 120f);
            if (!offset.isAtRest() && Card.swipeOpacity(offset.value() / 360f) < .003f) invisibleBeforeRest = true;
        }
        assertTrue(offset.isAtRest());
        assertTrue(invisibleBeforeRest);
        assertEquals(0f, Card.swipeOpacity(offset.value() / 360f), 0f);
    }
}
