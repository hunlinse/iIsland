package dev.android.dynamicisland.island.view;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Matrix;
import dev.android.dynamicisland.island.material.LiquidIslandSurface;
import android.graphics.RectF;
import android.graphics.Path;
import dev.android.dynamicisland.island.material.MaterialFrame;
import dev.android.dynamicisland.island.material.FrostedSurface;
import dev.android.dynamicisland.island.material.MaterialShape;
import dev.android.dynamicisland.island.IslandController;
import dev.android.dynamicisland.island.model.IslandItem;
import dev.android.dynamicisland.settings.ModuleSettings;
import dev.android.dynamicisland.island.view.card.Btn;
import dev.android.dynamicisland.island.view.card.CardBody;
import dev.android.dynamicisland.island.view.card.MediaBody;

/**
 * The island's card renderer lent to the notification shade: lays out, draws and hit-tests one card at a time
 * (the one the shade currently asks about) and runs the media seek bar for it.
 */
final class ShadeCards {
    /** Content of a card in the shade is always fully faded in. */
    private static final long SETTLED_ELAPSED_MS = 290;

    private final IslandView view;
    private final StackPainter painter;
    private CardBody body;
    private IslandItem item;
    private float width;
    private boolean iMotion;
    private final FrostedSurface material = new FrostedSurface();
    private final Path materialClip = new Path();
    private final RectF materialBounds = new RectF();
    private final Paint glassFallback = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final LiquidIslandSurface liquid = new LiquidIslandSurface();
    private final LiquidIslandSurface.Surface glass = new LiquidIslandSurface.Surface();
    private final Matrix cardToScreen = new Matrix();

    ShadeCards(IslandView view, StackPainter painter) {
        this.view = view;
        this.painter = painter;
    }

    /** Throws the cached layout away, e.g. after the system font changed. */
    void forget() {
        body = null;
    }
    void clearMaterial() {
        material.clear();
        liquid.clear();
        glass.clear();
    }
    float materialResponse() { return material.responseMean(); }
    float materialResponseMax() { return material.responseMaxNow(); }
    float materialLive() { return material.liveNow(); }
    boolean materialBlending() { return material.blendingNow(); }
    boolean materialAnimating() {
        long now = IslandView.now();
        return liquid.animating(now) || material.animating(now) || body != null && body.animating(now);
    }

    private CardBody bodyFor(IslandItem wanted, float w) {
        view.followFont();
        boolean useIMotion = ModuleSettings.iMode();
        if (body == null || item != wanted || width != w || iMotion != useIMotion) {
            body = view.bodies().create(wanted, w, true);
            iMotion = useIMotion;
            item = wanted;
            width = w;
        }
        return body;
    }

    float heightOf(IslandItem wanted, float w) {
        return bodyFor(wanted, w).h;
    }

    void draw(Canvas canvas, IslandItem wanted, float w) {
        draw(canvas,wanted,w,null,null);
    }

    boolean draw(Canvas canvas, IslandItem wanted, float w, MaterialFrame backdrop, RectF screenBounds) {
        CardBody b = bodyFor(wanted, w);
        materialBounds.set(0, 0, b.w, b.h);
        boolean useGlass = ModuleSettings.liquidIsland();
        if (useGlass || iMotion && !FrostedSurface.requested()) {
            float radius = IMode.expandedCorner(b, view.dp(ModuleSettings.customCardRoundness()
                    ? ModuleSettings.cardCornerRadiusDp() : 28));
            MaterialShape.path(materialClip, materialBounds, radius);
            boolean drawn = false;
            if (useGlass && backdrop != null && screenBounds != null
                    && cardToScreen.setRectToRect(materialBounds, screenBounds, Matrix.ScaleToFit.FILL)) {
                drawn = liquid.draw(canvas, materialClip, materialBounds, radius, 2.4f, backdrop, cardToScreen,
                        0, 0, -1, view.dp(1), ModuleSettings.liquidBlur(), IslandView.now(), glass);
            }
            if (!drawn) {
                liquid.clear();
                glass.clear();
                if (useGlass) {
                    glassFallback.setColor(LiquidIslandSurface.SHADE_FALLBACK);
                    canvas.drawPath(materialClip, glassFallback);
                }
            }
            painter.drawSettledIslandCard(canvas, b, materialClip, materialBounds, SETTLED_ELAPSED_MS, !drawn && !useGlass);
            return drawn;
        }
        float corner=b.cornerRadius(view.dp(28),b.h);
        dev.android.dynamicisland.island.view.media.MediaFx music=wanted.isMedia ? b.materialMusic() : null;
        long now=IslandView.now();if(music!=null)music.advance(now);
        boolean frosted=screenBounds!=null&&material.draw(canvas,backdrop,materialBounds,screenBounds,corner,1,music,now);
        int save=canvas.save();
        if(frosted){MaterialShape.path(materialClip,materialBounds,corner);canvas.clipPath(materialClip);}
        if(!frosted||!wanted.isMedia)painter.drawBackground(b, canvas, materialBounds, 1.0f);
        painter.drawBody(b, canvas, 0.0f, 0.0f, 1.0f, SETTLED_ELAPSED_MS);
        canvas.restoreToCount(save);
        return frosted;
    }

    boolean hasButtonAt(IslandItem wanted, float w, float x, float y) {
        return bodyFor(wanted, w).hit(x, y) != null;
    }

    boolean buttonDown(IslandItem wanted, float w, float x, float y) {
        Btn b = bodyFor(wanted, w).hit(x, y);
        if (b != null) {
            view.buttons().press(b, wanted);
        }
        return b != null;
    }

    boolean seekStart(IslandItem wanted, float w, float x, float y) {
        CardBody b = bodyFor(wanted, w);
        if (!(b instanceof MediaBody) || !((MediaBody) b).onSeekBar(x, y)) {
            return false;
        }
        view.seekBody = (MediaBody) b;
        view.seekFraction = view.seekBody.fractionAt(x);
        view.scheduleFrame();
        return true;
    }

    void seekMove(float x) {
        if (view.seekBody != null) {
            view.seekFraction = view.seekBody.fractionAt(x);
        }
    }

    void seekEnd(boolean commit) {
        MediaBody seeking = view.seekBody;
        view.seekBody = null;
        if (seeking != null) view.scheduleFrame();
        if (commit && seeking != null && seeking.item.mediaSeek != null) {
            seeking.item.mediaSeek.accept((long) (view.seekFraction * seeking.item.mediaDuration));
        }
    }

    /** Runs the button under the point; true when there was one (even one without an effect). */
    boolean tap(IslandItem wanted, float w, float x, float y) {
        Btn b = bodyFor(wanted, w).hit(x, y);
        if (b == null) {
            return false;
        }
        if (b.run != null) {
            b.run.run();
            return true;
        }
        if (b.action == null) {
            return true;
        }
        IslandController controller = IslandController.get();
        if (controller == null) {
            return false;
        }
        controller.onItemAction(wanted, b.action);
        return true;
    }
}
