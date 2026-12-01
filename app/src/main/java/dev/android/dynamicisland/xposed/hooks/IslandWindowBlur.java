package dev.android.dynamicisland.xposed.hooks;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.HardwareRenderer;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.hardware.HardwareBuffer;
import android.media.ImageReader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.SurfaceControl;
import android.view.View;
import dev.android.dynamicisland.xposed.Refl;
import dev.android.dynamicisland.xposed.SafeHook;
import dev.android.dynamicisland.xposed.XLog;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.Executors;

/** A short-lived blurred frame that follows the closing window to the camera. */
final class IslandWindowBlur {
    private static final int CAPTURE_WIDTH = 320;
    private static final float SOFT_BLUR_RADIUS = 9.0f;
    private static final float STRONG_BLUR_RADIUS = 39.0f;
    private static final float LAYER_FADE_IN_MS = 110.0f;
    private static final int FEATHER_PADDING = 96;
    private static final long FRAME_LIFETIME_MS = 500;
    private static final String INTAKE_SHADER = """
            uniform shader window;
            uniform float4 bounds;
            uniform float pull;
            half4 main(float2 pos) {
                float y = clamp((pos.y - bounds.y) / bounds.w, 0.0, 1.0);
                float shoulder = smoothstep(0.05, 0.83, y);
                float width = 1.0 - pull * (0.48 - 0.40 * shoulder);
                float center = bounds.x + bounds.z * 0.5;
                float2 sampleAt = float2(center + (pos.x - center) / width, pos.y);
                return window.eval(sampleAt);
            }
            """;
    private static final WeakHashMap<Object, Frame> FRAMES = new WeakHashMap<>();
    private static final java.util.concurrent.Executor CAPTURES = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "island-window-blur");
        thread.setDaemon(true);
        return thread;
    });

    private static volatile WeakReference<View> launcherDecor = new WeakReference<>(null);

    private IslandWindowBlur() {}

    static void watchLauncherWindow(ClassLoader loader) {
        Refl.hookAll(loader, "android.app.Activity", "onPostResume", SafeHook.after("IslandWindowBlur.home", param -> {
            if (!(param.thisObject instanceof Activity activity) || activity.getWindow() == null) return;
            Intent intent = activity.getIntent();
            if ((intent != null && intent.hasCategory(Intent.CATEGORY_HOME))
                    || activity.getClass().getSimpleName().equals("LauncherActivity")) {
                launcherDecor = new WeakReference<>(activity.getWindow().getDecorView());
            }
        }));
    }

    static synchronized float draw(Object player, float distance, int screenWidth, int screenHeight,
                                   RectF window, RectF capsule, float scaleX, float scaleY, float angle, float pullX, float liveAlpha, int edge) {
        Frame frame = FRAMES.get(player);
        if (frame == null && distance >= 3.0f) {
            SurfaceControl leash = closingAppLeash(player);
            if (leash == null) return liveAlpha;
            frame = new Frame(leash, new Rect(0, 0, screenWidth, screenHeight), overlayHost(player));
            FRAMES.put(player, frame);
            Frame pending = frame;
            new Handler(Looper.getMainLooper()).postDelayed(pending::close, FRAME_LIFETIME_MS);
            CAPTURES.execute(pending::prepare);
        }
        return frame == null ? liveAlpha : frame.show(distance, window, capsule, scaleX, scaleY, angle, pullX, liveAlpha, edge);
    }

    static synchronized void reset(Object player) {
        Frame frame = FRAMES.remove(player);
        if (frame != null) frame.close();
    }

    static float blurAlpha(float distance) {
        return smoothStep((13.4f - distance) / 10.0f);
    }

    static float strongBlurAlpha(float distance) {
        return smoothStep((8.0f - distance) / 6.1f);
    }

    static float readinessAlpha(long elapsedMs) {
        return smoothStep(elapsedMs / LAYER_FADE_IN_MS);
    }

    static float smoothStep(float value) {
        float t = Math.max(0.0f, Math.min(1.0f, value));
        return t * t * (3.0f - 2.0f * t);
    }

    static float remainingLiveAlpha(float original, float blend) {
        float overlay = original * blend;
        return overlay >= 1.0f ? 0.0f : (original - overlay) / (1.0f - overlay);
    }

    static float capsuleMerge(float distance) {
        return smoothStep((1.55f - distance) / 1.25f);
    }

    static float capsuleDock(float distance) {
        return smoothStep((3.65f - distance) / 2.35f);
    }

    static float silhouetteAlpha(float distance, float liveAlpha) {
        return Math.max(liveAlpha, 0.98f * smoothStep((3.2f - distance) / 1.1f));
    }

    private static float interpolate(float from, float to, float amount) {
        return from + (to - from) * amount;
    }

    private static RenderEffect intakeEffect(RenderEffect blur, RectF bounds) {
        try {
            RuntimeShader shader = new RuntimeShader(INTAKE_SHADER);
            shader.setFloatUniform("bounds", bounds.left, bounds.top, bounds.width(), bounds.height());
            shader.setFloatUniform("pull", 0.36f);
            RenderEffect warp = RenderEffect.createRuntimeShaderEffect(shader, "window");
            return RenderEffect.createChainEffect(blur, warp);
        } catch (RuntimeException failure) {
            XLog.once("IslandWindowBlur.intakeEffect", failure);
            return blur;
        }
    }

    private record Host(SurfaceControl surface, int screenX, int screenY) {}

    private static Host overlayHost(Object player) {
        if (CaptureApi.RELATIVE_LAYER == null || CaptureApi.MATRIX == null) return null;
        View anchor = launcherDecor.get();
        if ((anchor == null || !anchor.isAttachedToWindow())
                && Refl.get(player, "originalView") instanceof View originalView && originalView.isAttachedToWindow()) {
            anchor = originalView;
        }
        if ((anchor == null || !anchor.isAttachedToWindow())
                && Refl.call(player, "getContainerView") instanceof View container && container.isAttachedToWindow()) {
            anchor = container;
        }
        if (anchor == null || !anchor.isAttachedToWindow()) return null;
        View root = anchor.getRootView();
        Object viewRoot = Refl.call(root, "getViewRootImpl");
        if (!(Refl.call(viewRoot, "getSurfaceControl") instanceof SurfaceControl surface)
                || !surface.isValid()) return null;
        int[] position = new int[2];
        root.getLocationOnScreen(position);
        return new Host(surface, position[0], position[1]);
    }

    private static SurfaceControl closingAppLeash(Object player) {
        Object targets = Refl.get(player, "finalRemoteTargets");
        if (!(Refl.call(targets, "getApps") instanceof Object[] apps)) return null;
        SurfaceControl close = null;
        for (Object app : apps) {
            if (Refl.getInt(app, "mode", -1) != 1
                    || !(Refl.get(app, "leash") instanceof SurfaceControl leash) || !leash.isValid()) {
                continue;
            }
            if (close != null) return null;
            close = leash;
        }
        return close;
    }

    private static Method captureMethod() {
        for (String name : new String[] {"android.window.ScreenCaptureInternal", "android.window.ScreenCapture"}) {
            try {
                Method method = Class.forName(name).getDeclaredMethod("captureLayers",
                        SurfaceControl.class, Rect.class, float.class);
                method.setAccessible(true);
                return method;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Coverage varies across One UI builds.
            }
        }
        return null;
    }

    private static final class CaptureApi {
        static final Method CAPTURE = captureMethod();
        static final Method RELATIVE_LAYER = transactionMethod("setRelativeLayer",
                SurfaceControl.class, SurfaceControl.class, int.class);
        static final Method MATRIX = transactionMethod("setMatrix",
                SurfaceControl.class, float.class, float.class, float.class, float.class);

        private static Method transactionMethod(String name, Class<?>... parameters) {
            try {
                Method method = SurfaceControl.Transaction.class.getDeclaredMethod(name, parameters);
                method.setAccessible(true);
                return method;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                return null;
            }
        }
    }

    private static final class Frame {
        private final SurfaceControl leash;
        private final Rect bounds;
        private final Host host;
        private SurfaceControl layer;
        private SurfaceControl strongLayer;
        private long softReadyAt;
        private long strongReadyAt;
        private int frameWidth;
        private int frameHeight;
        private int padding;
        private boolean independent;
        private boolean closed;
        private float displayedAlpha;
        private float displayedStrongAlpha;

        Frame(SurfaceControl leash, Rect bounds, Host host) {
            this.leash = leash;
            this.bounds = bounds;
            this.host = host;
        }

        void prepare() {
            try {
                if (!canPrepare() || CaptureApi.CAPTURE == null) return;
                float scale = Math.min(1.0f, CAPTURE_WIDTH / (float) bounds.width());
                Object captured = CaptureApi.CAPTURE.invoke(null, leash, bounds, scale);
                if (captured == null) return;
                try (HardwareBuffer buffer = (HardwareBuffer) Refl.call(captured, "getHardwareBuffer")) {
                    if (buffer == null || !Boolean.FALSE.equals(Refl.call(captured, "containsSecureLayers"))
                            || (buffer.getUsage() & HardwareBuffer.USAGE_PROTECTED_CONTENT) != 0) {
                        return;
                    }
                    if (!(Refl.call(captured, "asBitmap") instanceof Bitmap bitmap)) return;
                    try {
                        boolean softReady = host != null && render(bitmap, true, false);
                        boolean feather = softReady;
                        if (!softReady) softReady = render(bitmap, false, false);
                        if (softReady) render(bitmap, feather, true);
                    } finally {
                        bitmap.recycle();
                    }
                }
            } catch (Exception failure) {
                XLog.once("IslandWindowBlur.prepare", failure);
            }
        }

        private synchronized boolean canPrepare() {
            return !closed && leash.isValid();
        }

        private boolean render(Bitmap bitmap, boolean feather, boolean strong) {
            int width = bitmap.getWidth();
            int height = bitmap.getHeight();
            if (!canPrepare() || width < 2 || height < 2) return false;
            int pad = feather ? FEATHER_PADDING : 0;
            int fullWidth = width + 2 * pad;
            int fullHeight = height + 2 * pad;
            RenderNode node = new RenderNode("Island window blur");
            node.setPosition(0, 0, fullWidth, fullHeight);
            var canvas = node.beginRecording();
            RectF content = new RectF(pad, pad, pad + width, pad + height);
            if (feather) {
                Path outline = new Path();
                float corner = width * 0.16f;
                outline.addRoundRect(content, corner, corner, Path.Direction.CW);
                canvas.clipPath(outline);
            }
            Paint imagePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
            canvas.drawBitmap(bitmap, null, content, imagePaint);
            node.endRecording();
            Shader.TileMode edges = feather ? Shader.TileMode.DECAL : Shader.TileMode.CLAMP;
            float blurRadius = strong ? STRONG_BLUR_RADIUS : SOFT_BLUR_RADIUS;
            RenderEffect blur = RenderEffect.createBlurEffect(blurRadius, blurRadius, edges);
            node.setRenderEffect(feather ? intakeEffect(blur, content) : blur);
            long usage = HardwareBuffer.USAGE_GPU_COLOR_OUTPUT | HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE
                    | HardwareBuffer.USAGE_COMPOSER_OVERLAY;
            try (ImageReader reader = ImageReader.newInstance(fullWidth, fullHeight, PixelFormat.RGBA_8888, 2, usage)) {
                HardwareRenderer renderer = new HardwareRenderer();
                try {
                    renderer.setSurface(reader.getSurface());
                    renderer.setContentRoot(node);
                    renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
                    try (var image = reader.acquireLatestImage()) {
                        if (image == null) return false;
                        try (HardwareBuffer blurred = image.getHardwareBuffer()) {
                            return blurred != null && attach(blurred, width, height, pad, strong);
                        }
                    }
                } finally {
                    renderer.destroy();
                }
            } finally {
                node.discardDisplayList();
            }
        }

        private synchronized boolean attach(HardwareBuffer buffer, int width, int height, int pad, boolean strong) {
            if (!canPrepare()) return false;
            boolean separate = pad != 0;
            int z = strong ? 2 : 1;
            SurfaceControl parent = separate ? Objects.requireNonNull(host).surface() : leash;
            if (!parent.isValid()) return false;
            SurfaceControl child = new SurfaceControl.Builder().setName("Island window blur")
                    .setParent(parent).build();
            try (var transaction = new SurfaceControl.Transaction()) {
                if (separate) {
                    CaptureApi.RELATIVE_LAYER.invoke(transaction, child, leash, z);
                } else {
                    transaction.setScale(child, bounds.width() / (float) width, bounds.height() / (float) height)
                            .setLayer(child, z);
                }
                transaction.setBuffer(child, buffer).setAlpha(child, 0.0f).setVisibility(child, true).apply();
                frameWidth = width;
                frameHeight = height;
                padding = pad;
                independent = separate;
                if (strong) {
                    strongLayer = child;
                    strongReadyAt = SystemClock.uptimeMillis();
                } else {
                    layer = child;
                    softReadyAt = SystemClock.uptimeMillis();
                }
                return true;
            } catch (ReflectiveOperationException | RuntimeException failure) {
                XLog.once("IslandWindowBlur.attach", failure);
                return false;
            } finally {
                if (layer != child && strongLayer != child) child.release();
            }
        }

        synchronized float show(float distance, RectF window, RectF capsule, float scaleX, float scaleY, float angle, float pullX, float liveAlpha, int edge) {
            if (layer == null) return liveAlpha;
            long now = SystemClock.uptimeMillis();
            float blend = blurAlpha(distance) * readinessAlpha(now - softReadyAt);
            float strong = strongLayer == null ? 0.0f : strongBlurAlpha(distance) * readinessAlpha(now - strongReadyAt);
            if (independent) {
                if (blend == 0.0f && displayedAlpha == 0.0f && displayedStrongAlpha == 0.0f) return liveAlpha;
                float dock = capsuleDock(distance) * blend;
                float merge = capsuleMerge(distance);
                // Geometry finishes docking even when the prepared textures arrived late.
                float opacity = silhouetteAlpha(distance, liveAlpha) * (1f - smoothStep((merge - .88f) / .12f));
                float naturalWidth = window.width() * scaleX;
                float naturalHeight = window.height() * scaleY;
                float naturalTop = window.top + window.height() * 0.08f * (1.0f - scaleY);
                float dockedWidth = Math.min(naturalWidth, capsule.width() * 0.58f);
                float width = interpolate(naturalWidth, dockedWidth, dock);
                float centerX = interpolate(window.centerX() + pullX, capsule.centerX(), dock);
                float top = interpolate(naturalTop, capsule.top + capsule.height() * 0.20f, dock);
                float bottom = interpolate(naturalTop + naturalHeight, capsule.bottom - capsule.height() * 0.21f, merge);
                float height = Math.max(1.0f, bottom - top);
                RectF physical = IslandCloseAnimation.fromFlightAxes(
                        new RectF(centerX - width / 2, top, centerX + width / 2, top + height), edge);
                float bufferScaleX = physical.width() / frameWidth;
                float bufferScaleY = physical.height() / frameHeight;
                float left = physical.left - bufferScaleX * padding - host.screenX();
                top = physical.top - bufferScaleY * padding - host.screenY();
                float pivotX = physical.left + physical.width() * (edge == IslandCloseAnimation.LEFT ? .08f
                        : edge == IslandCloseAnimation.RIGHT ? .92f : .5f) - host.screenX();
                float pivotY = physical.top + physical.height() * (edge == IslandCloseAnimation.TOP ? .08f : .5f)
                        - host.screenY();
                try (var transaction = new SurfaceControl.Transaction()) {
                    float alpha = opacity * blend;
                    float strongAlpha = alpha * strong;
                    float softAlpha = alpha * (1.0f - strong) / Math.max(0.001f, 1.0f - strongAlpha);
                    place(transaction, layer, left, top, bufferScaleX, bufferScaleY, angle, pivotX, pivotY, softAlpha);
                    if (strongLayer != null) place(transaction, strongLayer, left, top, bufferScaleX, bufferScaleY, angle, pivotX, pivotY, strongAlpha);
                    transaction.apply();
                    displayedAlpha = softAlpha;
                    displayedStrongAlpha = strongAlpha;
                    return remainingLiveAlpha(opacity, blend);
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    close();
                    XLog.once("IslandWindowBlur.show", failure);
                    return liveAlpha;
                }
            }
            if (Math.abs(blend - displayedAlpha) >= 0.015f || Math.abs(strong - displayedStrongAlpha) >= 0.015f) {
                try (var transaction = new SurfaceControl.Transaction()) {
                    transaction.setAlpha(layer, blend);
                    if (strongLayer != null) transaction.setAlpha(strongLayer, strong);
                    transaction.apply();
                    displayedAlpha = blend;
                    displayedStrongAlpha = strong;
                }
            }
            return liveAlpha;
        }

        private static void place(SurfaceControl.Transaction transaction, SurfaceControl layer,
                                  float x, float y, float sx, float sy, float angle,
                                  float pivotX, float pivotY, float alpha) throws ReflectiveOperationException {
            double radians = Math.toRadians(angle);
            float cos = (float) Math.cos(radians);
            float sin = (float) Math.sin(radians);
            float dx = x - pivotX;
            float dy = y - pivotY;
            CaptureApi.MATRIX.invoke(transaction, layer, cos * sx, sin * sx, -sin * sy, cos * sy);
            transaction.setPosition(layer, pivotX + cos * dx - sin * dy, pivotY + sin * dx + cos * dy)
                    .setAlpha(layer, alpha);
        }

        synchronized void close() {
            closed = true;
            if (layer == null) return;
            try (var transaction = new SurfaceControl.Transaction()) {
                transaction.reparent(layer, null);
                if (strongLayer != null) transaction.reparent(strongLayer, null);
                transaction.apply();
            } catch (RuntimeException failure) {
                XLog.once("IslandWindowBlur.close", failure);
            } finally {
                layer.release();
                layer = null;
                if (strongLayer != null) {
                    strongLayer.release();
                    strongLayer = null;
                }
            }
        }
    }
}
