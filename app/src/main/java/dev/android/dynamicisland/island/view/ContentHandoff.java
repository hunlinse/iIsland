package dev.android.dynamicisland.island.view;

import dev.android.dynamicisland.island.graphics.Easing;
import dev.android.dynamicisland.settings.ModuleSettings;

/** Shared, reversible crossfade: compact and expanded content always have complementary weights. */
final class ContentHandoff {
    private static final long DURATION_MS = 220;
    /** Let the compact UI resolve after the crossfade, while the card finishes being absorbed. */
    private static final long COMPACT_FOCUS_MS = 380;
    final boolean expanding;
    final float fromExpanded;
    private final long start;
    private final long duration;
    private final float fromCompactBlur;
    private final long focusDuration;

    ContentHandoff(ContentHandoff previous, boolean expanding, long now) {
        this(previous,expanding,now,DURATION_MS,COMPACT_FOCUS_MS);
    }

    /** Keep the foreground transition in step with iMotion's geometry. */
    static ContentHandoff iMode(ContentHandoff previous,boolean expanding,long now) {
        return new ContentHandoff(previous,expanding,now,310,390);
    }

    private ContentHandoff(ContentHandoff previous,boolean expanding,long now,long crossfadeMs,long focusMs) {
        this.expanding = expanding;
        fromExpanded = previous == null ? (expanding ? 0 : 1) : previous.expanded(now);
        fromCompactBlur = previous == null ? (expanding ? 0 : 1) : previous.compactBlur(now);
        start = now;
        float speed = ModuleSettings.animationSpeed();
        duration = Math.max(1, Math.round(crossfadeMs / speed * Math.abs((expanding ? 1 : 0) - fromExpanded)));
        focusDuration = expanding ? duration : Math.max(1, Math.round(focusMs / speed * fromCompactBlur));
    }

    float expanded(long now) {
        float progress = Easing.easeInOut(IslandView.clamp01((now - start) / (float)duration));
        return Easing.lerp(fromExpanded, expanding ? 1 : 0, progress);
    }

    float compact(long now) { return 1 - expanded(now); }
    float compactBlur(long now) {
        float progress = Easing.easeInOut(IslandView.clamp01((now - start) / (float)focusDuration));
        return Easing.lerp(fromCompactBlur, expanding ? 1 : 0, progress);
    }

    boolean finished(long now) { return now - start >= Math.max(duration, focusDuration); }
}
