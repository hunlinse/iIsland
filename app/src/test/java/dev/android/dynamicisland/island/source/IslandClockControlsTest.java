package dev.android.dynamicisland.island.source;

import static org.junit.Assert.*;
import org.junit.Test;
import dev.android.dynamicisland.island.graphics.Glyphs;
import dev.android.dynamicisland.island.model.IslandItem;

public class IslandClockControlsTest {
    @Test public void actionsKeepTheirMeaningWhileRunningOrPaused() {
        assertEquals(Glyphs.PAUSE, ActionWords.clockGlyph("timer_pause", "Приостановить"));
        assertEquals(Glyphs.PLAY, ActionWords.clockGlyph("stopwatch_resume", "Продолжить"));
        assertEquals(Glyphs.PLAY, ActionWords.clockGlyph("timer_pause_resume", "Продолжить"));
        assertEquals(Glyphs.CLOSE, ActionWords.clockGlyph("", "Отменить"));
        assertEquals(Glyphs.CLOSE, ActionWords.clockGlyph("timer_cancel", "Отмена"));
        assertEquals(0, ActionWords.clockGlyph("stopwatch_lap", "Круг"));
        assertEquals(0, ActionWords.clockGlyph("timer_add", "+1 мин"));
    }

    @Test public void frozenStopwatchAndNonClockActivitiesAreDistinct() {
        IslandItem item = new IslandItem("clock");
        item.kind = IslandItem.Kind.TIMER;
        item.trailing = IslandItem.Trailing.TEXT;
        item.trailingText = "1:02:34,51";
        assertTrue(item.isTimedClock());
        item.trailingText = "Будильник";
        assertFalse(item.isTimedClock());
        item.stopwatch = true;
        assertTrue(item.isTimedClock());
        item.kind = IslandItem.Kind.PEEK;
        assertFalse(item.isTimedClock());
    }
}
