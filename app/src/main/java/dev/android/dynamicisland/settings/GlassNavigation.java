package dev.android.dynamicisland.settings;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/** Local backdrop for the tab bar, sampled from the scrolling settings behind it. */
final class GlassNavigation extends LinearLayout {
    private static final String REFRACTION = """
            uniform shader backdrop;
            uniform float2 size;
            uniform float depth;
            half4 main(float2 p) {
                float2 halfSize = size / 2.0;
                float2 center = p - halfSize;
                float2 normalized = center / halfSize;
                float edge = smoothstep(0.55, 1.0, max(abs(normalized.x), abs(normalized.y)));
                return backdrop.eval(p - normalized * edge * depth);
            }
            """;

    private final View source;
    private final FrameLayout parent;
    private final OneUi ui;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final Rect sourceBounds = new Rect();
    private final RectF pill = new RectF();
    private final RenderNode backdrop = new RenderNode("iIsland settings glass");
    private RuntimeShader lens;
    private LinearGradient surface;
    private boolean effectAvailable = true;

    GlassNavigation(Context context, OneUi ui, FrameLayout parent, View source) {
        super(context);
        this.ui = ui;
        this.parent = parent;
        this.source = source;
        setWillNotDraw(false);
        setPadding(ui.dp(5), ui.dp(5), ui.dp(5), ui.dp(5));
        setOrientation(HORIZONTAL);
        try {
            lens = new RuntimeShader(REFRACTION);
            lens.setFloatUniform("depth", ui.dp(7));
        } catch (RuntimeException unavailable) {
            lens = null;
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        pill.set(.5f, .5f, w - .5f, h - .5f);
        clip.rewind();
        clip.addRoundRect(pill, pill.height() / 2f, pill.height() / 2f, Path.Direction.CW);
        surface = new LinearGradient(0, 0, 0, h,
                ui.dark ? 0xCC272C34 : 0xDDFBFDFF,
                ui.dark ? 0xAD1D222B : 0xB4EBF1F9, Shader.TileMode.CLAMP);
        backdrop.setPosition(0, 0, w, h);
        try {
            RenderEffect blur = RenderEffect.createBlurEffect(ui.dp(12), ui.dp(12), Shader.TileMode.CLAMP);
            if (lens != null) {
                lens.setFloatUniform("size", w, h);
                RenderEffect refraction = RenderEffect.createRuntimeShaderEffect(lens, "backdrop");
                blur = RenderEffect.createChainEffect(refraction, blur);
            }
            backdrop.setRenderEffect(blur);
        } catch (RuntimeException unavailable) {
            effectAvailable = false;
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        int save = canvas.save();
        canvas.clipPath(clip);
        if (effectAvailable && canvas.isHardwareAccelerated() && surface != null) {
            try {
                sourceBounds.set(0, 0, source.getWidth(), source.getHeight());
                parent.offsetDescendantRectToMyCoords(source, sourceBounds);
                Canvas layer = backdrop.beginRecording();
                try {
                    layer.drawColor(ui.background);
                    layer.translate(sourceBounds.left - getLeft(), sourceBounds.top - getTop());
                    source.draw(layer);
                } finally {
                    backdrop.endRecording();
                }
                canvas.drawRenderNode(backdrop);
            } catch (RuntimeException unavailable) {
                effectAvailable = false;
            }
        }
        if (!effectAvailable || !canvas.isHardwareAccelerated()) canvas.drawColor(ui.cardColor);
        paint.setShader(surface);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        canvas.drawPath(clip, paint);
        canvas.restoreToCount(save);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(ui.dp(1));
        paint.setColor(ui.dark ? 0x55EBF5FF : 0xDEFFFFFF);
        canvas.drawPath(clip, paint);
    }

    @Override protected void onDetachedFromWindow() {
        backdrop.discardDisplayList();
        super.onDetachedFromWindow();
    }
}
