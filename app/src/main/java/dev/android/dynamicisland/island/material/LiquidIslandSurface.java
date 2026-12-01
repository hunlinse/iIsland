package dev.android.dynamicisland.island.material;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import dev.android.dynamicisland.island.graphics.Easing;
import dev.android.dynamicisland.xposed.XLog;
import java.util.ArrayList;
import java.util.List;

/** Blurs the backdrop on the GPU and refracts it along the moving island perimeter. */
public final class LiquidIslandSurface {
    private static final long FADE_MS = 80;
    private static final long SHADE_FADE_MS = 220;
    public static final int SHADE_FALLBACK = 0xAD101014;
    private static final float LIGHT_X = -.42f;
    private static final float LIGHT_Y = -.91f;
    private static final String LENS = """
            uniform shader backdrop;
            uniform float4 shape;
            uniform float4 camera;
            uniform float4 optics;
            uniform float4 finish;
            uniform float pixel;
            uniform float2 lightDirection;

            half coreAlpha(float core, float fade) {
                return core <= 0.0 ? half(fade) : 1.0;
            }

            half4 main(float2 p) {
                float2 offset = p - shape.xy;
                float radius = optics.x;
                float power = finish.x;
                float2 q = abs(offset) - max(float2(0.0), shape.zw - radius);
                float2 corner = max(q, float2(0.0));
                float2 curved = pow(corner, float2(power));
                float extent = pow(curved.x + curved.y, 1.0 / power);
                float depth = radius - extent - min(max(q.x, q.y), 0.0);
                float2 gradient = extent > 0.001 ? pow(corner / extent, float2(power - 1.0))
                        : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
                float2 normal = sign(offset) * gradient;
                float bevel = 1.0 - smoothstep(0.0, optics.y, depth);
                float bend = bevel * (0.72 + 0.28 * bevel);
                float2 lens = p - offset * finish.y - normal * optics.z * bend;
                half3 color = backdrop.eval(lens).rgb;
                if (finish.w > 0.01 && bevel > 0.15) {
                    float2 dispersion = normal * (pixel * finish.w * bend);
                    color.r = mix(color.r, backdrop.eval(lens + dispersion).r, 0.64);
                    color.b = mix(color.b, backdrop.eval(lens - dispersion).b, 0.64);
                }
                half luma = dot(color, half3(0.2126, 0.7152, 0.0722));
                color = mix(half3(luma), color, 1.12);

                float2 fromCamera = p - camera.xy;
                float distance = length(fromCamera);
                float reach = distance / max(0.01, length(fromCamera / camera.zw));
                float glass = optics.w <= 0.0 ? 1.0 : smoothstep(optics.w, max(optics.w + 1.0, reach), distance);
                float facing = dot(normal, lightDirection);
                float highlight = pow(max(0.0, facing), 2.0);
                float reflected = pow(max(0.0, -facing), 3.0);
                float rim = 1.0 - smoothstep(pixel * .25, pixel * 1.35, depth);
                float shoulder = smoothstep(0.0, pixel * 1.0, depth)
                        * (1.0 - smoothstep(pixel * 1.0, pixel * 4.5, depth));
                float edgeShadow = (1.0 - smoothstep(pixel * 0.6, pixel * 4.0, depth)) * (1.0 - highlight);
                half3 surface = (color * half(0.47 - 0.15 * edgeShadow) + half3(0.010, 0.015, 0.024))
                        * half(glass);
                float light = rim * (0.08 + 0.28 * highlight + 0.12 * reflected)
                        + shoulder * (0.10 * highlight + 0.04 * reflected);
                // The thin highlight follows the contour while the camera interior stays black.
                surface += half(light * (0.30 + 0.70 * glass));
                return half4(surface * half(finish.z), coreAlpha(optics.w, finish.z));
            }
            """;

    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Surface> surfaces = new ArrayList<>();
    private final RectF localCrop = new RectF();
    private final RectF tile = new RectF();
    private final Matrix screenToLocal = new Matrix();
    private int used;
    private long appearedAt = -1;
    private boolean failed;
    private long fadeDuration = FADE_MS;

    public LiquidIslandSurface() {
        base.setColor(Color.BLACK);
    }

    public void beginFrame() { used = 0; }

    public void endFrame() {
        // The current display list owns previously drawn nodes until RenderThread is done with them.
        while (surfaces.size() > used) surfaces.remove(surfaces.size() - 1);
    }

    public boolean draw(Canvas canvas, Path path, RectF bounds, float radius, float cornerPower, MaterialFrame frame,
            Matrix localToScreen, float cameraX, float cameraY, float cameraRadius, float density,
            int blur, long now, Surface cardSurface) {
        return draw(canvas, path, bounds, radius, cornerPower, frame, localToScreen,
                cameraX, cameraY, cameraRadius, density, blur, now, cardSurface, 0f);
    }

    public boolean draw(Canvas canvas, Path path, RectF bounds, float radius, float cornerPower, MaterialFrame frame,
            Matrix localToScreen, float cameraX, float cameraY, float cameraRadius, float density,
            int blur, long now, Surface cardSurface, float verticalFold) {
        if (failed || frame == null || !frame.isLiquid() || !canvas.isHardwareAccelerated() || bounds.isEmpty()
                || frame.bitmap.isRecycled() || !localToScreen.invert(screenToLocal)) return false;
        localCrop.set(frame.screenBounds);
        screenToLocal.mapRect(localCrop);
        float pad = Math.max(density * 16f, blurRadius(blur, density) * 1.6f);
        // Keep the GPU offscreen pass local to this silhouette, even with multiple cards or a turned display.
        int step = 32;
        tile.set((float)Math.floor((bounds.left - pad) / step) * step,
                (float)Math.floor((bounds.top - pad) / step) * step,
                (float)Math.ceil((bounds.right + pad) / step) * step,
                (float)Math.ceil((bounds.bottom + pad) / step) * step);
        if (!tile.intersect(localCrop)) return false;
        float left = (float)Math.floor(tile.left), top = (float)Math.floor(tile.top);
        int width = (int)Math.ceil(tile.right - left), height = (int)Math.ceil(tile.bottom - top);
        if (width <= 0 || height <= 0) return false;
        try {
            if (appearedAt < 0) {
                appearedAt = now;
                fadeDuration = cameraRadius < 0f ? SHADE_FADE_MS : FADE_MS;
            }
            Surface layer = cardSurface;
            if (layer == null) {
                if (used == surfaces.size()) surfaces.add(new Surface());
                layer = surfaces.get(used++);
            }
            layer.update(frame, bounds, radius, cornerPower, left, top, width, height, screenToLocal,
                    cameraX, cameraY, cameraRadius, density, blur, captureFade(now - appearedAt, fadeDuration), verticalFold);
            base.setColor(cameraRadius < 0f ? SHADE_FALLBACK : Color.BLACK);
            canvas.drawPath(path, base);
            int save = canvas.save();
            try {
                canvas.clipPath(path);
                canvas.translate(left, top);
                canvas.drawRenderNode(layer.node);
            } finally {
                canvas.restoreToCount(save);
            }
            return true;
        } catch (RuntimeException failure) {
            failed = true;
            XLog.once("iIsland liquid glass", failure);
            return false;
        }
    }

    /** A node per visible surface so a second capsule or a moving card can't change the first one's lens. */
    public static final class Surface {
        private RenderNode node;
        private RuntimeShader lens;
        private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final RectF destination = new RectF();
        private final RectF localBounds = new RectF();
        private final Matrix lastTransform = new Matrix();
        private final float[] localLight = new float[2];
        private float tileX, tileY;
        private int tileWidth, tileHeight;
        private MaterialFrame frame;
        private RenderEffect blur;
        private float blurRadius = -1f;
        private float radius, power, cameraX, cameraY, cameraRadius, density, intensity, verticalFold;

        void update(MaterialFrame input, RectF bounds, float cornerRadius, float cornerPower, float left, float top,
                int wTile, int hTile, Matrix screenToLocal, float cx, float cy, float cameraSize, float dp, int amount,
                float alpha, float fold) {
            boolean fresh = node == null;
            boolean transformChanged = fresh || !lastTransform.equals(screenToLocal);
            if (fresh) {
                node = new RenderNode("iIsland liquid surface");
                lens = new RuntimeShader(LENS);
            }
            if (transformChanged) {
                // Light stays fixed on screen when the same glass is drawn through the compact row's rotation.
                localLight[0] = LIGHT_X;
                localLight[1] = LIGHT_Y;
                screenToLocal.mapVectors(localLight);
                float scale = (float) (Math.hypot(LIGHT_X, LIGHT_Y) / Math.hypot(localLight[0], localLight[1]));
                lens.setFloatUniform("lightDirection", localLight[0] * scale, localLight[1] * scale);
            }
            if (frame != input || tileX != left || tileY != top || tileWidth != wTile || tileHeight != hTile
                    || transformChanged) {
                node.setPosition(0, 0, wTile, hTile);
                destination.set(input.screenBounds);
                RecordingCanvas canvas = node.beginRecording();
                try {
                    canvas.translate(-left, -top);
                    canvas.concat(screenToLocal);
                    canvas.drawBitmap(input.bitmap, null, destination, bitmapPaint);
                } finally {
                    node.endRecording();
                }
                tileX = left;
                tileY = top;
                tileWidth = wTile;
                tileHeight = hTile;
                lastTransform.set(screenToLocal);
                frame = input;
            }

            float nextBlur = blurRadius(amount, dp);
            float x = bounds.left - left, y = bounds.top - top;
            float right = bounds.right - left, bottom = bounds.bottom - top;
            float nextCameraX = cx - left, nextCameraY = cy - top;
            if (!transformChanged && localBounds.left == x && localBounds.top == y && localBounds.right == right
                    && localBounds.bottom == bottom && radius == cornerRadius && power == cornerPower
                    && cameraX == nextCameraX && cameraY == nextCameraY && cameraRadius == cameraSize
                    && density == dp && intensity == alpha && verticalFold == fold && blurRadius == nextBlur) return;

            if (blurRadius != nextBlur) {
                blurRadius = nextBlur;
                blur = nextBlur > 0 ? RenderEffect.createBlurEffect(nextBlur, nextBlur, Shader.TileMode.CLAMP) : null;
            }
            localBounds.set(x, y, right, bottom);
            radius = cornerRadius;
            power = cornerPower;
            cameraX = nextCameraX;
            cameraY = nextCameraY;
            cameraRadius = cameraSize;
            density = dp;
            intensity = alpha;
            verticalFold = fold;

            float w = localBounds.width(), h = localBounds.height();
            float expanded = cardDepth(w / dp, h / dp, fold);
            float core = cameraSize < 0 ? 0f : Math.max(dp * 12f, cameraSize + dp * 3f);
            float reachX = cameraReach(w, core, dp, fold);
            float reachY = cameraReach(h, core, dp, 1f - fold);
            float safeRadius = Math.min(radius, Math.min(w, h) / 2);
            float bevel = Math.max(1, Math.min(safeRadius, dp * (11f + 27f * expanded)));
            lens.setFloatUniform("shape", localBounds.centerX(), localBounds.centerY(), w / 2, h / 2);
            lens.setFloatUniform("camera", cameraX, cameraY, reachX, reachY);
            lens.setFloatUniform("optics", safeRadius, bevel, dp * (7f + 28f * expanded), core);
            lens.setFloatUniform("finish", power, .066f * expanded, intensity, 1.35f * expanded);
            lens.setFloatUniform("pixel", dp);

            RenderEffect refraction = RenderEffect.createRuntimeShaderEffect(lens, "backdrop");
            node.setRenderEffect(blur == null ? refraction : RenderEffect.createChainEffect(refraction, blur));
        }

        public void clear() {
            node = null;
            lens = null;
            frame = null;
            blur = null;
            blurRadius = -1f;
        }
    }

    static float blurRadius(int amount, float density) {
        return 25f * density * (Math.max(0, Math.min(100, amount)) / 100f);
    }

    static float cardDepth(float heightDp) {
        float t = Math.max(0, Math.min(1, (heightDp - 38f) / 68f));
        return t * t * (3 - 2 * t);
    }

    static float cardDepth(float widthDp, float heightDp, float verticalFold) {
        return cardDepth(Easing.lerp(heightDp, widthDp, verticalFold));
    }

    static float cameraReach(float extent, float core, float dp, float across) {
        return Math.max(core * 1.3f, Math.min(dp * Easing.lerp(84f, 126f, across),
                extent * Easing.lerp(.43f, .82f, across)));
    }

    static float captureFade(long elapsed) {
        return captureFade(elapsed, FADE_MS);
    }

    static float captureFade(long elapsed, long duration) {
        float t = Math.max(0, Math.min(1, elapsed / (float) duration));
        return t * t * (3 - 2 * t);
    }

    public boolean animating(long now) {
        return !failed && appearedAt >= 0 && now - appearedAt < fadeDuration;
    }

    public void clear() {
        surfaces.clear();
        used = 0;
        appearedAt = -1;
    }
}
