package dev.android.dynamicisland.island.view;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import dev.android.dynamicisland.island.feedback.Haptics;
import dev.android.dynamicisland.island.graphics.Colors;
import dev.android.dynamicisland.island.graphics.Metaball;
import dev.android.dynamicisland.island.graphics.Spring;
import dev.android.dynamicisland.island.model.IslandItem;
import dev.android.dynamicisland.island.view.card.CardBody;
import dev.android.dynamicisland.settings.ModuleSettings;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One selected activity unfolds from its own compact surface. Other activities trade places in the
 * status row while the outgoing and incoming cards move concurrently. This owns presentation only:
 * source priority, notification dismissal and the normal stack renderer remain independent.
 */
final class IMode {
    // The reference resolves its content in about 250 ms and its geometry in about 350 ms.
    static final float RESPONSE = .34f, DAMPING = .90f;
    private final IslandView view;
    private final IslandHost host;
    private final Metrics m;
    private final Scene scene;
    private final BodyFactory bodies;
    private final Director director;
    private final Map<String, Node> nodes = new LinkedHashMap<>();
    private final RectF compactNatural = new RectF();
    private final List<IslandItem> activities = new ArrayList<>();
    private final RectF rect = new RectF(), source = new RectF();
    private final Path clip = new Path();
    private final RectF splitMain = new RectF(), splitBubble = new RectF();
    private final Path splitContour = new Path(), splitNeck = new Path(), splitBubblePath = new Path();
    private final Path glowExclusion = new Path();
    private final RectF glowBounds = new RectF();
    private final Path outlineOcclusion=new Path(),outlineSurface=new Path();
    private final RectF outlineBounds=new RectF();
    private final Path gatherMask=new Path();
    private final RectF gatherOther=new RectF();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String selected;
    private String rowAnchor;
    /** A short popup that arrived is the first of the row (it must not wait behind the pill the row was paged to). */
    private String popupAnchor;
    /** Where the row began before that popup, so it goes back there when the popup is over. */
    private String anchorBeforePopup;
    private boolean initialized;
    private int rowCount;
    private final List<IslandItem> visible = new ArrayList<>(2);
    private Card swipeCard, swipePreview;
    private int swipeDirection;
    private float swipeStart;
    private CompactPage compactPage;
    private boolean gestureHidden;
    private final Spring outline=new Spring(1,.22f,1).setValueThreshold(.001f);

    /** Compact paging keeps one outline per slot; contents move inside it instead of crossing bodies. */
    private final class CompactPage {
        final List<Node> from, to;
        final String anchor;
        final int direction;
        final boolean header;
        final RectF fromMain=new RectF(),fromBubble=new RectF(),toMain=new RectF(),toBubble=new RectF();
        final RectF main=new RectF(),bubble=new RectF();
        final Spring progress=new Spring(0,.30f,.9f).setValueThreshold(.001f);
        final Spring pull=new Spring(0,.36f,.78f).setValueThreshold(.015f);
        final Spring load=new Spring(0,.34f,.82f).setValueThreshold(.001f);
        final ContentBlur[] blur={new ContentBlur(),new ContentBlur(),new ContentBlur(),new ContentBlur()};
        boolean released, commit;
        CompactPage(int direction) {
            this.direction=direction;header=false;from=rowNodes();
            int index=0;
            for(int i=0;i<activities.size();i++) if(activities.get(i).key.equals(from.get(0).item.key)) index=i;
            anchor=activities.get(Math.floorMod(index+direction,activities.size())).key;
            to=rowNodes(anchor);
            from.get(0).bounds(fromMain);if(from.size()>1) from.get(1).bounds(fromBubble);
            rowFrame(to,toMain,toBubble);bounds();
        }
        CompactPage(int direction,String incomingKey) {
            this.direction=direction;header=true;anchor=rowAnchor;
            from=rowNodes();to=rowNodes(rowAnchor,incomingKey);
            from.get(0).bounds(fromMain);if(from.size()>1) from.get(1).bounds(fromBubble);
            rowFrame(to,toMain,toBubble);bounds();
        }
        void bounds() {
            float p=IslandView.clamp01(progress.value());
            interpolate(fromMain,toMain,p,main);interpolate(fromBubble,toBubble,p,bubble);
            if(from.size()<2 && to.size()<2) bubble.setEmpty();
            // The shared outlines respond to the gesture too; they are not static containers.
            float tension=load.value();
            main.inset(-main.width()*.012f*tension,main.height()*.025f*tension);
            main.offset(pull.value(),-m.dp(1.2f)*tension);
            bubble.inset(bubble.width()*.015f*tension,bubble.height()*.015f*tension);
            bubble.offset(pull.value()*.65f,m.dp(.6f)*tension);
        }
        void clear() { for(ContentBlur layer:blur) layer.clear(); }
    }

    private static void interpolate(RectF a,RectF b,float p,RectF out) {
        out.set(a.left+(b.left-a.left)*p,a.top+(b.top-a.top)*p,
                a.right+(b.right-a.right)*p,a.bottom+(b.bottom-a.bottom)*p);
    }

    static final class Node {
        IslandItem item;
        CompactContent compact;
        BubbleContent bubble;
        final Spring x = geometry(), y = geometry(), w = geometry(), h = geometry();
        final Spring alpha = new Spring(0, .30f, 1).setValueThreshold(.002f);
        final Spring presence = new Spring(0, .39f, .53f).setValueThreshold(.001f);
        final Spring press = new Spring(1,.18f,.9f).setValueThreshold(.0005f);
        /** 0 = long pill content; 1 = icon-only bubble content. */
        final Spring iconOnly = new Spring(0, .28f, 1).setValueThreshold(.002f);
        final ContentBlur blur = new ContentBlur();
        final RectF target = new RectF();
        int slot = -1;
        float arrivalWidth;
        float arrivalHeight;
        float arrivalShift;
        boolean removed;
        boolean splittingFromMain;
        boolean cameraMorph;
        Node(IslandView view, IslandItem item) { refresh(view, item); }
        void refresh(IslandView view, IslandItem next) {
            item = next;
            compact = new CompactContent(view, next);
            bubble = new BubbleContent(view, next);
        }
        void bounds(RectF r) {
            float scale = (cameraMorph ? 1f : .48f + .52f * Math.max(0, presence.value())) * press.value();
            // Flatten while spreading, then stretch vertically as the capsule springs back.
            float squash = cameraMorph ? 0f : .17f * Shapes.clampUnit(presence.velocity() / 8);
            float width = Math.max(1, (w.value() + arrivalWidth) * scale * (1 + squash * .25f));
            float height = Math.max(1, (h.value() + arrivalHeight) * scale * (1 - squash));
            float centerX = x.value() + arrivalShift;
            r.set(centerX - width / 2, y.value() - height / 2, centerX + width / 2, y.value() + height / 2);
        }
        boolean moving() {
            return !x.isAtRest() || !y.isAtRest() || !w.isAtRest() || !h.isAtRest()
                    || !alpha.isAtRest() || !presence.isAtRest() || !iconOnly.isAtRest() || !press.isAtRest();
        }
        boolean step(float dt) {
            return x.step(dt) | y.step(dt) | w.step(dt) | h.step(dt) | alpha.step(dt) | presence.step(dt) | iconOnly.step(dt) | press.step(dt);
        }
    }

    private static Spring geometry() {
        return new Spring(0, RESPONSE, DAMPING).setValueThreshold(.15f);
    }

    IMode(IslandView view, IslandHost host, Metrics metrics, Scene scene, BodyFactory bodies, Director director) {
        this.view=view; this.host=host; this.m=metrics; this.scene=scene;
        this.bodies=bodies; this.director=director;
        outline.snapTo(scene.pillOutlineTarget());
    }

    /** The empty pill drawn while there is nothing to show (the "always visible" setting). */
    private void idleBounds(RectF out) {
        float width = m.idleWidth();
        out.set(m.cx - width / 2, m.cy - m.pillH / 2, m.cx + width / 2, m.cy + m.pillH / 2);
    }

    /** True when the empty pill should stay: nothing is shown, the user wants it, and they did not hide the island. */
    private boolean keepsIdle() {
        return ModuleSettings.alwaysVisible() && !gestureHidden;
    }

    void update() {
        syncOutlineTarget();
        boolean fromCamera = scene.mode == Mode.HIDDEN && !gestureHidden;
        boolean wasIdle = scene.restingShown() && scene.springs.visibility.value() > .5f;
        IslandItem soleActivity = scene.mode == Mode.COMPACT && visible.size() == 1 ? visible.get(0) : null;
        List<IslandItem> next = scene.stackItems(Integer.MAX_VALUE);
        if (scene.mode == Mode.COMPACT) reuseRecordingNode(next);
        activities.clear();
        for (Node node : nodes.values()) node.removed=true;
        for (IslandItem item : next) {
            Node node=nodes.get(item.key);
            if (node!=null && !node.removed) continue; // a minimized source must not duplicate a live one
            activities.add(item);
            if (node==null) {
                node=new Node(view,item); seed(node);
                if (wasIdle && activities.size()==1) {
                    // the first activity grows out of the empty pill that is already there
                    idleBounds(rect);
                    node.x.snapTo(rect.centerX()); node.y.snapTo(rect.centerY());
                    node.w.snapTo(rect.width()); node.h.snapTo(rect.height());
                    node.alpha.snapTo(1); node.presence.snapTo(1); node.iconOnly.snapTo(0);
                } else if (fromCamera && activities.size() == 1) {
                    seedCameraMorph(node);
                }
                nodes.put(item.key,node);
            }
            else node.refresh(view,item);
            node.removed=false;
        }
        if(compactPage!=null && (compactPage.from.stream().anyMatch(n->n.removed)
                || compactPage.to.stream().anyMatch(n->n.removed))) finishCompactInteraction();
        // When the second activity arrives, keep the existing capsule and give the newcomer the small slot.
        if (soleActivity != null && activities.size() > 1 && listed(soleActivity.key)
                && popupAnchor == null && !activities.get(0).incomingCall) {
            rowAnchor = soleActivity.key;
        }
        followPopup();
        if (scene.items.isEmpty()) {
            if(scene.mode==Mode.EXPANDED) collapse();
            selected=null;
            scene.mode=Mode.HIDDEN;
            director.cancelAutoCollapse();
            closeCards();
            layout();
            scene.springs.visibility.animateTo(keepsIdle() ? 1 : 0,.66f,1);
        } else {
            if (scene.mode==Mode.HIDDEN && !gestureHidden) scene.mode=Mode.COMPACT;
            scene.springs.visibility.animateTo(gestureHidden ? 0 : 1,.30f,1);
            if (selected!=null && (nodes.get(selected)==null || nodes.get(selected).removed)) {
                if (scene.peekOpen) collapse();
                else {
                    selected=null;
                    // Preserve an open presentation when its source ends; select the next remaining activity.
                    open(activities.get(0).key, false);
                }
            } else if (selected!=null) refreshCard(nodes.get(selected));
            layout(fromCamera);
        }
        scene.mainIn=scene.primary==null ? null : Layer.shown(new CompactContent(view,scene.primary));
        scene.bubbleIn=scene.secondary==null ? null : Layer.shown(new BubbleContent(view,scene.secondary));
        scene.mainOut=null; scene.bubbleOut=null; scene.contentHandoff=null;
        scene.springs.pillBlob.snapTo(1);
        initialized=true;
        resizeWindow();
        changed();
    }

    /** A chip arriving after the notification updates the existing capsule in place. */
    private void reuseRecordingNode(List<IslandItem> next) {
        IslandItem replacement = null;
        for (IslandItem item : next) {
            if (!item.screenRecording) continue;
            if (replacement != null || nodes.containsKey(item.key)) return;
            replacement = item;
        }
        if (replacement == null) return;
        var entries = nodes.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            Node node = entry.getValue();
            if (node.removed || !node.item.screenRecording) continue;
            String oldKey = entry.getKey();
            if (node.item.packageName != null && replacement.packageName != null
                    && !node.item.packageName.equals(replacement.packageName)
                    && !isChipToNotificationPair(oldKey, replacement.key)) continue;
            finishCompactInteraction();
            entries.remove();
            nodes.put(replacement.key, node);
            if (oldKey.equals(rowAnchor)) rowAnchor = replacement.key;
            if (oldKey.equals(anchorBeforePopup)) anchorBeforePopup = replacement.key;
            return;
        }
    }

    private static boolean isChipToNotificationPair(String first, String second) {
        // The system chip can report System UI as owner while Samsung's notification reports Smart Capture.
        return first.startsWith("cast:") != second.startsWith("cast:");
    }

    private boolean listed(String key) {
        Node node=key==null ? null : nodes.get(key);
        return node!=null && !node.removed;
    }

    /**
     * A short popup (do not disturb, a headset, an unlock, ...) goes away by itself after a few seconds, so it has to
     * be seen as the main pill the moment it comes: when the row had been paged to another pill the popup used to
     * wait as the first sub pill and was gone before anyone saw it. When it is over the row goes back to where it was.
     */
    private void followPopup() {
        IslandItem winner=null;
        for(IslandItem item:activities) {
            if(!item.transientPopup) continue;
            if(winner==null || item.priority()>winner.priority()
                    || item.priority()==winner.priority() && item.postTime>winner.postTime) winner=item;
        }
        if(winner==null) {
            if(popupAnchor==null) return;
            finishCompactInteraction();
            if(rowAnchor!=null && rowAnchor.equals(popupAnchor)) rowAnchor=listed(anchorBeforePopup) ? anchorBeforePopup : null;
            popupAnchor=null;anchorBeforePopup=null;
            return;
        }
        if(winner.key.equals(popupAnchor)) return;
        finishCompactInteraction();
        if(popupAnchor==null) anchorBeforePopup=rowAnchor;
        popupAnchor=winner.key;
        rowAnchor=winner.key;
    }

    private void refreshCard(Node node) {
        Card card=scene.findCard(node.item.key);
        if (card==null || card.leaving) return;
        // Rebind current metadata without restarting the transition or losing a dragged control.
        {
            CardBody body=bodies.create(node.item,m.cardWidth(),false);
            if(view.seekBody==card.body && body instanceof dev.android.dynamicisland.island.view.card.MediaBody)
                view.seekBody=(dev.android.dynamicisland.island.view.card.MediaBody)body;
            if(view.sliderBody==card.body && body instanceof dev.android.dynamicisland.island.view.card.SliderBody)
                view.sliderBody=(dev.android.dynamicisland.island.view.card.SliderBody)body;
            card.item=node.item; card.body=body;
            targetExpanded(card);
        }
    }

    private void seed(Node node) {
        bubbleBounds(rect);
        if(rect.isEmpty()) rect.set(m.cx-m.pillH/2,m.cy-m.pillH/2,m.cx+m.pillH/2,m.cy+m.pillH/2);
        node.x.snapTo(rect.centerX());node.y.snapTo(rect.centerY());
        node.w.snapTo(rect.width());node.h.snapTo(rect.height());node.iconOnly.snapTo(1);
    }

    private void cameraBounds(RectF out) {
        float radius = Math.max(m.dp(5), m.holeD * .48f);
        out.set(m.cx - radius, m.cy - radius, m.cx + radius, m.cy + radius);
    }

    private void seedCameraMorph(Node node) {
        cameraBounds(rect);
        node.cameraMorph = true;
        node.w.snapTo(rect.width());
        node.h.snapTo(rect.height());
        node.x.snapTo(rect.centerX());
        node.y.snapTo(rect.centerY());
        node.iconOnly.snapTo(0f);
    }

    private void beginCameraReturn(Node node) {
        if (node.cameraMorph) return;
        node.bounds(rect);
        node.cameraMorph = true;
        node.w.snapTo(rect.width() / node.press.value());
        node.h.snapTo(rect.height() / node.press.value());
        node.x.snapTo(rect.centerX());
        node.y.snapTo(rect.centerY());
        node.arrivalWidth = node.arrivalHeight = node.arrivalShift = 0f;
    }

    boolean paintsCameraMorph() {
        for (Node node : nodes.values()) {
            if (node.cameraMorph && (node.removed || node.slot == 0)) return true;
        }
        return false;
    }

    private float cameraShapeAlpha(float width, float height) {
        float diameter = 2 * Math.max(m.dp(5), m.holeD * .48f);
        float reveal = IslandView.clamp01((Math.max(width, height) - diameter) / m.dp(13));
        return reveal * reveal * (3 - 2 * reveal);
    }

    boolean enteringFromCamera() {
        for (Node node : nodes.values()) {
            if (node.slot == 0 && node.cameraMorph) return true;
        }
        return false;
    }

    private List<Node> rowNodes() {
        return rowNodes(rowAnchor);
    }

    private List<Node> rowNodes(String anchor) {
        return rowNodes(anchor, selected);
    }
    private List<Node> rowNodes(String anchor,String exclude) {
        List<Node> row=new ArrayList<>();
        int first=0;
        if(anchor!=null) for(int i=0;i<activities.size();i++)
            if(activities.get(i).key.equals(anchor)) { first=i; break; }
        for(int i=0;i<activities.size();i++) {
            Node n=nodes.get(activities.get((first+i)%activities.size()).key);
            if(!n.item.key.equals(exclude)) row.add(n);
        }
        return row;
    }

    private void rowFrame(List<Node> row,RectF main,RectF bubble) {
        float diameter=m.bubbleR*2;
        float width=row.isEmpty() ? m.minPillW : scene.pillWidthFor(row.get(0).compact);
        float extra=row.size()>1 ? m.bubbleGap+diameter : 0;
        float margin=m.dp(8);
        width=Math.min(width,Math.max(m.pillH,m.screenW-2*margin-extra));
        float cx=Math.max(margin+width/2,Math.min(m.cx,m.screenW-margin-extra-width/2));
        float bubbleX=cx+width/2+m.bubbleGap+diameter/2;
        main.set(cx-width/2,m.cy-m.pillH/2,cx+width/2,m.cy+m.pillH/2);
        bubble.set(bubbleX-diameter/2,m.cy-diameter/2,bubbleX+diameter/2,m.cy+diameter/2);
    }

    private void layout() {
        layout(false);
    }
    private void layout(boolean preserveEntryOrigins) {
        List<Node> row=rowNodes();
        rowCount=row.size();
        scene.springs.split.snapTo(row.size()>1 ? 1 : 0);
        RectF frameMain=new RectF(),bubble=new RectF();rowFrame(row,frameMain,bubble);
        for(Node n:nodes.values()) {
            n.slot=-1;
            if (!n.removed) n.target.set(bubble);
        }
        if(!row.isEmpty()) {
            Node main=row.get(0); main.slot=0;
            main.target.set(frameMain);
        }
        if(row.size()>1) row.get(1).slot=1;
        visible.clear();
        for(Node n:nodes.values()) {
            if(n.slot>=0 && !n.removed && !gestureHidden) visible.add(n.item);
            boolean inRow = scene.mode == Mode.COMPACT
                    || scene.mode == Mode.EXPANDED && n.item.transientPopup;
            float visible = n.slot >= 0 && !n.removed && inRow ? 1 : 0;
            if (n.removed) {
                if (scene.items.isEmpty() && keepsIdle()) {
                    idleBounds(n.target);
                } else if (scene.items.isEmpty()) {
                    beginCameraReturn(n);
                    cameraBounds(n.target);
                } else if (!row.isEmpty() && !n.cameraMorph) {
                    // The departing sub-pill shrinks into the remaining pill.
                    float radius = Math.min(frameMain.height() / 2, m.bubbleR);
                    float center = frameMain.right - radius;
                    n.target.set(center - radius, frameMain.centerY() - radius,
                            center + radius, frameMain.centerY() + radius);
                }
            } else if (gestureHidden) {
                if (n.alpha.value() > IslandView.MIN_VISIBLE_ALPHA) beginCameraReturn(n);
                cameraBounds(n.target);
            }
            boolean entering=visible>0 && n.alpha.value()<.003f && n.presence.value()<.003f;
            if (!n.cameraMorph && (!initialized || entering && !preserveEntryOrigins)) {
                float centerX = n.target.centerX();
                float centerY = n.target.centerY();
                if (initialized && n.slot == 1 && row.get(0).alpha.value() > .5f) {
                    row.get(0).bounds(rect);
                    // Start inside the main capsule's round end so the two silhouettes briefly overlap.
                    centerX = rect.right - rect.height() / 2;
                    centerY = rect.centerY();
                    n.alpha.snapTo(1);
                    n.splittingFromMain = true;
                }
                n.x.snapTo(centerX); n.y.snapTo(centerY);
                n.w.snapTo(n.target.width()); n.h.snapTo(n.target.height());
                n.iconOnly.snapTo(n.slot==0 ? 0 : 1);
            }
            if (n.slot != 1 || visible == 0) n.splittingFromMain = false;
            n.x.animateTo(n.target.centerX(), n.splittingFromMain ? .43f : RESPONSE, DAMPING);
            n.y.animateTo(n.target.centerY());
            if (n.cameraMorph) {
                // Width unfurls, while height lands first and rebounds more softly.
                n.w.animateTo(n.target.width(), visible > 0 ? .62f : .57f, visible > 0 ? .57f : .93f);
                n.h.animateTo(n.target.height(), visible > 0 ? .47f : .57f, visible > 0 ? .49f : .93f);
            } else {
                n.w.animateTo(n.target.width(), RESPONSE, DAMPING);
                n.h.animateTo(n.target.height(), RESPONSE, DAMPING);
            }
            n.alpha.animateTo(visible, n.cameraMorph && visible == 0 ? .60f : .30f, 1f);
            n.presence.animateTo(visible, .39f, visible > 0 ? .53f : .92f);
            if(!n.removed) n.iconOnly.animateTo(n.slot==0 ? 0 : 1);
        }
        // A departing card returns to its own newly assigned slot, including a slot that is still moving.
        for(Card card:scene.cards) if(card.iMode && card.leaving && !card.iModePaging) targetCompact(card);
    }

    void open(String key, boolean manual) {
        if(gestureHidden) return;
        finishCompactInteraction();
        abortSwipe();
        Node node=nodes.get(key);
        if(node==null || node.removed || scene.sleeping || scene.suppressed || scene.held) return;
        if(key.equals(selected)) { refreshCard(node); changed(); return; }
        boolean wasExpanded=scene.mode==Mode.EXPANDED;
        node.bounds(source);
        if (scene.sideCamera != null) scene.sideCamera.pillToView.mapRect(source);
        float iconOnly=node.iconOnly.value();
        if(manual) {
            if(scene.peekOpen) host.onPeekClosed(director.clearPeek());
            scene.peekOpen=false;
        }
        selected=key;
        scene.mode=Mode.EXPANDED;
        Card incoming=scene.findCard(key);
        if(incoming==null) {
            incoming=new Card(node.item,bodies.create(node.item,m.cardWidth(),false));
            incoming.iMode=true;
            if (scene.sideCamera != null) incoming.sidePillWidth = source.width();
            incoming.cx.snapTo(source.centerX()); incoming.cy.snapTo(source.centerY());
            incoming.w.snapTo(source.width()); incoming.h.snapTo(source.height());
            if (manual) {
                // Carry the held capsule's growth speed into the first expanded frame.
                float pressSpeed = Math.max(0, node.press.velocity()) / node.press.value();
                incoming.w.impulse(source.width() * pressSpeed);
                incoming.h.impulse(source.height() * pressSpeed);
            }
            incoming.iModeRole.snapTo(iconOnly);
            incoming.handoff=ContentHandoff.iMode(null,true,IslandView.now());
            scene.cards.add(incoming);
        } else {
            incoming.item=node.item;
            incoming.body=bodies.create(node.item,m.cardWidth(),false);
            incoming.leaving=false;
            incoming.handoff=ContentHandoff.iMode(incoming.handoff,true,IslandView.now());
        }
        incoming.iModeOpacity.animateTo(1,.16f,1);
        incoming.startAt=IslandView.now(); incoming.contentStart=incoming.startAt;
        incoming.launched=true;
        incoming.dx.animateTo(0,.2f,1);
        view.seekBody=null;
        if(view.sliderBody!=null) view.sliderBody.onSliderEnd();
        view.sliderBody=null;
        scene.springs.stackDx.snapTo(0); scene.springs.stackDy.snapTo(0);
        for(Card card:scene.cards) if(card!=incoming && !card.leaving) leave(card);
        // Keep each activity's visual plane while two surfaces exchange places.
        scene.cards.remove(incoming); scene.cards.add(incoming);
        layout(); targetExpanded(incoming);
        sortSurfaces();
        trimDepartures(); resizeWindow();
        director.scheduleAutoCollapse(ModuleSettings.autoCollapseMs());
        if(!wasExpanded) host.onExpandedChanged(true);
        if(manual) Haptics.perform(view,HapticFeedbackConstants.CONTEXT_CLICK);
        changed();
    }

    void peek(IslandItem item) {
        Node node=nodes.get(item.key);
        if(node==null) { node=new Node(view,item); seed(node); nodes.put(item.key,node); activities.add(item); }
        else node.refresh(view,item);
        boolean listed=false;
        for(int i=0;i<activities.size();i++) if(activities.get(i).key.equals(item.key)) {
            activities.set(i,item);listed=true;break;
        }
        if(!listed) activities.add(item);
        node.removed=false;
        if(!initialized) layout();
        open(item.key,false);
    }

    void next(int direction) {
        if(activities.size()<2 || scene.held || gestureHidden) return;
        if(selected!=null) {
            dragPage(direction>0 ? -1 : 1);
            finishPage(direction>0 ? -1000 : 1000);
        } else {
            if(dragCompact(direction>0 ? -1 : 1)) {
                finishCompactPage(direction>0 ? -m.dp(1000) : m.dp(1000));
            } else {
                // A swipe during the tail of a card's fold still changes the destination row.
                List<Node> row=rowNodes();if(row.isEmpty()) return;
                int index=0;
                for(int i=0;i<activities.size();i++) if(activities.get(i).key.equals(row.get(0).item.key)) index=i;
                rowAnchor=activities.get(Math.floorMod(index+direction,activities.size())).key;layout();changed();
            }
        }
    }

    boolean dragCompact(float distance) {
        if(selected!=null || activities.size()<2 || scene.mode!=Mode.COMPACT || !scene.cards.isEmpty()) return false;
        int direction=distance<0 ? 1 : -1;
        if(compactPage!=null && compactPage.released) finishCompactInteraction();
        if(compactPage==null || compactPage.direction!=direction) {
            if(compactPage!=null) compactPage.clear();
            compactPage=new CompactPage(direction);
        }
        compactPage.progress.snapTo(Math.min(1,Math.abs(distance)/Math.max(m.dp(70),compactPage.fromMain.width())));
        float tension=(float)Math.tanh(Math.abs(distance)/m.dp(65));
        compactPage.pull.snapTo(Math.signum(distance)*m.dp(9)*tension);
        compactPage.load.snapTo(tension);
        compactPage.bounds();changed();return true;
    }
    boolean hasCompactDrag() { return compactPage!=null && !compactPage.header && !compactPage.released; }
    void finishCompactPage(float velocity) {
        if(!hasCompactDrag()) return;
        CompactPage page=compactPage;
        page.commit=Math.abs(velocity)>m.dp(600) ? velocity*page.direction<0 : page.progress.value()>.24f;
        page.released=true;
        float travel=Math.max(m.dp(70),page.fromMain.width());
        float speed=Math.max(-5,Math.min(5,-velocity*page.direction/travel));
        page.progress.impulse(speed-page.progress.velocity());page.progress.animateTo(page.commit ? 1 : 0);
        page.pull.animateTo(0);page.load.animateTo(0);
        if(page.commit) Haptics.perform(view,HapticFeedbackConstants.CONTEXT_CLICK);
        changed();
    }
    void cancelCompactPage() {
        if(!hasCompactDrag()) return;
        compactPage.released=true;compactPage.commit=false;compactPage.progress.animateTo(0);
        compactPage.pull.animateTo(0);compactPage.load.animateTo(0);changed();
    }
    /** Preserve the currently painted slot bounds if a new interaction interrupts the settle. */
    void finishCompactInteraction() {
        if(compactPage==null) return;
        CompactPage page=compactPage;compactPage=null;
        if(!page.header && (page.released ? page.commit : page.progress.value()>=.5f)
                && nodes.containsKey(page.anchor) && !nodes.get(page.anchor).removed) rowAnchor=page.anchor;
        layout();
        for(Node node:nodes.values()) {
            RectF r=node.slot==0 ? page.main : page.bubble;
            boolean represented=!r.isEmpty();if(!represented) r=node.target;
            node.x.snapTo(r.centerX());node.y.snapTo(r.centerY());node.w.snapTo(r.width());node.h.snapTo(r.height());
            float visible=node.slot>=0 && !node.removed && !gestureHidden ? 1 : 0;
            node.alpha.snapTo(represented ? visible : 0);node.iconOnly.snapTo(node.slot==0 ? 0 : 1);
            node.presence.snapTo(node.alpha.value());
            node.alpha.animateTo(visible);
            node.presence.animateTo(visible, .39f, visible > 0 ? .53f : .92f);
            node.press.snapTo(1);
            node.x.animateTo(node.target.centerX());node.y.animateTo(node.target.centerY());
            node.w.animateTo(node.target.width());node.h.animateTo(node.target.height());
        }
        page.clear();changed();
    }

    /**
     * Folds the cards into the pill and lets them leave with the speed of the swipe that closed them: they were
     * moving up, and the pill is above them.
     */
    void collapse(float upwardSpeed) {
        collapse();
        float kick=Math.min(upwardSpeed,m.dp(3000))*.5f;
        if(kick<=0) return;
        for(Card card:scene.cards) if(card.leaving) card.cy.impulse(-kick);
    }

    void collapse() {
        if(scene.mode!=Mode.EXPANDED) return;
        finishCompactInteraction();
        abortSwipe();
        boolean peek=scene.peekOpen;
        String closed=director.clearPeek();
        scene.peekOpen=false; scene.held=false;
        director.cancelAutoCollapse();
        selected=null; scene.mode=scene.items.isEmpty() ? Mode.HIDDEN : Mode.COMPACT;
        closeCards(); layout();
        if(peek) host.onPeekClosed(closed);
        host.onExpandedChanged(false);
        changed();
    }

    boolean hiddenByGesture() { return gestureHidden; }
    void hideByGesture() { hideByGesture(0); }
    /** @param upwardSpeed how fast the swipe was moving up (px/s): the pill leaves faster the faster it was thrown */
    void hideByGesture(float upwardSpeed) {
        if(gestureHidden || scene.sleeping || scene.suppressed || scene.held) return;
        finishCompactInteraction();abortSwipe();
        boolean expanded=scene.mode==Mode.EXPANDED;
        if(scene.peekOpen) host.onPeekClosed(director.clearPeek());
        scene.peekOpen=false;selected=null;gestureHidden=true;scene.mode=Mode.HIDDEN;
        director.cancelAutoCollapse();closeCards();layout();
        scene.springs.stackDx.animateTo(0);scene.springs.stackDy.animateTo(0);
        float hurry=Math.max(0,Math.min(1,upwardSpeed/m.dp(2500)));
        scene.springs.visibility.animateTo(0,.68f-.10f*hurry,1);
        if(expanded) host.onExpandedChanged(false);
        Haptics.perform(view,HapticFeedbackConstants.CONTEXT_CLICK);changed();
    }
    void restoreByGesture() {
        if(!gestureHidden || scene.sleeping || scene.suppressed) return;
        syncOutlineTarget();
        gestureHidden=false;selected=null;
        scene.mode=scene.items.isEmpty() ? Mode.HIDDEN : Mode.COMPACT;
        layout(true);scene.springs.visibility.animateTo(scene.items.isEmpty() && !keepsIdle() ? 0 : 1,.30f,1);
        resizeWindow();Haptics.perform(view,HapticFeedbackConstants.CONTEXT_CLICK);changed();
    }

    private void closeCards() { for(Card card:scene.cards) if(!card.leaving) leave(card); }
    private void leave(Card card) {
        if (card.iModePaging) card.iModeOpacity.snapTo(card.opacity());
        // A fold following a partly completed page starts from the painted position, not the old centre.
        if(card.dx.value()!=0) {
            float velocity=card.cx.velocity()+card.dx.velocity();
            card.cx.snapTo(card.cx.value()+card.dx.value());card.cx.impulse(velocity);card.dx.snapTo(0);
        }
        card.iModePreview=false;card.iModePaging=false;
        card.handoff=ContentHandoff.iMode(card.handoff,false,IslandView.now());
        card.leaving=true; card.leaveAt=IslandView.now();
        card.leaveFromH=card.h.value(); card.leaveFromW=card.w.value();
        card.launched=true;
    }
    private void targetExpanded(Card c) {
        float width=m.cardWidth();
        c.targetW=width; c.targetH=c.body.h;
        c.targetCy = (m.cy - m.pillH / 2) + c.body.h / 2;
        float centerX = m.centredLeft(width) + width / 2f;
        SideCamera side = scene.sideCamera;
        if (side != null) {
            if (c.sidePillWidth <= 0f) c.sidePillWidth = m.pillH;
            centerX = side.cardCenterX(width, m.cardMargin);
            c.targetCy = side.cardTop(c.body.h, m.cardMargin) + c.body.h / 2f;
        }
        c.cx.animateTo(centerX,.43f,.88f);
        // Match the vertical springs so the shape stretches down from the capsule as it overshoots.
        c.cy.animateTo(c.targetCy,.51f,.73f);
        c.w.animateTo(width,.45f,.83f);
        c.h.animateTo(c.targetH,.51f,.73f);
    }

    private final RectF sideFoldBounds = new RectF();
    private void targetCompact(Card c) {
        Node n=nodes.get(c.item.key);
        if(n==null) return;
        RectF end=n.target;
        if (scene.sideCamera != null) {
            sideFoldBounds.set(end);
            scene.sideCamera.pillToView.mapRect(sideFoldBounds);
            end = sideFoldBounds;
        }
        c.targetW=end.width(); c.targetH=end.height(); c.targetCy=end.centerY();
        c.cx.animateTo(end.centerX(),.43f,.86f); c.cy.animateTo(end.centerY(),.46f,.78f);
        c.w.animateTo(end.width(),.46f,.80f); c.h.animateTo(end.height(),.46f,.78f);
        c.iModeRole.animateTo(n.slot==0 ? 0 : 1);
        c.iModeOpacity.animateTo(n.slot>=0 && !n.removed && scene.mode!=Mode.HIDDEN ? 1 : 0,.24f,1);
    }
    private void trimDepartures() {
        // Repeated taps cannot accumulate expensive RemoteViews, GPU materials or native blur windows.
        while(scene.cards.size()>3) {
            Card oldest=null;
            for(Card card:scene.cards) if(card.leaving && !card.iModePreview && card!=swipeCard
                    && (oldest==null || card.leaveAt<oldest.leaveAt)) oldest=card;
            if(oldest==null) break;
            release(oldest);
        }
    }
    private void sortSurfaces() {
        // The blur slots and RemoteViews both consume this same front-to-back ordering.
        scene.cards.sort((a,b)->{
            int plane=Integer.compare(plane(b),plane(a));
            return plane!=0 ? plane : Float.compare(a.cy.value(),b.cy.value());
        });
    }
    private static int plane(Card card) {
        // In the reference, the timer remains above media, and native widgets remain above app content.
        if(card.item.kind==IslandItem.Kind.CALL) return 3;
        if(card.body instanceof dev.android.dynamicisland.island.view.card.TimerBody
                || card.body instanceof dev.android.dynamicisland.island.view.card.RecordingBody) return 2;
        return card.item.isMedia ? 1 : 0;
    }

    static boolean paintsRemoteInSurface(Card card, long time) {
        return card.iMode && (card.leaving || card.iModePaging || card.iModePreview || card.handoff!=null && !card.handoff.finished(time)
                || !card.cx.isAtRest() || !card.cy.isAtRest() || !card.w.isAtRest() || !card.h.isAtRest());
    }
    private void release(Card card) {
        if(scene.blur!=null) scene.blur.release(card);
        card.material.clear();card.contentBlur.clear();card.iModeCompactBlur.clear();
        scene.cards.remove(card);
    }

    /** A drag is a real neighbouring page; it never replays a tap's unfolding-from-the-status-row animation. */
    void dragPage(float distance) {
        if(selected==null || activities.size()<2 || scene.held) return;
        if(swipeCard==null && compactPage!=null) finishCompactInteraction();
        if (swipeCard == null) {
            swipeCard=scene.findCard(selected);
            if(swipeCard==null || swipeCard.leaving) { swipeCard=null;return; }
            swipeStart=swipeCard.dx.value();swipeCard.iModePaging=true;
            swipeCard.pageTravel = m.cardWidth() + m.dp(12);
        }
        float travel = swipeCard.pageTravel;
        float offset = Math.max(-travel, Math.min(travel, swipeStart + distance));
        int direction = offset < 0 ? 1 : -1;
        if(swipePreview==null || direction!=swipeDirection) {
            if (swipePreview != null) returnPreview(swipePreview);
            int index=0;
            for(int i=0;i<activities.size();i++) if(activities.get(i).key.equals(selected)) index=i;
            IslandItem next=activities.get(Math.floorMod(index+direction,activities.size()));
            Card previous=scene.findCard(next.key);
            if (previous != null && previous.iModePaging) {
                swipePreview = previous;
            } else {
                if (previous != null) release(previous);
                swipePreview = new Card(next, bodies.create(next, m.cardWidth(), false));
                scene.cards.add(swipePreview);
            }
            swipePreview.iMode=true;swipePreview.iModePreview=true;swipePreview.iModePaging=true;
            swipePreview.leaving=true;swipePreview.launched=true;
            swipePreview.pageTravel = travel;
            targetExpanded(swipePreview);
            swipePreview.cx.snapTo(swipePreview.cx.target());swipePreview.cy.snapTo(swipePreview.cy.target());
            swipePreview.w.snapTo(swipePreview.targetW);swipePreview.h.snapTo(swipePreview.targetH);
            swipePreview.handoff=ContentHandoff.iMode(null,true,IslandView.now()-1000);
            swipeDirection=direction;
            if (compactPage != null) compactPage.clear();
            compactPage = new CompactPage(direction, next.key);
        }
        swipeCard.dx.snapTo(offset);
        swipePreview.dx.snapTo(offset+swipeDirection*travel);
        if(compactPage!=null && compactPage.header) {
            compactPage.progress.snapTo(IslandView.clamp01(-swipeDirection*offset/travel));
            float tension=(float)Math.tanh(Math.abs(offset)/travel);
            compactPage.pull.snapTo(Math.signum(offset)*m.dp(3)*tension);compactPage.load.snapTo(.45f*tension);
            compactPage.bounds();
        }
        trimDepartures();sortSurfaces();resizeWindow();changed();
    }

    boolean hasPageDrag() { return swipeCard!=null; }
    void finishPage(float velocity) {
        if(swipeCard==null || swipePreview==null) return;
        Node nextSource=nodes.get(swipePreview.item.key);
        if(nextSource==null || nextSource.removed) { settlePage(false,0);return; }
        float offset=swipeCard.dx.value();
        boolean commit=Math.abs(velocity)>m.dp(600) ? velocity*swipeDirection<0
                : Math.abs(offset)>Math.min(m.dp(64),m.cardWidth()*.18f);
        settlePage(commit,velocity);
    }
    void cancelPage() { if(swipeCard!=null && swipePreview!=null) settlePage(false,0); }
    private void settlePage(boolean commit,float velocity) {
        Card old=swipeCard,next=swipePreview;
        swipeCard=null;swipePreview=null;
        float travel = old.pageTravel;
        float speed=Math.max(-m.dp(2200),Math.min(m.dp(2200),velocity));
        old.dx.impulse(speed-old.dx.velocity());next.dx.impulse(speed-next.dx.velocity());
        if(compactPage!=null && compactPage.header) {
            compactPage.released=true;compactPage.commit=commit;
            float normalized=-speed*swipeDirection/travel;
            compactPage.progress.impulse(normalized-compactPage.progress.velocity());
            compactPage.progress.animateTo(commit ? 1 : 0,.34f,.9f);
            compactPage.pull.animateTo(0);compactPage.load.animateTo(0);
        }
        if(commit) {
            if(scene.peekOpen) host.onPeekClosed(director.clearPeek());
            scene.peekOpen=false;
            selected=next.item.key;
            old.leaving=true;old.leaveAt=IslandView.now();old.iModePaging=true;
            next.leaving=false;next.iModePreview=false;next.iModePaging=true;
            old.dx.animateTo(-swipeDirection * travel,.34f,.9f);
            next.dx.animateTo(0,.34f,.9f);
            layout();
            Haptics.perform(view,HapticFeedbackConstants.CONTEXT_CLICK);
        } else {
            old.dx.animateTo(0,.3f,.9f);
            returnPreview(next);
        }
        director.scheduleAutoCollapse(ModuleSettings.autoCollapseMs());changed();
    }

    void abortSwipe() {
        if(swipeCard!=null) swipeCard.dx.animateTo(0,.3f,.9f);
        if(swipePreview!=null) returnPreview(swipePreview);
        swipeCard=null;swipePreview=null;
    }

    private void returnPreview(Card card) {
        card.iModePreview = false;
        card.leaveAt = IslandView.now();
        card.dx.animateTo(swipeDirection * card.pageTravel, .3f, .9f);
    }

    boolean step(float dt,long time) {
        syncOutlineTarget();
        boolean active=outline.step(dt);
        if(compactPage!=null) {
            active|=compactPage.progress.step(dt)|compactPage.pull.step(dt)|compactPage.load.step(dt);compactPage.bounds();
            if(compactPage.released && compactPage.progress.isAtRest() && compactPage.pull.isAtRest()
                    && compactPage.load.isAtRest()) finishCompactInteraction();
        }
        float arrivalWidth = scene.mode == Mode.COMPACT && !scene.shadePulled()
                ? Shapes.arrivalWidth(m, scene.springs.arrival.value()) : 0;
        float arrivalHeight = Shapes.arrivalHeight(arrivalWidth);
        float arrivalShift = Shapes.arrivalCenterShift(arrivalWidth, scene.springs.arrivalOffset.value(),
                scene.springs.arrival.value());
        for (Node n : nodes.values()) {
            n.arrivalWidth = n.slot == 0 ? arrivalWidth : 0;
            n.arrivalHeight = n.slot == 0 ? arrivalHeight : 0;
            n.arrivalShift = n.slot == 0 ? arrivalShift : n.slot == 1 ? arrivalWidth / 2 + arrivalShift : 0;
            active |= n.step(dt);
            if (n.cameraMorph && scene.mode == Mode.COMPACT && n.slot >= 0 && !n.removed && !n.moving()) n.cameraMorph = false;
        }
        for(int i=scene.cards.size()-1;i>=0;i--) {
            Card c=scene.cards.get(i);
            boolean moving=c.cx.step(dt)|c.cy.step(dt)|c.w.step(dt)|c.h.step(dt)|c.dx.step(dt)|c.iModeOpacity.step(dt)|c.iModeRole.step(dt);
            active|=moving || c.handoff!=null && !c.handoff.finished(time) || c.material.animating(time);
            if(c.iModePaging && !c.iModePreview && c!=swipeCard && c.dx.isAtRest()) {
                if(c.leaving) release(c);else c.iModePaging=false;
            } else if (c.leaving && !c.iModePreview && !c.iModePaging && !moving
                    && (c.handoff == null || c.handoff.finished(time))) release(c);
        }
        sortSurfaces();
        nodes.values().removeIf(n->{
            boolean gone=n.removed && n.alpha.isAtRest() && n.alpha.value()<.003f && scene.findCard(n.item.key)==null;
            if(gone) n.blur.clear();
            return gone;
        });
        if(scene.cards.isEmpty() && scene.mode!=Mode.EXPANDED) host.onWindowHeightNeeded(m.compactWindowHeight());
        return active;
    }
    void remeasure() {
        boolean changed=false;
        for(Node n:nodes.values()) if(n.slot==0) changed|=n.compact.remeasure();
        if(changed) { layout(); changed(); }
    }
    boolean animating() {
        if(!outline.isAtRest()) return true;
        if(compactPage!=null && (!compactPage.progress.isAtRest() || !compactPage.pull.isAtRest()
                || !compactPage.load.isAtRest())) return true;
        for(Node n:nodes.values()) if(n.moving()) return true;
        return false;
    }
    void press(String key) {
        for(Node node:nodes.values()) node.press.animateTo(node.item.key.equals(key) ? 1.17f : 1,.54f,1f);
        changed();
    }
    void releasePress() {
        for(Node node:nodes.values()) node.press.animateTo(1,.26f,.88f);
    }
    void relayout() {
        finishCompactInteraction();
        for(Node n:nodes.values()) n.refresh(view,n.item);
        layout();
        for(Card c:scene.cards) if(!c.leaving) {
            c.body=bodies.create(c.item,m.cardWidth(),false); targetExpanded(c);
        }
        resizeWindow(); changed();
    }
    private void resizeWindow() {
        float bottom=m.cy+m.pillH/2;
        for(Card c:scene.cards) bottom=Math.max(bottom,Math.max(c.cy.value()+c.h.value()/2,
                c.leaving ? 0 : c.targetCy+c.targetH/2));
        host.onWindowHeightNeeded(m.windowHeightFor(bottom));
    }
    private void changed() { view.scheduleFrame(); view.scheduleTick(); view.notifyHost(); }

    String selectedKey() { return selected; }
    float outlineOpacity() {
        int mode=ModuleSettings.pillOutlineMode();
        return mode==1 ? 1 : mode==2 ? 0 : IslandView.clamp01(outline.value());
    }
    void syncOutlineTarget() {
        float target=scene.pillOutlineTarget();
        // An invisible island has no contrast transition to animate. Do not leave a half-finished
        // outline spring parked until the next appearance or camera-hole restore.
        if(scene.visibleAlpha()<=IslandView.MIN_VISIBLE_ALPHA) outline.snapTo(target);
        else outline.animateTo(target,target>outline.value() ? .10f : .22f,1);
    }
    /** Keep one sampling registration, including when empty, ready for every possible compact slot. */
    void outlineSamplingBounds(RectF out) {
        float margin=m.dp(8),extra=m.bubbleGap+m.bubbleR*2;
        float width=Math.min(m.maxPillW,m.screenW-margin*2-extra);
        float cx=Math.max(margin+width/2,Math.min(m.cx,m.screenW-margin-extra-width/2));
        out.set(cx-width/2,m.cy-m.pillH/2,cx+width/2+extra,m.cy+m.pillH/2);
    }
    int count() { return activities.size(); }
    List<IslandItem> visibleItems() { return visible; }
    String hit(float x,float y,float pad) {
        if(compactPage!=null) {
            List<Node> row=compactPage.progress.value()<.5f ? compactPage.from : compactPage.to;
            rect.set(compactPage.main);rect.inset(-pad,-pad);
            if(rect.contains(x,y)) return row.get(0).item.key;
            rect.set(compactPage.bubble);rect.inset(-pad,-pad);
            if(row.size()>1 && !compactPage.bubble.isEmpty() && rect.contains(x,y)) return row.get(1).item.key;
            return null;
        }
        for(Node n:nodes.values()) {
            if(n.slot<0 || n.alpha.value()<.4f) continue;
            Card returning=scene.findCard(n.item.key);
            if (returning != null && scene.sideCamera == null && !returning.iModePreview && !returning.iModePaging) {
                if(!returning.leaving) continue;
                rect.set(returning.cx.value()-returning.w.value()/2,returning.cy.value()-returning.h.value()/2,
                        returning.cx.value()+returning.w.value()/2,returning.cy.value()+returning.h.value()/2);
                rect.bottom=Math.min(rect.bottom,m.cy+m.pillH/2+pad);
            } else n.bounds(rect);
            rect.inset(-pad,-pad);
            if(rect.contains(x,y)) return n.item.key;
        }
        return null;
    }
    void mainBounds(RectF out) {
        if(compactPage!=null) { out.set(compactPage.main);return; }
        for(Node n:nodes.values()) if(n.slot==0) { n.bounds(out); return; }
        out.set(m.cx-m.pillH/2,m.cy-m.pillH/2,m.cx+m.pillH/2,m.cy+m.pillH/2);
    }
    void bubbleBounds(RectF out) {
        if(compactPage!=null) { out.set(compactPage.bubble);return; }
        for(Node n:nodes.values()) if(n.slot==1) { n.bounds(out); return; }
        out.setEmpty();
    }
    /** Both status-row slots travel into the camera-hole anchor, rather than shrinking in place. */
    void shadeBounds(RectF from,RectF out) {
        if(from.isEmpty()) { out.setEmpty();return; }
        float gate = Math.max(0f, Math.min(1.15f, scene.springs.shadeGate.value()));
        float width = from.height() * .56f + (from.width() - from.height() * .56f) * gate;
        float height = from.height() * (.56f + .44f * gate);
        float travel = Math.min(1f, gate);
        float cx = m.cx + (from.centerX() - m.cx) * travel;
        float cy = m.cy + (from.centerY() - m.cy) * travel;
        out.set(cx - width / 2, cy - height / 2, cx + width / 2, cy + height / 2);
    }
    private boolean ownsSurface(String key) {
        Card card=scene.findCard(key);
        return card!=null && !card.iModePreview && !card.iModePaging;
    }

    /** Shared fill for the idle island, normal capsules and the swipe preview. */
    private void drawCompactSurface(Canvas canvas, RectF bounds, float radius, long time) {
        clip.reset();
        clip.addRoundRect(bounds, radius, radius, Path.Direction.CW);
        if (!scene.drawLiquid(canvas, clip, bounds, radius, m, time)) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Colors.BLACK);
            canvas.drawRoundRect(bounds, radius, radius, paint);
        } else if (scene.liquidSurface.animating(time)) view.scheduleFrame();
    }

    private void drawIdle(Canvas canvas, long time) {
        idleBounds(rect);
        shadeBounds(rect,rect);
        float radius=rect.height()/2;
        drawCompactSurface(canvas, rect, radius, time);
        if(scene.pillOutlineOpacity()>.01f) {
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(m.outlineW);
            paint.setColor(Colors.withAlpha(Colors.PILL_OUTLINE,scene.pillOutlineOpacity()));
            canvas.drawRoundRect(rect,radius,radius,paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    private static float horizontalGap(RectF first, RectF second) {
        return Math.max(second.left - first.right, first.left - second.right);
    }

    private Node drawJoinedSilhouette(Canvas canvas, long time) {
        Node main = null;
        Node bubble = null;
        for (Node node : nodes.values()) {
            if (node.slot == 0) main = node;
            if (node.slot == 1 && node.alpha.value() > .003f) bubble = node;
        }
        if (main == null || main.alpha.value() < .95f || ownsSurface(main.item.key)) return null;
        main.bounds(splitMain);
        if (bubble != null) {
            bubble.bounds(splitBubble);
            if (horizontalGap(splitMain, splitBubble) >= m.bubbleGap * .83f) bubble = null;
        }
        if (bubble == null) {
            for (Node node : nodes.values()) {
                if (node.slot >= 0 || node.alpha.value() <= .003f || ownsSurface(node.item.key)) continue;
                node.bounds(splitBubble);
                if (RectF.intersects(splitMain, splitBubble)
                        || Math.abs(splitBubble.centerY() - splitMain.centerY()) < splitMain.height() / 2
                        && horizontalGap(splitMain, splitBubble) < m.bubbleGap * .83f) {
                    bubble = node;
                    break;
                }
            }
        }
        if (bubble == null || ownsSurface(bubble.item.key)) return null;
        float mainRadius = splitMain.height() / 2;
        float bubbleRadius = splitBubble.height() / 2;
        float gap = horizontalGap(splitMain, splitBubble);
        float cutoff = m.bubbleGap * .83f;
        if (gap >= cutoff) {
            return null;
        }
        float spread = .58f * (1 - IslandView.clamp01(gap / cutoff));
        splitNeck.rewind();
        boolean fromRight = splitBubble.centerX() >= splitMain.centerX();
        float mainEnd = fromRight ? splitMain.right - mainRadius : splitMain.left + mainRadius;
        float bubbleEnd = fromRight ? splitBubble.left + bubbleRadius : splitBubble.right - bubbleRadius;
        Metaball.neck(mainEnd, splitMain.centerY(), mainRadius,
                bubbleEnd, splitBubble.centerY(), bubbleRadius, spread, splitNeck);
        splitContour.rewind();
        splitContour.addRoundRect(splitMain, mainRadius, mainRadius, Path.Direction.CW);
        splitBubblePath.rewind();
        splitBubblePath.addRoundRect(splitBubble, bubbleRadius, bubbleRadius, Path.Direction.CW);
        splitContour.op(splitBubblePath, Path.Op.UNION);
        if (!splitNeck.isEmpty()) splitContour.op(splitNeck, Path.Op.UNION);
        paint.setStyle(Paint.Style.FILL);
        splitContour.computeBounds(gatherOther);
        if (!scene.drawLiquid(canvas, splitContour, gatherOther, mainRadius, m, time)) {
            paint.setColor(Colors.BLACK);
            canvas.drawRoundRect(splitMain, mainRadius, mainRadius, paint);
            if (bubble.alpha.value() >= .99f) {
                canvas.drawRoundRect(splitBubble, bubbleRadius, bubbleRadius, paint);
            } else {
                paint.setColor(Colors.withAlpha(Colors.BLACK, bubble.alpha.value()));
            }
            canvas.drawPath(splitNeck, paint);
        } else if (scene.liquidSurface.animating(time)) view.scheduleFrame();
        float outlineAlpha = scene.pillOutlineOpacity();
        if (outlineAlpha > .01f) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(m.outlineW);
            paint.setColor(Colors.withAlpha(Colors.PILL_OUTLINE, outlineAlpha));
            canvas.drawPath(splitContour, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        return bubble;
    }

    void draw(Canvas canvas,long time) {
        drawMovingGlows(canvas);
        drawMovingOutlines(canvas);
        if(activities.size()>3 && scene.mode==Mode.EXPANDED && selected!=null) {
            Card card=scene.findCard(selected);
            if(card!=null) {
                float a=card.handoff==null ? 1 : card.handoff.expanded(time);
                paint.setStyle(Paint.Style.FILL);paint.setColor(Colors.withAlpha(Colors.WHITE,.6f*a));
                paint.setTextAlign(Paint.Align.CENTER);paint.setTypeface(android.graphics.Typeface.DEFAULT);
                paint.setTextSize(m.dp(10));
                int index=0;
                for(int i=0;i<activities.size();i++) if(activities.get(i).key.equals(selected)) index=i;
                canvas.drawText((index+1)+" / "+activities.size(),card.cx.value(),
                        card.cy.value()+card.h.value()/2+m.dp(16),paint);
            }
        }
        int overlaySave = canvas.save();
        if (!scene.cards.isEmpty()) clipOverlappingCards(canvas);
        if (scene.sideCamera != null) canvas.concat(scene.sideCamera.pillToView);
        if (scene.restingShown()) drawIdle(canvas, time);
        if (compactPage != null) {
            drawCompactPage(canvas);
            canvas.restoreToCount(overlaySave);
            return;
        }
        float gate=IslandView.clamp01(scene.springs.shadeGate.value());
        float contentAlpha=IslandView.clamp01((gate-.45f)/.4f);
        Node splitting = gate >= .999f ? drawJoinedSilhouette(canvas,time) : null;
        for(Node n:nodes.values()) {
            if (ownsSurface(n.item.key)) continue;
            n.bounds(rect);
            float alpha = n.cameraMorph ? cameraShapeAlpha(rect.width(), rect.height())
                    : IslandView.clamp01(n.alpha.value());
            if (alpha < .003f) continue;
            shadeBounds(rect,rect);
            boolean joined = splitting != null && (n.slot == 0 || n == splitting);
            if (!joined || n.slot == 0) view.drawCompactGlow(canvas,rect,alpha*contentAlpha);
            int opacity = Math.round(alpha * 255);
            int save = opacity == 255 ? canvas.save()
                    : canvas.saveLayerAlpha(rect.left - m.dp(2), rect.top - m.dp(2),
                            rect.right + m.dp(2), rect.bottom + m.dp(2), opacity);
            float radius=rect.height()/2;
            if (!joined || n == splitting && alpha < .99f) drawCompactSurface(canvas, rect, radius, time);
            if(!joined && scene.pillOutlineOpacity()>.01f) {
                int strokeSave=canvas.save();
                if(gate<.999f) {
                    gatherMask.reset();
                    for(Node other:nodes.values()) if(other!=n && other.alpha.value()>.95f && !ownsSurface(other.item.key)) {
                        other.bounds(gatherOther);shadeBounds(gatherOther,gatherOther);
                        outlineSurface.reset();outlineSurface.addRoundRect(gatherOther,gatherOther.height()/2,gatherOther.height()/2,Path.Direction.CW);
                        gatherMask.op(outlineSurface,Path.Op.UNION);
                    }
                    canvas.clipOutPath(gatherMask);
                }
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(m.outlineW);
                paint.setColor(Colors.withAlpha(Colors.PILL_OUTLINE,scene.pillOutlineOpacity()));
                canvas.drawRoundRect(rect,radius,radius,paint);paint.setStyle(Paint.Style.FILL);
                canvas.restoreToCount(strokeSave);
            }
            clip.reset();clip.addRoundRect(rect,radius,radius,Path.Direction.CW);canvas.clipPath(clip);
            float role=IslandView.clamp01(n.iconOnly.value());
            float speed=Math.max(Math.max(Math.abs(n.x.velocity()),Math.abs(n.y.velocity())),
                    Math.max(Math.abs(n.w.velocity()),Math.abs(n.h.velocity())));
            float motionBlur=IslandView.clamp01(speed/m.dp(600));
            motionBlur*=motionBlur;
            float blur=Math.max(1-IslandView.clamp01(n.presence.value()),
                    Math.max(motionBlur,Math.max(1-contentAlpha,Math.abs(n.iconOnly.target()-role))));
            float iconAlpha = n.slot == 1 && n.presence.target() > 0
                    ? contentAlpha * IslandView.clamp01((n.presence.value() - .40f) / .50f) : contentAlpha;
            if (n.cameraMorph) {
                float emergence = (rect.width() - Math.max(m.dp(10), m.holeD)) / m.dp(36);
                iconAlpha *= IslandView.clamp01(emergence);
            }
            if (n == splitting && n.splittingFromMain) iconAlpha *= IslandView.clamp01((splitBubble.centerX() - splitMain.right) / radius);
            Canvas content=n.blur.begin(canvas,rect,blur,m.dp(ContentBlur.RADIUS_DP));
            try { drawCompact(content,n,rect,role,iconAlpha); }
            finally { n.blur.end(canvas,content); }
            if(n.slot==1 && rowCount>2 && contentAlpha>.01f) drawOverflow(canvas,rect,rowCount-2,contentAlpha);
            canvas.restoreToCount(save);
        }
        canvas.restoreToCount(overlaySave);
    }
    private final Path pageOcclusion = new Path();
    private final Path pageCardPath = new Path();
    private final RectF pageCardBounds = new RectF();

    private void clipOverlappingCards(Canvas canvas) {
        pageOcclusion.rewind();
        for (Card card : scene.cards) {
            float openingSize = scene.sideCamera == null ? card.h.value() : card.w.value();
            if (card.opacity() < .15f || openingSize <= m.pillH + m.dp(5)) continue;
            view.computeCard(card, pageCardBounds);
            if (pageCardBounds.isEmpty()) continue;
            dev.android.dynamicisland.island.material.MaterialShape.path(pageCardPath, pageCardBounds,
                    corner(card, pageCardBounds, m.pillH, m.cardRadius), materialPower(card, m.pillH));
            pageOcclusion.addPath(pageCardPath);
        }
        canvas.clipOutPath(pageOcclusion);
    }

    private void drawCompactPage(Canvas canvas) {
        CompactPage page=compactPage;
        drawPageCell(canvas,page,page.main,0);
        if(page.from.size()>1 && page.to.size()>1) drawPageCell(canvas,page,page.bubble,1);
    }
    private void drawPageCell(Canvas canvas,CompactPage page,RectF frame,int slot) {
        float gate=IslandView.clamp01(scene.springs.shadeGate.value());
        float contentAlpha=IslandView.clamp01((gate-.45f)/.4f);
        RectF bounds=new RectF();shadeBounds(frame,bounds);
        view.drawCompactGlow(canvas,bounds,contentAlpha);
        float radius=bounds.height()/2;
        drawCompactSurface(canvas, bounds, radius, IslandView.now());
        if(scene.pillOutlineOpacity()>.01f) {
            int strokeSave=canvas.save();
            if(gate<.999f) {
                RectF other=slot==0 ? page.bubble : page.main;
                if(!other.isEmpty()) {
                    shadeBounds(other,gatherOther);gatherMask.reset();
                    gatherMask.addRoundRect(gatherOther,gatherOther.height()/2,gatherOther.height()/2,Path.Direction.CW);canvas.clipOutPath(gatherMask);
                }
            }
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(m.outlineW);
            paint.setColor(Colors.withAlpha(Colors.PILL_OUTLINE,scene.pillOutlineOpacity()));
            canvas.drawRoundRect(bounds,radius,radius,paint);paint.setStyle(Paint.Style.FILL);
            canvas.restoreToCount(strokeSave);
        }
        int save=canvas.save();clip.reset();clip.addRoundRect(bounds,radius,radius,Path.Direction.CW);canvas.clipPath(clip);
        float p=IslandView.clamp01(page.progress.value());
        boolean unchanged=page.from.get(slot).item.key.equals(page.to.get(slot).item.key);
        float blur=Math.max(1-contentAlpha,unchanged ? 0 : 4*p*(1-p)*.65f);
        for(int incoming=0;incoming<(unchanged ? 1 : 2);incoming++) {
            float alpha=contentAlpha*(unchanged ? 1 : incoming==1 ? p : 1-p);
            if(alpha<.002f) continue;
            Node node=(incoming==1 ? page.to : page.from).get(slot);
            Canvas layer=page.blur[slot*2+incoming].begin(canvas,bounds,blur,m.dp(ContentBlur.RADIUS_DP));
            int shift=layer.save();
            if(!unchanged) layer.translate(page.direction*m.dp(slot==0 ? 22 : 8)*(incoming==1 ? 1-p : -p),0);
            drawCompact(layer,node,bounds,slot,alpha);
            layer.restoreToCount(shift);page.blur[slot*2+incoming].end(canvas,layer);
        }
        if(slot==1 && page.to.size()>2) drawOverflow(canvas,bounds,page.to.size()-2,contentAlpha);
        canvas.restoreToCount(save);
    }
    private void drawMovingGlows(Canvas canvas) {
        if(!ModuleSettings.ambientGlow() || scene.cards.isEmpty()) return;
        int save=canvas.save();
        glowExclusion.reset();
        for(Card card:scene.cards) {
            view.computeCard(card,glowBounds);
            float corner=corner(card,glowBounds,m.pillH,m.cardRadius);
            glowExclusion.addRoundRect(glowBounds,corner,corner,Path.Direction.CW);
        }
        // This layer is above native card slots. A halo must never tint their opaque foregrounds.
        canvas.clipOutPath(glowExclusion);
        for(Card card:scene.cards) {
            view.computeCard(card,glowBounds);
            float progress = shapeExpansion(card, m.pillH);
            float thickness = scene.sideCamera == null ? glowBounds.height() : glowBounds.width();
            float density = Math.min(1f, m.pillH / Math.max(1f, thickness));
            float alpha=(1-progress)*density*density*card.opacity()*scene.shadeAlpha();
            // Carry the existing compact halo from the first unfolding frame to the last returning frame.
            // Its energy declines continuously as the surface grows into a full card.
            view.drawCompactGlow(canvas,glowBounds,alpha);
        }
        canvas.restoreToCount(save);
    }
    private void drawMovingOutlines(Canvas canvas) {
        float contrast=outlineOpacity();
        if(contrast<.002f || scene.cards.isEmpty()) return;
        outlineOcclusion.reset();
        for(int i=0,n=scene.cards.size();i<n;i++) {
            Card card=scene.cards.get(i);
            view.computeCard(card,outlineBounds);
            float opacity=card.opacity();
            if(!card.iMode || opacity<.003f) continue;
            float corner=corner(card,outlineBounds,m.pillH,m.cardRadius);
            dev.android.dynamicisland.island.material.MaterialShape.path(
                    outlineSurface, outlineBounds, corner, materialPower(card, m.pillH));
            float opening = shapeExpansion(card, m.pillH);
            // A material's intrinsic rim is separate from this pill contrast outline. Keep the
            // latter on the same exterior contour before, during and after the native card slot.
            float alpha=contrast*opacity*(1-opening);
            if(alpha>.002f) {
                int save=canvas.save();canvas.clipOutPath(outlineOcclusion);
                paint.setShader(null);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(m.outlineW);
                paint.setColor(Colors.withAlpha(Colors.PILL_OUTLINE,alpha));
                canvas.drawPath(outlineSurface,paint);
                paint.setStyle(Paint.Style.FILL);canvas.restoreToCount(save);
            }
            // Native slots are painted below this overlay; do not put a departing card's edge
            // on top of a nearer card while they overlap.
            outlineOcclusion.op(outlineSurface,Path.Op.UNION);
        }
    }
    private void drawCompact(Canvas canvas,Node n,RectF r,float iconOnly,float alpha) {
        if(iconOnly<.999f) {
            // A wider capsule adds space between its leading/trailing contents. It must not widen
            // the artwork, glyphs, digits or waveform. Only shrink uniformly while returning to a bubble.
            float scale=Math.max(.001f,Math.min(1,Math.min(r.height()/m.pillH,r.width()/n.compact.desiredWidth())));
            float width=r.width()/scale;
            RectF natural=compactNatural;
            natural.set(r.centerX()-width/2,r.centerY()-m.pillH/2,r.centerX()+width/2,r.centerY()+m.pillH/2);
            int save=canvas.save();canvas.scale(scale,scale,r.centerX(),r.centerY());
            n.compact.draw(canvas,natural,alpha*(1-iconOnly),1000);canvas.restoreToCount(save);
        }
        if(iconOnly>.001f) {
            float d=Math.min(r.width(),r.height());
            RectF bubble=new RectF(r.centerX()-d/2,r.centerY()-d/2,r.centerX()+d/2,r.centerY()+d/2);
            n.bubble.draw(canvas,bubble,alpha*iconOnly,1000);
        }
    }
    private void drawOverflow(Canvas canvas,RectF r,int extra,float alpha) {
        paint.setStyle(Paint.Style.FILL);paint.setColor(Colors.withAlpha(Colors.BLACK,.9f*alpha));
        canvas.drawRoundRect(r.centerX()-m.dp(10),r.bottom-m.dp(12),r.centerX()+m.dp(10),r.bottom-m.dp(1),m.dp(5),m.dp(5),paint);
        paint.setTextAlign(Paint.Align.CENTER);paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        paint.setTextSize(m.dp(8));paint.setColor(Colors.withAlpha(Colors.WHITE,alpha));
        canvas.drawText("+"+extra,r.centerX(),r.bottom-m.dp(3),paint);
    }
    /** Drawn inside the same moving surface as expanded content, so there is no blank handoff. */
    void drawCompactCard(Canvas canvas,Card card,RectF r,long time) {
        Node n=nodes.get(card.item.key);
        if(n==null || card.handoff==null) return;
        float compact=card.handoff.compact(time);
        if(compact<.002f) return;
        float blur=Math.max(motionBlur(card,m.dp(1000)),
                (float)Math.min(1,1.5*Math.sqrt(card.handoff.compactBlur(time))));
        Canvas target=card.iModeCompactBlur.begin(canvas,r,blur,m.dp(ContentBlur.RADIUS_DP));
        int save = target.save();
        try {
            SideCamera side = scene.sideCamera;
            RectF bounds = r;
            if (side != null) {
                compactCardBounds.set(r);
                side.viewToPill.mapRect(compactCardBounds);
                bounds = compactCardBounds;
                target.concat(side.pillToView);
            }
            drawCompact(target,n,bounds,IslandView.clamp01(card.iModeRole.value()),compact);
        }
        finally {
            target.restoreToCount(save);
            card.iModeCompactBlur.end(canvas,target);
        }
    }
    private final RectF compactCardBounds = new RectF();
    static float motionBlur(Card card,float fullSpeed) {
        float speed=Math.max(Math.max(Math.abs(card.cx.velocity()),Math.abs(card.cy.velocity())),
                Math.max(Math.abs(card.w.velocity()),Math.abs(card.h.velocity())));
        float amount=IslandView.clamp01(speed/Math.max(1,fullSpeed));
        return amount*amount;
    }

    static float corner(Card card,RectF r,float pillHeight,float maximum) {
        float progress = shapeExpansion(card, pillHeight);
        float compact=Math.min(r.width(),r.height())/2;
        float expanded = expandedCorner(card.body, maximum);
        // Round out the whole surface during stretch; the effect peaks between the two resting shapes.
        float rounding = pillHeight * .18f * 4 * progress * (1 - progress);
        return Math.min(compact,compact+(expanded-compact)*progress+rounding);
    }
    static float expandedCorner(CardBody body, float maximum) {
        return ModuleSettings.customCardRoundness() ? body.cornerRadius(maximum, body.h)
                : Math.min(maximum * 1.55f, body.h * .49f);
    }

    static float materialPower(Card card,float pillHeight) {
        float p = shapeExpansion(card, pillHeight);
        return 2+.4f*p*p*(3-2*p);
    }

    static float shapeExpansion(Card card, float pillHeight) {
        if (card.sidePillWidth > 0f) {
            return IslandView.clamp01((card.w.value() - card.sidePillWidth) / Math.max(1f, card.body.w - card.sidePillWidth));
        }
        return IslandView.clamp01((card.h.value() - pillHeight) / Math.max(1f, card.body.h - pillHeight));
    }

    void dispose() {
        if(compactPage!=null) { compactPage.clear();compactPage=null; }
        swipeCard=null;swipePreview=null;
        for(Card c:new ArrayList<>(scene.cards)) release(c);
        for(Node node:nodes.values()) node.blur.clear();
        nodes.clear();activities.clear();visible.clear();
    }

    void finishSleeping() {
        if(compactPage!=null) { compactPage.clear();compactPage=null; }
        swipeCard=null;swipePreview=null;
        selected=null;
        for(Card c:new ArrayList<>(scene.cards)) release(c);
        scene.mode=scene.items.isEmpty() || gestureHidden ? Mode.HIDDEN : Mode.COMPACT;
        layout();
        for(Node n:nodes.values()) {
            n.x.snapTo(n.target.centerX());n.y.snapTo(n.target.centerY());
            n.w.snapTo(n.target.width());n.h.snapTo(n.target.height());
            n.alpha.snapTo(n.slot>=0 && !n.removed && !gestureHidden ? 1 : 0);n.iconOnly.snapTo(n.slot==0 ? 0 : 1);
            n.presence.snapTo(n.alpha.value());
            n.press.snapTo(1);
        }
    }
}
