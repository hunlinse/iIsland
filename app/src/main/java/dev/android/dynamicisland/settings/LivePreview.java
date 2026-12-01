package dev.android.dynamicisland.settings;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import dev.android.dynamicisland.R;
import dev.android.dynamicisland.island.graphics.ArtworkPalette;
import dev.android.dynamicisland.island.graphics.GlyphIcon;
import dev.android.dynamicisland.island.model.IslandItem;
import dev.android.dynamicisland.island.material.MaterialFrame;
import dev.android.dynamicisland.island.view.BlurSink;
import dev.android.dynamicisland.island.view.CardPainter;
import dev.android.dynamicisland.island.view.IslandHost;
import dev.android.dynamicisland.island.view.IslandView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The real island renderer in an inert local host (no notifications, no System UI hooks), shown above the
 * settings. It plays a few sample cards one after another with the settings as they are saved right now, so
 * a choice can be seen before and after it is made. A tap moves on to the next sample.
 */
final class LivePreview extends FrameLayout {
    private static final int SAMPLE_MS = 3400;
    private static final int GAP_MS = 1100;

    private final SettingsActivity activity;
    private final OneUi ui;
    private final SharedPreferences prefs;
    private final IslandView island;
    private final Backdrops backdrops;
    private final List<IslandItem> samples = new ArrayList<>();
    private int next;
    private int shown;
    /** After a setting changed, the sample that shows it is replayed until the preview is tapped. */
    private boolean holding;
    private boolean running;
    private boolean shadowSample;
    private final Runnable cycle = new Runnable() {
        @Override public void run() {
            if (!running || !isAttachedToWindow()) return;
            shown = holding ? shown : next++ % samples.size();
            IslandItem sample = samples.get(shown);
            if (ModuleSettings.iMode()) {
                island.peek(sample, SAMPLE_MS);
            } else {
                island.setItems(Collections.singletonList(sample));
                island.peek(sample, SAMPLE_MS);
            }
            postDelayed(this, SAMPLE_MS + GAP_MS);
        }
    };

    LivePreview(SettingsActivity activity, OneUi ui, SharedPreferences prefs) {
        super(activity);
        this.activity = activity;
        this.ui = ui;
        this.prefs = prefs;
        setClipChildren(true);
        setBackgroundColor(0xFF0B0B0D);
        backdrops = new Backdrops();
        addView(backdrops, new FrameLayout.LayoutParams(-1, -1));
        island = new IslandView(activity, IslandHost.NONE);
        island.setHapticFeedbackEnabled(false);
        island.setBlurSink(backdrops);
        addView(island, new FrameLayout.LayoutParams(-1, -1));
        buildSamples();
    }

    private void buildSamples() {
        IslandItem ring = new IslandItem("preview:ring");
        ring.kind = IslandItem.Kind.EVENT;
        ring.eventLayout = IslandItem.EventLayout.STATUS;
        ring.title = activity.getString(R.string.island_ring);
        ring.subtitle = activity.getString(R.string.island_sound_mode);
        ring.icon = GlyphIcon.of(GlyphIcon.Kind.BELL);
        ring.accent = 0xFFFFC857;
        samples.add(ring);

        IslandItem charging = new IslandItem("preview:charging");
        charging.kind = IslandItem.Kind.EVENT;
        charging.eventLayout = IslandItem.EventLayout.BATTERY;
        charging.title = activity.getString(R.string.island_charging);
        charging.batteryPercent = 75;
        charging.batteryCharging = true;
        charging.accent = 0xFF30D158;
        charging.trailing = IslandItem.Trailing.TEXT;
        charging.trailingText = "75%";
        charging.icon = GlyphIcon.battery(0.75f, true);
        samples.add(charging);

        IslandItem music = new IslandItem("preview:music");
        music.kind = IslandItem.Kind.MEDIA;
        music.isMedia = true;
        music.playing = true;
        music.appName = activity.getString(R.string.app_name);
        music.title = "Midnight City";
        music.subtitle = "M83";
        music.art = albumArt();
        music.cardImage = new BitmapDrawable(activity.getResources(), music.art);
        music.cardImageIsImage = true;
        music.mediaPalette = ArtworkPalette.fromPixels(pixelsOf(music.art));
        music.accent = 0xFFE5558C;
        music.trailing = IslandItem.Trailing.WAVEFORM;
        music.mediaDuration = 243_000L;
        music.mediaPosition = 96_000L;
        music.mediaPositionUpdateTime = SystemClock.elapsedRealtime();
        music.mediaPlayPause = () -> { };
        music.mediaNext = () -> { };
        music.mediaPrev = () -> { };
        music.mediaSeek = value -> { };
        samples.add(music);

        IslandItem torch = new IslandItem("preview:torch");
        torch.kind = IslandItem.Kind.EVENT;
        torch.title = activity.getString(R.string.island_flashlight);
        torch.icon = GlyphIcon.of(GlyphIcon.Kind.TORCH);
        torch.accent = 0xFFFFD60A;
        torch.torchControls = true;
        torch.torchOn = true;
        torch.sliderValue = .6f;
        torch.sliderSteps = 5;
        torch.sliderChange = value -> { };
        torch.sliderTrailing = value -> Math.round(value * 100) + "%";
        torch.trailing = IslandItem.Trailing.TEXT;
        torch.trailingText = "60%";
        torch.actions.add(new IslandItem.Action(activity.getString(R.string.island_turn_off), null, null, () -> { }, false));
        samples.add(torch);

        IslandItem timer = new IslandItem("preview:timer");
        timer.kind = IslandItem.Kind.TIMER;
        timer.title = activity.getString(R.string.island_timer);
        timer.trailing = IslandItem.Trailing.TEXT;
        timer.trailingText = "6:54";
        timer.accent = 0xFFFF9F0A;
        IslandItem.Action pause = new IslandItem.Action(null, null, null, () -> { }, false);
        pause.clockGlyph = dev.android.dynamicisland.island.graphics.Glyphs.PAUSE;
        timer.actions.add(pause);
        samples.add(timer);

        IslandItem recording = new IslandItem("preview:recording");
        recording.kind = IslandItem.Kind.RECORDING;
        recording.screenRecording = true;
        recording.pulsingDot = true;
        recording.title = activity.getString(R.string.island_screen_recording);
        recording.trailing = IslandItem.Trailing.TEXT;
        recording.trailingText = "0:18";
        recording.accent = 0xFFFF453A;
        recording.actions.add(new IslandItem.Action(activity.getString(R.string.island_stop), null, null, () -> { }, true));
        samples.add(recording);

    }

    private static Bitmap albumArt() {
        Bitmap bitmap = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new LinearGradient(0, 0, 160, 160, 0xFFE5558C, 0xFF3A2D8F, Shader.TileMode.CLAMP));
        new Canvas(bitmap).drawRect(0, 0, 160, 160, paint);
        return bitmap;
    }

    private static int[] pixelsOf(Bitmap bitmap) {
        int[] pixels = new int[16];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = bitmap.getPixel(10 + (i % 4) * 40, 10 + (i / 4) * 40);
        }
        return pixels;
    }

    static final int RING = 0, CHARGING = 1, MUSIC = 2, TORCH = 3, KEEP = -1;

    /** Re-reads the saved settings and plays {@code sample} (or the current one for KEEP) again from the start. */
    void refresh(int sample) {
        if (sample >= 0 && sample < samples.size()) {
            shown = sample;
            holding = true;
        }
        ModuleSettings.configurePreview(prefs);
        setLiquidBlur(-1);
        setIslandShadow(-1);
        shadowSample = false;
        backdrops.refresh();
        island.collapse();
        island.setItems(ModuleSettings.iMode() ? new ArrayList<>(samples) : Collections.singletonList(samples.get(shown)));
        next = shown;
        removeCallbacks(cycle);
        if (running) postDelayed(cycle, 350);
    }

    void setLiquidBlur(int amount) {
        island.setPreviewLiquidBlur(amount);
    }

    void setIslandShadow(int amount) {
        island.setPreviewIslandShadow(amount);
    }

    void showShadowSample() {
        if (!shadowSample) {
            shadowSample = true;
            backdrops.refresh();
        }
        holding = true;
        shown = MUSIC;
        removeCallbacks(cycle);
        post(cycle);
    }

    void start() {
        running = true;
        holding = false;
        refresh(KEEP);
    }

    void stop() {
        running = false;
        removeCallbacks(cycle);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        island.setGeometry(w, w / 2f, ui.dp(24), ui.dp(14), false);
        island.setHoleTextPadding(ModuleSettings.holeTextPaddingDp());
        backdrops.refresh();
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_UP && event.getEventTime() - event.getDownTime() < 180) {
            holding = false;
            removeCallbacks(cycle);
            post(cycle);
        }
        return false;
    }

    private final class Backdrops extends View implements BlurSink {
        private final List<Object> slots = new ArrayList<>();
        private CardPainter painter;
        private java.util.function.Consumer<Canvas> shadowPainter;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Rect destination = new Rect();
        private MaterialFrame sample;

        void refresh() {
            int width = LivePreview.this.getWidth();
            int height = LivePreview.this.getHeight();
            boolean glass = ModuleSettings.liquidIsland();
            if ((!glass && !shadowSample) || width == 0 || height == 0) {
                sample = null;
            } else if (sample == null || destination.width() != width || destination.height() != height) {
                // The local illustration gives the glass details to refract at every blur level.
                destination.set(0, 0, width, height);
                int imageWidth = 240;
                int imageHeight = Math.max(1, Math.round(height * imageWidth / (float) width));
                Bitmap art = Bitmap.createBitmap(imageWidth, imageHeight, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(art);
                paint.setShader(new LinearGradient(0, 0, imageWidth * .8f, imageHeight,
                        new int[]{0xFF1E2847, 0xFF849CCC, 0xFF3B5672, 0xFF242039},
                        new float[]{0, .35f, .64f, 1}, Shader.TileMode.CLAMP));
                canvas.drawPaint(paint);
                paint.setShader(null);
                paint.setColor(0xFF688BAF);
                canvas.drawRoundRect(28, -24, 89, imageHeight * .62f, 27, 27, paint);
                paint.setColor(0xFF9FA7CB);
                canvas.drawRoundRect(153, -15, 197, imageHeight * .46f, 21, 21, paint);
                paint.setColor(0x669BCDF0);
                paint.setStrokeWidth(1.25f);
                for (int x = 42; x <= 82; x += 8) {
                    canvas.drawLine(x, 0, x - 32, imageHeight * .59f, paint);
                }
                paint.setColor(0xFFFFFFFF);
                sample = MaterialFrame.liquid(art, destination, width);
            }
            island.setMaterialBackdrop(glass ? sample : null);
            invalidate();
        }
        Backdrops() { super(activity); }
        public boolean available() { return false; }
        public void beginFrame() { slots.clear(); }
        public void endFrame() { invalidate(); }
        @Override public void invalidateCardSurfaces() { invalidate(); }
        public void place(Object key, RectF bounds, float radius, float alpha) { slots.add(key); }
        public void release(Object key) { slots.remove(key); }
        public void setPainter(CardPainter painter) { this.painter = painter; }
        @Override public void setShadowPainter(java.util.function.Consumer<Canvas> painter) { shadowPainter = painter; }
        @Override protected void onDraw(Canvas canvas) {
            if (sample != null) canvas.drawBitmap(sample.bitmap, null, destination, paint);
            if (shadowPainter != null) shadowPainter.accept(canvas);
            if (painter != null) for (Object key : slots) painter.paintCard(key, canvas, 0, 0);
        }
    }
}
