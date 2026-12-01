package dev.android.dynamicisland.island.view.card;

import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.text.StaticLayout;
import android.text.TextPaint;
import dev.android.dynamicisland.island.graphics.Colors;
import dev.android.dynamicisland.island.graphics.Glyphs;
import dev.android.dynamicisland.island.model.IslandItem;
import dev.android.dynamicisland.island.view.IslandView;
import dev.android.dynamicisland.island.view.TimeFormat;
import dev.android.dynamicisland.island.view.media.MediaFx;

/**
 * Music player layout for the island and the notification shade.
 *
 * The seek bar can be dragged ({@link #onSeekBar}, {@link #fractionAt}); while dragging, the view keeps this
 * body in {@code owner.seekBody} and the dragged position is shown instead of the playback position.
 */
public final class MediaBody extends CardBody {
    private static final float ART_CORNER_DP = 12.0f;
    /** Gap between art and text, and between lines of text. */
    private static final float ART_TEXT_GAP_DP = 14.0f;
    private static final float TEXT_LINE_GAP_DP = 3.0f;
    private static final float TILE_CORNER_DP = 9.0f;
    /** Horizontal centres of the five controls as a fraction of the content width. */
    private static final float CUSTOM_LEFT_AT = 0.08f;
    private static final float PREV_AT = 0.3f;
    private static final float PLAY_AT = 0.5f;
    private static final float NEXT_AT = 0.7f;
    private static final float CUSTOM_RIGHT_AT = 0.92f;
    /** Size of the previous / next / custom buttons relative to the play button. */
    private static final float SIDE_BUTTON_RATIO = 0.84f;
    /** Slide-up distance of a row while it fades in. */
    private static final float ROW_SLIDE_DP = 8.0f;
    private static final String NO_DURATION = "--:--";

    private final boolean island;
    final float art;
    final StaticLayout artist;
    float barLeft;
    float barRight;
    final float controlH;
    final float controlsTop;
    /** "Device . 80%" line shown under the artist when playing on another output. */
    final StaticLayout output;
    private final Paint glowPaint;
    final float pad;
    final float seekTop;
    /** Size of the app tile at the top right. */
    final float tile;
    final StaticLayout title;
    private final TextPaint titlePaint;
    private final TextPaint artistPaint;
    private final Paint seekPaint;
    private final float headerTop;
    private final float artTextGap;
    private final float textLineGap;
    private final RectF glowRect;
    private long clockSecond=Long.MIN_VALUE,durationSecond=Long.MIN_VALUE;
    private String clockText,durationText;
    private long remainingSecond = Long.MIN_VALUE;
    private String remainingText;

    public MediaBody(IslandView owner, IslandItem item, float w) {
        this(owner, item, w, false);
    }

    public MediaBody(IslandView owner, IslandItem item, float w, boolean island) {
        super(owner, item, w);
        this.island = island;
        pad = owner.dp(island ? 20f : 18f);
        art = island ? Math.min(owner.dp(76), w * .184f) : owner.dp(56);
        tile = owner.dp(island ? 25f : 32f);
        controlH = owner.dp(island ? 48f : 52f);
        headerTop = island ? owner.dp(21f) : pad;
        artTextGap = owner.dp(island ? 15f : ART_TEXT_GAP_DP);
        textLineGap = owner.dp(island ? 2f : TEXT_LINE_GAP_DP);
        titlePaint = new TextPaint(owner.mediaTitlePaint());
        artistPaint = new TextPaint(owner.mediaArtistPaint());
        seekPaint = new Paint(owner.smallPaint);
        if (island) {
            titlePaint.setTextSize(titlePaint.getTextSize() * .92f);
            artistPaint.setTextSize(artistPaint.getTextSize() * .90f);
            seekPaint.setTextSize(seekPaint.getTextSize() * .78f);
        }
        glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        glowRect = new RectF();
        glowPaint.setMaskFilter(new BlurMaskFilter(owner.dp(5.0f), BlurMaskFilter.Blur.NORMAL));
        int textWidth = Math.max(1, Math.round(((((w - (pad * 2.0f)) - art) - artTextGap) - tile) - owner.dp(10.0f)));
        title = item.title == null ? null : IslandView.layout(item.title, titlePaint, textWidth, 1);
        artist = item.subtitle != null ? IslandView.layout(item.subtitle, artistPaint, textWidth, 1) : null;
        String outputText = null;
        if (item.mediaOutput != null) {
            outputText = item.mediaOutput.toString() + (item.mediaOutputBattery >= 0 ? " · " + item.mediaOutputBattery + "%" : "");
        }
        output = outputText == null ? null
                : IslandView.layout(outputText, owner.smallPaint, Math.max(1, textWidth - Math.round(owner.dp(18.0f))), 1);
        float headerHeight = art;
        if (island) {
            float textHeight = (title != null ? title.getHeight() : 0)
                    + (artist != null ? textLineGap + artist.getHeight() : 0)
                    + (output != null ? textLineGap + output.getHeight() : 0);
            headerHeight = Math.max(art, textHeight);
        }
        // Keep the expanded player proportional across phone densities and display widths.
        // When larger system text needs room, the header can increase the height further.
        float extraHeight = island ? Math.max(0, w * .55f
                - (headerTop + headerHeight + controlH + owner.dp(46))) : 0;
        seekTop = headerTop + headerHeight + owner.dp(island ? 12f : 16f) + extraHeight * .42f;
        controlsTop = seekTop + owner.dp(island ? 21f : 24f) + extraHeight * .30f;
        String totalText = item.mediaDuration > 0 ? (island ? "−" : "") + formatTime(item.mediaDuration) : NO_DURATION;
        float timeGap = owner.dp(island ? 7f : 10f);
        String elapsedTemplate = island && item.mediaDuration < 600_000 ? "0:00" : "00:00";
        if (island && item.mediaDuration >= 3_600_000) elapsedTemplate = formatTime(item.mediaDuration);
        barLeft = pad + seekPaint.measureText(elapsedTemplate) + timeGap;
        barRight = w - pad - seekPaint.measureText(totalText) - timeGap;
        float span = w - (pad * 2.0f);
        if (item.mediaCustom.size() > 0) {
            addCustom(item.mediaCustom.get(0), pad + (island ? .075f : CUSTOM_LEFT_AT) * span);
        }
        addControl(island ? Glyphs.PREV_DOUBLE : Glyphs.PREV, pad + (PREV_AT * span), item.mediaPrev, false);
        addControl(item.playing ? Glyphs.PAUSE : Glyphs.PLAY, pad + (PLAY_AT * span), item.mediaPlayPause, true);
        addControl(island ? Glyphs.NEXT_DOUBLE : Glyphs.NEXT, pad + (NEXT_AT * span), item.mediaNext, false);
        if (item.mediaCustom.size() > 1) {
            addCustom(item.mediaCustom.get(1), pad + (island ? .925f : CUSTOM_RIGHT_AT) * span);
        }
        h = controlsTop + controlH + owner.dp(island ? 13f : 14f) + extraHeight * .28f;
    }

    /** Whether ({@code lx}, {@code ly}) in body coordinates is on the seek bar and the item can seek. */
    public boolean onSeekBar(float lx, float ly) {
        float barCenterY = seekTop + owner.dp(7.0f);
        float touchBottom = barCenterY + owner.dp(18.0f);
        if (island) touchBottom = Math.min(touchBottom, controlsTop);
        return item.mediaSeek != null && item.mediaDuration > 0
                && ly > barCenterY - owner.dp(18.0f) && ly < touchBottom
                && lx > barLeft - owner.dp(12.0f) && lx < barRight + owner.dp(12.0f);
    }

    /** Position on the seek bar (0..1) for a touch at {@code lx}. */
    public float fractionAt(float lx) {
        return IslandView.clamp01((lx - barLeft) / Math.max(1.0f, barRight - barLeft));
    }

    private void addControl(int glyph, float centerX, Runnable onTap, boolean circle) {
        Btn b = new Btn();
        if (island && onTap == null) return;
        b.glyph = glyph;
        if (island) b.glyphSize = owner.dp(circle ? 36f : 30f);
        b.circle = circle && !island;
        b.bg = Colors.CONTROL_FILL;
        b.run = onTap;
        float size = controlH;
        if (!circle) {
            size *= SIDE_BUTTON_RATIO;
        }
        b.r.set(centerX - (size / 2.0f), controlsTop + ((controlH - size) / 2.0f), (size / 2.0f) + centerX, controlsTop + ((controlH + size) / 2.0f));
        buttons.add(b);
    }

    /** Custom player action (shuffle, repeat, like ...): its icon, or its title when it has no icon. */
    private void addCustom(IslandItem.Action action, float centerX) {
        Btn btn = new Btn();
        btn.icon = action.icon;
        String label = null;
        if (action.icon == null && action.title != null) {
            label = action.title.toString();
        }
        btn.label = label;
        btn.circle = true;
        btn.bg = Colors.TRANSPARENT_MARK;
        if (island) {
            btn.glyphSize = owner.dp(17);
            btn.foreground = 0xFFA9B2BD;
        }
        btn.run = action.runnable;
        float size = controlH * SIDE_BUTTON_RATIO;
        btn.r.set(centerX - (size / 2.0f), controlsTop + ((controlH - size) / 2.0f), (size / 2.0f) + centerX, controlsTop + ((controlH + size) / 2.0f));
        buttons.add(btn);
    }

    @Override
    public void draw(Canvas c, float x, float y, float alpha, long elapsed) {
        long now = IslandView.now();
        MediaFx fx = owner.mediaFx(item);
        fx.advance(now);
        float slide = owner.dp(ROW_SLIDE_DP);
        float header = rowAlpha(elapsed, 0);
        float topAlpha = alpha * header;
        float topDy = (1f - header) * slide;
        fx.drawArt(c, x + pad, y + headerTop + topDy, art, topAlpha, owner.dp(island ? 11f : ART_CORNER_DP), now);
        drawTexts(c, x, y, topDy, topAlpha);
        if (island) {
            float centerX = x + w - pad - tile / 2.0f;
            float centerY = y + headerTop + topDy + art / 2;
            int save = c.save();
            c.scale(1.06f, 1.30f, centerX, centerY);
            owner.drawMediaWaveform(c, item, centerX, centerY, topAlpha, now);
            c.restoreToCount(save);
        } else {
            drawAppTile(c, x, y, topDy, topAlpha);
        }
        float seekProgress = rowAlpha(elapsed, 1);
        drawSeekRow(c, x, y + seekTop + (1f - seekProgress) * slide + owner.dp(7f),
                alpha * seekProgress, fx, now);
        float controlsProgress = rowAlpha(elapsed, 2);
        drawButtons(c, x, y + (1f - controlsProgress) * slide, alpha * controlsProgress);
    }

    /** The glow, stretched to the card's current shape so it always fills the card edge to edge. */
    @Override public MediaFx materialMusic() { return owner.mediaFx(item); }

    @Override
    public void drawBackground(Canvas c, RectF frame, float alpha) {
        long now = IslandView.now();
        MediaFx fx = owner.mediaFx(item);
        fx.advance(now);
        int save = c.save();
        c.translate(frame.left, frame.top);
        c.scale(frame.width() / w, frame.height() / h);
        fx.drawGlow(c, 0.0f, 0.0f, w, h, alpha, now);
        c.restoreToCount(save);
    }

    /** Title, artist and output lines, vertically centred next to the art. */
    private void drawTexts(Canvas c, float x, float y, float dy, float alpha) {
        float textX = x + pad + art + artTextGap;
        float gap = textLineGap;
        float textHeight = (title != null ? title.getHeight() : 0)
                + (artist != null ? gap + artist.getHeight() : 0.0f)
                + (output != null ? gap + output.getHeight() : 0.0f);
        float lineY = y + headerTop + dy + (island ? Math.max(0, (art - textHeight) / 2.0f) : (art - textHeight) / 2.0f);
        if (title != null) {
            titlePaint.setColor(Colors.withAlpha(Colors.WHITE, alpha));
            IslandView.drawLayout(c, title, textX, lineY);
            lineY += title.getHeight() + gap;
        }
        if (artist != null) {
            artistPaint.setColor(Colors.withAlpha(Colors.TEXT_ARTIST, alpha));
            IslandView.drawLayout(c, artist, textX, lineY);
            lineY += artist.getHeight() + gap;
        }
        if (output != null) {
            owner.smallPaint.setColor(Colors.withAlpha(Colors.TEXT_SECONDARY, alpha));
            float outputIconSize = owner.dp(13.0f);
            if (item.mediaOutputIcon != null) {
                owner.drawDrawable(c, item.mediaOutputIcon, false, Colors.withAlpha(Colors.WHITE, alpha), textX, lineY + ((output.getHeight() - outputIconSize) / 2.0f), outputIconSize, alpha, 0.0f);
            }
            IslandView.drawLayout(c, output, textX + owner.dp(18.0f), lineY);
        }
    }

    /** Small tile at the top right showing the player app (a glyph on a dark tile, or the app icon). */
    private void drawAppTile(Canvas c, float x, float y, float dy, float alpha) {
        if (item.appGlyph == null && item.appIcon == null) {
            return;
        }
        float tileLeft = ((x + w) - pad) - tile;
        float tileTop = y + pad + dy;
        if (item.appGlyph != null) {
            owner.tmpRect.set(tileLeft, tileTop, tile + tileLeft, tile + tileTop);
            owner.fillPaint.setColor(Colors.withAlpha(Colors.TRACK, alpha));
            c.drawRoundRect(owner.tmpRect, owner.dp(TILE_CORNER_DP), owner.dp(TILE_CORNER_DP), owner.fillPaint);
            float glyphSize = tile * 1.25f;
            owner.drawDrawable(c, item.appGlyph, false, Colors.WHITE, ((tile - glyphSize) / 2.0f) + tileLeft, ((tile - glyphSize) / 2.0f) + tileTop, glyphSize, alpha, 0.0f);
        } else {
            owner.drawDrawable(c, item.appIcon, true, 0, tileLeft, tileTop, tile, alpha, owner.dp(TILE_CORNER_DP));
        }
    }

    private String formatTime(long ms) {
        return island ? TimeFormat.clock(ms) : TimeFormat.padded(ms);
    }

    /** Draws the time labels and the scrubber, with a thicker track during a drag. */
    private void drawSeekRow(Canvas c, float x, float centerY, float alpha, MediaFx fx, long now) {
        long position = fx.shownPosition(item, SystemClock.elapsedRealtime());
        long second=Math.max(0L,position)/1000;
        if(clockText==null||clockSecond!=second){clockSecond=second;clockText=formatTime(Math.max(0L,position));}
        long duration=item.mediaDuration>0 ? item.mediaDuration/1000 : -1;
        if(durationText==null||durationSecond!=duration){durationSecond=duration;durationText=item.mediaDuration>0 ? formatTime(item.mediaDuration) : NO_DURATION;}
        String current = clockText;
        String total = durationText;
        if (island && item.mediaDuration > 0) {
            long shownPosition = owner.seekBody == this ? (long) (item.mediaDuration * owner.seekFraction) : position;
            long remaining = Math.max(0L, item.mediaDuration - shownPosition) / 1000;
            if (remainingText == null || remainingSecond != remaining) {
                remainingSecond = remaining;
                remainingText = "−" + formatTime(remaining * 1000);
            }
            total = remainingText;
        }
        seekPaint.setColor(Colors.withAlpha(Colors.TEXT_SECONDARY, alpha));
        Paint.FontMetrics fm = seekPaint.getFontMetrics();
        float baseline = centerY - ((fm.ascent + fm.descent) / 2.0f);
        boolean dragged = owner.seekBody == this;
        if (!dragged) {
            c.drawText(current, x + pad, baseline, seekPaint);
        }
        float totalWidth = seekPaint.measureText(total);
        c.drawText(total, ((x + w) - pad) - totalWidth, baseline, seekPaint);
        float trackLeft = x + barLeft;
        float trackRight = x + barRight;
        if (dragged) {
            String draggedTime = formatTime((long) (Math.max(0L, item.mediaDuration) * owner.seekFraction));
            c.drawText(draggedTime, x + pad, baseline, seekPaint);
        }
        float barHeight = owner.dp(island ? 3f + 4f * owner.seekPressAmount(item) : dragged ? 7f : 3.5f);
        owner.tmpRect.set(trackLeft, centerY - (barHeight / 2.0f), trackRight, (barHeight / 2.0f) + centerY);
        owner.fillPaint.setColor(Colors.withAlpha(Colors.SEEK_TRACK, alpha));
        c.drawRoundRect(owner.tmpRect, barHeight / 2.0f, barHeight / 2.0f, owner.fillPaint);
        float fraction = 0.0f;
        if (dragged) {
            fraction = owner.seekFraction;
        } else if (item.mediaDuration > 0) {
            fraction = IslandView.clamp01(((float) position) / ((float) item.mediaDuration));
        }
        if (island) {
            if (fraction > 0.0f) {
                owner.tmpRect.right = trackLeft + (trackRight - trackLeft) * fraction;
                owner.fillPaint.setColor(Colors.withAlpha(0xFFD0D8E4, alpha));
                c.drawRoundRect(owner.tmpRect, barHeight / 2.0f, barHeight / 2.0f, owner.fillPaint);
            }
            return;
        }
        owner.tmpRect.right = Math.max(2.4f * barHeight, (trackRight - trackLeft) * fraction) + trackLeft;
        float head = owner.tmpRect.right;
        // pulses with the music while playing, dims when paused
        float glowAlpha = ((fx.liveness(now) * ((((float) Math.sin(fx.seekPhase)) * IslandView.PAUSED_SPEED) + 0.05f)) + 0.8f) * alpha;
        glowPaint.setColor(Colors.withAlpha(Colors.WHITE, 0.45f * glowAlpha));
        glowRect.set(Math.max(trackLeft, head - owner.dp(70.0f)), centerY - (barHeight / 2.0f), head, centerY + (barHeight / 2.0f));
        c.drawRoundRect(glowRect, barHeight / 2.0f, barHeight / 2.0f, glowPaint);
        glowPaint.setColor(Colors.withAlpha(Colors.WHITE, glowAlpha * 0.9f));
        c.drawCircle(head - (barHeight * 0.6f), centerY, 0.95f * barHeight, glowPaint);
        owner.fillPaint.setColor(Colors.withAlpha(Colors.SEEK_FILL, alpha));
        c.drawRoundRect(owner.tmpRect, barHeight / 2.0f, barHeight / 2.0f, owner.fillPaint);
    }
}
