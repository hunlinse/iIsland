package dev.android.dynamicisland.island.view;

import static dev.android.dynamicisland.island.graphics.Easing.easeOutCubic;
import static dev.android.dynamicisland.island.graphics.Easing.clamp01;

import android.graphics.RectF;
import dev.android.dynamicisland.island.model.IslandItem;
import dev.android.dynamicisland.island.view.card.Btn;

/**
 * Press feedback of the card buttons: a quick ease-in while the finger is down and a damped wobble after
 * release. Only one button is pressed at a time; it is identified by its item and position.
 */
final class ButtonPress {
    private static final long DOWN_MS = 110;
    private static final long UP_MS = 380;
    private static final long MEDIA_DOWN_MS = 155;
    private static final long MEDIA_UP_MS = 230;
    /** Frequency factor of the damped wobble a released button performs. */
    private static final float WOBBLE_CYCLES = 1.6f;

    private final RectF pressed = new RectF();
    /** Key of the item whose button is pressed, so equally placed buttons of other cards stay still. */
    private String itemKey;
    private boolean held;
    private long downAt;
    private long upAt;
    private float amountAtRelease;
    private float amountAtPress;
    private boolean media;

    void press(Btn button, IslandItem item) {
        long now = IslandView.now();
        amountAtPress = matches(button, item) ? amount(now) : 0;
        media = item.isMedia;
        pressed.set(button.r);
        itemKey = item.key;
        held = true;
        downAt = now;
        upAt = 0L;
    }

    void release() {
        if (!held) {
            return;
        }
        long t = IslandView.now();
        amountAtRelease = amount(t);
        held = false;
        upAt = t;
    }

    boolean animating() {
        long now = IslandView.now();
        return held ? now - downAt < (media ? MEDIA_DOWN_MS : DOWN_MS)
                : upAt != 0 && now - upAt < (media ? MEDIA_UP_MS : UP_MS);
    }

    /** Press amount (about 0..1, negative during the wobble) for {@code button} of {@code item}. */
    float of(Btn button, IslandItem item) {
        return matches(button, item) ? amount(IslandView.now()) : 0f;
    }

    boolean matches(Btn button, IslandItem item) {
        return button != null && (held || upAt != 0) && item.key.equals(itemKey)
                && Math.abs(button.r.centerX() - pressed.centerX()) <= 1.0f
                && Math.abs(button.r.centerY() - pressed.centerY()) <= 1.0f;
    }

    private float amount(long t) {
        if (held) {
            float progress = (t - downAt) / (float) (media ? MEDIA_DOWN_MS : DOWN_MS);
            float eased = media ? smooth(progress) : easeOutCubic(progress);
            return amountAtPress + (1 - amountAtPress) * eased;
        }
        if (upAt == 0) {
            return 0.0f;
        }
        if (media) return amountAtRelease * (1 - smooth((t - upAt) / (float) MEDIA_UP_MS));
        float u = (t - upAt) / (float) UP_MS;
        if (u >= 1.0f) {
            return 0.0f;
        }
        return amountAtRelease * ((float) (Math.cos(u * Math.PI * WOBBLE_CYCLES) * (1.0f - u) * (1.0f - u)));
    }
    private static float smooth(float progress) {
        float t = clamp01(progress);
        return t * t * (3 - 2 * t);
    }
}
