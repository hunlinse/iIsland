package dev.android.dynamicisland.xposed.hooks;

import android.app.BroadcastOptions;
import android.content.Context;
import android.content.Intent;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import dev.android.dynamicisland.settings.ModuleSettings;
import dev.android.dynamicisland.xposed.Refl;
import dev.android.dynamicisland.xposed.SafeHook;
import dev.android.dynamicisland.xposed.XLog;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Keeps the live app layer visible further into a close aimed at the camera capsule. */
public final class IslandCloseAnimation {
    private static final String PLAYER = "com.honeyspace.transition.anim.floating.PlayerImpl";
    private static final String UPDATE_INFO = "com.honeyspace.transition.anim.floating.utils.UpdateInfo";

    public static final String LAUNCHER = "com.sec.android.app.launcher";
    public static final String ACTION_CONTACT = ModuleSettings.PACKAGE + ".action.ISLAND_CONTACT";
    public static final String CONTACT_TIME = "contact_time";
    public static final String CONTACT_DIRECTION = "contact_direction";
    private static final float ARM_DISTANCE = 3.8f;
    private static final float CONTACT_DISTANCE = 3.25f;
    private static final Map<Object, Float> ARMED = Collections.synchronizedMap(new WeakHashMap<>());

    private static final ThreadLocal<ApproachFrame> APPROACH = ThreadLocal.withInitial(ApproachFrame::new);

    private static final class ApproachFrame {
        Object update;
        float cropCenterX;
        float cropCenterY;
        float scaleX;
        float scaleY;
        float angle;
        float pullX;
        float pullY;
        final float[] pivot = new float[2];
    }

    private IslandCloseAnimation() {}

    public static void install(ClassLoader loader) {
        int hooks = Refl.hookAll(loader, PLAYER, "makeUpdateInfo",
                SafeHook.after("IslandCloseAnimation", param -> keepWindowVisible(param.thisObject, param.getResult())));
        int matrixHooks = 0;
        if (hooks > 0) {
            Refl.hookAll(loader, PLAYER, "reset", SafeHook.before("IslandCloseAnimation.reset", param -> {
                ARMED.remove(param.thisObject);
                APPROACH.remove();
                IslandWindowBlur.reset(param.thisObject);
            }));
            matrixHooks = Refl.hookAll(loader, UPDATE_INFO, "asMatrix",
                    SafeHook.after("IslandCloseAnimation.shape", param -> {
                        ApproachFrame frame = APPROACH.get();
                        if (frame.update == param.thisObject && param.getResult() instanceof Matrix matrix) {
                            param.setResult(shapeNearCamera(matrix, frame));
                        }
                    }));
            try {
                IslandWindowBlur.watchLauncherWindow(loader);
            } catch (RuntimeException failure) {
                XLog.once("IslandWindowBlur.homeHook", failure);
            }
        }
        XLog.i("S23 Island Preview: One UI Home transition hooks=" + hooks + ", matrix hooks=" + matrixHooks);
    }

    private static void keepWindowVisible(Object player, Object update) {
        ApproachFrame frame = APPROACH.get();
        frame.update = null;
        if (update == null || Boolean.TRUE.equals(Refl.get(player, "isMultiTargets"))) {
            return;
        }
        Object input = Refl.get(player, "inputData");
        Object forward = Refl.call(input, "isForward");
        if (forward == null) forward = Refl.get(player, "isForward");
        if (!Boolean.FALSE.equals(forward) || Boolean.TRUE.equals(Refl.call(input, "isRecents"))) {
            ARMED.remove(player);
            IslandWindowBlur.reset(player);
            return;
        }
        if (!(Refl.get(player, "screenSize") instanceof int[] size) || size.length < 2
                || size[0] <= 0 || size[1] <= 0
                || size[0] < size[1] && Boolean.TRUE.equals(Refl.get(player, "isFixedOrientation"))) {
            return;
        }
        Object output = Refl.get(player, "outputData");
        if (!(Refl.call(output, "getCurrentRectF") instanceof RectF window) || window.isEmpty()
                || !(Refl.get(update, "alpha") instanceof Float stockAlpha)) {
            return;
        }
        RectF target = rectOf(Refl.call(input, "getEndRect"));
        int edge = cameraEdge(target, size[0], size[1]);
        if (edge == NO_EDGE) {
            target = rectOf(Refl.get(player, "finalEndRect"));
            edge = cameraEdge(target, size[0], size[1]);
        }
        if (edge == NO_EDGE) {
            ARMED.remove(player);
            IslandWindowBlur.reset(player);
            return;
        }
        RectF app = toFlightAxes(window, edge);
        RectF capsule = toFlightAxes(target, edge);
        RectF display = toFlightAxes(new RectF(0, 0, size[0], size[1]), edge);
        float separation = Math.max(
                (float) Math.hypot(app.centerX() - capsule.centerX(), app.centerY() - capsule.centerY()),
                Math.max(0.0f, app.height() - capsule.height()) / 2.0f);
        float distance = separation / capsule.height();
        float startDistance = Math.max(
                (float) Math.hypot(display.centerX() - capsule.centerX(), display.centerY() - capsule.centerY()),
                (display.height() - capsule.height()) * 0.5f) / capsule.height();
        float strength = squeezeStrength(distance, startDistance);
        float lateral = capsule.centerX() - app.centerX();
        float pull = approachPull(lateral, distance, strength);
        float angle = approachAngle(lateral, app.centerY() - capsule.centerY(),
                capsule.height(), strength) * (1 - IslandWindowBlur.capsuleMerge(distance));
        float across = 1.0f, depth = 1.0f;
        if (strength > 0.0f && Refl.call(output, "getCropRect") instanceof Rect crop && !crop.isEmpty()) {
            across = approachScale(app.width(), capsule.width() * 0.64f, strength);
            depth = approachScale(app.height(), approachHeight(capsule.width(), distance), strength);
            frame.update = update;
            frame.cropCenterX = crop.left + crop.width() * (edge == LEFT ? .08f : edge == RIGHT ? .92f : .5f);
            frame.cropCenterY = crop.top + crop.height() * (edge == TOP ? .08f : .5f);
            frame.scaleX = edge == TOP ? across : depth;
            frame.scaleY = edge == TOP ? depth : across;
            frame.angle = angle;
            frame.pullX = edge == TOP ? pull : 0f;
            frame.pullY = edge == TOP ? 0f : edge * pull;
        }
        Float direction = contactDirection(ARMED, player, distance, lateral / capsule.height());
        if (direction != null) reportContact(direction);
        float alpha = IslandWindowBlur.draw(player, distance, size[0], size[1], app, capsule, across, depth, angle,
                pull, lateAlpha(stockAlpha, distance), edge);
        if (alpha != stockAlpha) {
            Refl.set(update, "alpha", alpha);
        }
    }

    private static Matrix shapeNearCamera(Matrix original, ApproachFrame frame) {
        frame.pivot[0] = frame.cropCenterX;
        frame.pivot[1] = frame.cropCenterY;
        original.mapPoints(frame.pivot);
        Matrix shaped = new Matrix(original);
        shaped.postScale(frame.scaleX, frame.scaleY, frame.pivot[0], frame.pivot[1]);
        shaped.postRotate(frame.angle, frame.pivot[0], frame.pivot[1]);
        shaped.postTranslate(frame.pullX, frame.pullY);
        return shaped;
    }

    static float approachPull(float deltaX, float distance, float strength) {
        return deltaX * strength * IslandWindowBlur.smoothStep((7.0f - distance) / 6.0f);
    }

    static float approachAngle(float deltaX, float rise, float capsuleHeight, float strength) {
        float bearing = (float) Math.toDegrees(Math.atan2(deltaX, Math.max(capsuleHeight, rise)));
        float limited = Math.max(-38f, Math.min(38f, bearing));
        return limited * strength;
    }

    static float squeezeStrength(float distance, float fullScreenDistance) {
        float travel = Math.max(1.0f, fullScreenDistance - 1.8f);
        float progress = Math.max(0.0f, Math.min(1.0f, (fullScreenDistance - distance) / travel));
        return progress * progress * (3.0f - 2.0f * progress);
    }

    static float approachScale(float size, float goal, float strength) {
        return 1.0f - strength * (1.0f - Math.min(1.0f, goal / size));
    }

    static float approachHeight(float capsuleWidth, float distanceInCapsuleHeights) {
        float contact = Math.max(0.0f, Math.min(1.0f, (1.15f - distanceInCapsuleHeights) / 0.85f));
        float settled = contact * contact * (3.0f - 2.0f * contact);
        return capsuleWidth * (1.85f - 0.95f * settled);
    }

    private static void reportContact(float direction) {
        long contactTime = SystemClock.uptimeMillis();
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                Class<?> thread = Class.forName("android.app.ActivityThread");
                if (!(Refl.callStatic(thread, "currentApplication") instanceof Context launcher)) return;
                Intent signal = new Intent(ACTION_CONTACT).setPackage("com.android.systemui");
                signal.putExtra(CONTACT_TIME, contactTime);
                signal.putExtra(CONTACT_DIRECTION, direction);
                BroadcastOptions options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true);
                launcher.sendBroadcast(signal, null, options.toBundle());
            } catch (RuntimeException | ClassNotFoundException failure) {
                XLog.once("IslandCloseAnimation.contact", failure);
            }
        });
    }

    /** The last part of the flight often recenters before impact, so retain the strongest nearby offset. */
    static Float contactDirection(Map<Object, Float> armed, Object player, float distance, float offset) {
        if (distance >= ARM_DISTANCE) armed.putIfAbsent(player, 0f);
        Float previous = armed.get(player);
        if (previous == null) return null;
        float sample = Math.copySign(IslandWindowBlur.smoothStep((Math.abs(offset) - .10f) / .9f), offset);
        if (distance <= 11f && Math.abs(sample) > Math.abs(previous)) {
            previous = sample;
            armed.put(player, sample);
        }
        return distance <= CONTACT_DISTANCE ? armed.remove(player) : null;
    }

    private static RectF rectOf(Object value) {
        if (value instanceof RectF rect) return rect;
        if (value instanceof Rect rect) return new RectF(rect);
        return null;
    }

    static final int TOP = 0, LEFT = -1, RIGHT = 1, NO_EDGE = 2;

    static int cameraEdge(RectF target, int width, int height) {
        return target == null ? NO_EDGE : cameraEdge(target.left, target.top, target.right, target.bottom, width, height);
    }

    static int cameraEdge(float left, float top, float right, float bottom, int width, int height) {
        float w = right - left, h = bottom - top;
        if (w <= 0f || h <= 0f) return NO_EDGE;
        if (top >= -height * .01f && bottom <= height * (width > height ? .15f : .07f)
                && Math.abs((left + right - width) / 2) <= width * .06f
                && w >= 1.35f * h && w <= width * .65f) return TOP;
        if (width <= height || h < 1.35f * w || h > height * .65f
                || Math.abs((top + bottom - height) / 2) > height * .13f) return NO_EDGE;
        if (left >= -height * .05f && right <= height * .16f) return LEFT;
        if (right <= width + height * .05f && left >= width - height * .16f) return RIGHT;
        return NO_EDGE;
    }

    // In the flight coordinate system the camera is always above the incoming app.
    static RectF toFlightAxes(RectF rect, int edge) {
        return switch (edge) {
            case LEFT -> new RectF(-rect.bottom, rect.left, -rect.top, rect.right);
            case RIGHT -> new RectF(rect.top, -rect.right, rect.bottom, -rect.left);
            default -> rect;
        };
    }

    static RectF fromFlightAxes(RectF rect, int edge) {
        return edge == TOP ? rect : toFlightAxes(rect, -edge);
    }

    static float lateAlpha(float stock, float distanceInCapsuleHeights) {
        float progress = Math.max(0.0f, Math.min(1.0f, (distanceInCapsuleHeights - 0.25f) / 2.1f));
        float held = 0.95f * progress * progress * (3.0f - 2.0f * progress);
        return Math.max(stock, held);
    }
}
