package dev.android.dynamicisland.island.view.card;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextPaint;
import android.text.TextUtils;
import dev.android.dynamicisland.island.IslandText;
import dev.android.dynamicisland.island.graphics.Colors;
import dev.android.dynamicisland.island.graphics.Fonts;
import dev.android.dynamicisland.island.graphics.Glyphs;
import dev.android.dynamicisland.island.model.IslandItem;
import dev.android.dynamicisland.island.source.ActionWords;
import dev.android.dynamicisland.island.view.IslandView;

/** A clock has leading controls and a trailing time. A recording leads with its name and duration. */
public final class TimedActivityBody extends CardBody {
    private final boolean clock, stopwatch;
    private final int accent;
    private final TextPaint digits, caption;
    private final String title, clockKey;
    private final float gap, textLeft, textRight, middle, numberSize, captionSize;

    private final Paint.FontMetrics metrics = new Paint.FontMetrics();

    public TimedActivityBody(IslandView owner, IslandItem item, float width) {
        super(owner, item, width);
        clock = item.kind == IslandItem.Kind.TIMER;
        accent = clock ? Colors.CLOCK_AMBER : Colors.RECORD_RED;
        float pad = owner.dp(19);
        gap = owner.dp(9);
        digits = new TextPaint(owner.bigTimePaint);
        digits.setTypeface(Fonts.of(clock ? 400 : 500));
        numberSize = digits.getTextSize() * (clock ? 1.18f : .77f);
        digits.setTextSize(numberSize);
        caption = new TextPaint(clock ? owner.smallPaint : owner.mediaTitlePaint());
        captionSize = caption.getTextSize() * (clock ? 1.06f : 1f);
        caption.setTextSize(captionSize);
        String value = owner.trailingString(item);
        stopwatch = item.stopwatch || item.chronoMillis || value != null
                && (value.indexOf('.') >= 0 || value.indexOf(',') >= 0);
        String supplied = item.title == null ? "" : item.title.toString().trim();
        title = !supplied.isEmpty() && !supplied.equals(value) ? supplied : clock
                ? IslandText.get(owner.getContext(), stopwatch ? "island_stopwatch" : "island_timer")
                : item.appName == null ? "" : item.appName.toString();
        clockKey = item.key + "#activity-time";
        for (IslandItem.Action action : item.actions) {
            Btn button = control(action);
            // Pause/resume comes first even if the notification supplies cancel first.
            if (clock && (button.glyph == Glyphs.PLAY || button.glyph == Glyphs.PAUSE)) buttons.add(0, button);
            else buttons.add(button);
        }

        float diameter = owner.dp(44), available = Math.max(1, w - pad * 2);
        float controls = 0;
        for (Btn button : buttons) {
            float natural = button.circle ? diameter : owner.buttonPaint.measureText(button.label) + owner.dp(20);
            float buttonWidth = Math.min(Math.max(diameter, natural),
                    (available - gap * Math.max(0, buttons.size() - 1)) / buttons.size());
            button.r.set(0, 0, buttonWidth, diameter);
            controls += buttonWidth + gap;
        }
        if (!buttons.isEmpty()) controls -= gap;
        float preferredTimeRoom = IslandView.timeWidth(digits, value) + (clock && !stopwatch ? gap + owner.dp(40) : 0);
        float textMin = Math.max(owner.dp(82), Math.min(owner.dp(160), preferredTimeRoom));
        textMin = Math.max(textMin, Math.min(available, caption.measureText(title)));
        boolean stacked = !buttons.isEmpty() && available - controls - gap < textMin;
        float rowHeight = Math.max(owner.dp(clock ? (stopwatch ? 86 : 78) : 82),
                (clock ? numberSize : numberSize + caption.getTextSize()) + owner.dp(30));
        middle = rowHeight / 2;
        h = stacked ? rowHeight + diameter + owner.dp(12) : rowHeight;
        float left = stacked ? (width - controls) / 2 : clock ? pad : width - pad - controls;
        float top = stacked ? rowHeight : middle - diameter / 2;
        for (Btn button : buttons) {
            button.r.offset(left, top);
            left = button.r.right + gap;
        }
        float occupied = stacked || buttons.isEmpty() ? 0 : controls + gap;
        textLeft = pad + (clock ? occupied : 0);
        textRight = width - pad - (clock ? 0 : occupied);
    }

    private Btn control(IslandItem.Action action) {
        Btn button = new Btn();
        button.action = action;
        button.label = action.title == null ? "" : action.title.toString();
        int glyph = action.clockGlyph != 0 ? action.clockGlyph : action.glyph;
        if (action.recordingControl != 0) {
            glyph = action.recordingControl == 1 ? Glyphs.PAUSE : action.recordingControl == 2 ? Glyphs.PLAY : Glyphs.STOP;
        } else if (glyph == 0) glyph = ActionWords.clockGlyph("", action.title);
        if (glyph == Glyphs.CLOSE || glyph == Glyphs.STOP || (glyph == 0 && action.destructive))
            glyph = clock ? Glyphs.CLOSE : Glyphs.STOP;
        button.glyph = glyph;
        button.icon = glyph == 0 ? action.icon : null;
        button.circle = glyph != 0 || button.icon != null;
        boolean highlighted = clock ? glyph == Glyphs.PLAY || glyph == Glyphs.PAUSE : glyph == Glyphs.STOP;
        button.bg = highlighted ? Colors.blend(Colors.BLACK, accent, clock ? .29f : .23f) : 0xFF303033;
        button.foreground = highlighted ? accent : Colors.WHITE;
        return button;
    }

    @Override public void draw(Canvas canvas, float x, float y, float alpha, long elapsed) {
        float a = alpha * rowAlpha(elapsed, 0);
        String value = owner.trailingString(item);
        float room = Math.max(1, textRight - textLeft);
        digits.setColor(Colors.withAlpha(accent, a));
        caption.setColor(Colors.withAlpha(clock ? accent : Colors.WHITE, a));
        caption.setTextSize(captionSize);
        digits.setTextSize(numberSize);
        float natural = IslandView.timeWidth(digits, value);
        if (natural > room) digits.setTextSize(numberSize * room / natural);
        float timeW = IslandView.timeWidth(digits, value);
        float left = x + textLeft;
        float right = x + textRight;
        float centerY = y + middle;
        digits.getFontMetrics(metrics);
        float baseline = centerY - (metrics.ascent + metrics.descent) / 2;
        if (clock) {
            float labelWidth = caption.measureText(title);
            boolean separate = value != null && (stopwatch || labelWidth + gap + timeW > room);
            if (separate) {
                // Centre the two lines as one block, with space for the caption above the digits.
                float visualGap = owner.dp(3);
                float captionHeight = -caption.ascent();
                float digitsHeight = -metrics.ascent;
                float top = centerY - (captionHeight + visualGap + digitsHeight + metrics.descent) / 2;
                baseline = top + captionHeight + visualGap + digitsHeight;
                drawClockCaption(canvas, right, top + captionHeight, room);
            } else {
                drawClockCaption(canvas, value == null ? right : right - timeW - gap, baseline, room);
            }
            if (value != null) owner.drawTime(canvas, clockKey, value, digits, right - timeW, baseline, item.chronoCountDown);
        } else {
            if (value != null) baseline = centerY + (digits.getTextSize() + caption.getTextSize()) * .46f;
            String label = fittedTitle(room);
            float labelY = value == null ? centerY - (caption.ascent()+caption.descent())/2
                    : baseline + digits.ascent() - owner.dp(3);
            canvas.drawText(label, left, labelY, caption);
            if (value != null) {
                owner.drawTime(canvas, clockKey, value, digits, left, baseline, item.chronoCountDown);
                float waveW = Math.min(owner.dp(52), room - timeW - gap);
                if (owner.hasRecordingWaveform(item) && waveW >= owner.dp(22))
                    owner.drawRecordingWaveform(canvas, item, left + timeW + gap,
                            baseline + (metrics.ascent + metrics.descent)/2, waveW, owner.dp(17), a);
            }
        }
        drawButtons(canvas, x, y, a);
    }

    private void drawClockCaption(Canvas canvas, float right, float baseline, float room) {
        String label = fittedTitle(room);
        canvas.drawText(label, right - caption.measureText(label), baseline, caption);
    }

    private String fittedTitle(float room) {
        return caption.measureText(title) <= room ? title :
                TextUtils.ellipsize(title, caption, Math.max(0, room), TextUtils.TruncateAt.END).toString();
    }
}
