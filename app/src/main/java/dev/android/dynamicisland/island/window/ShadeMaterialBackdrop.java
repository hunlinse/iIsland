package dev.android.dynamicisland.island.window;

import android.graphics.Point;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewParent;
import dev.android.dynamicisland.island.material.FrostedSurface;
import dev.android.dynamicisland.island.material.MaterialFrame;
import dev.android.dynamicisland.settings.ModuleSettings;
import dev.android.dynamicisland.xposed.XLog;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

/** One capture/filter worker per shade window, shared by all visible live and music rows. */
public final class ShadeMaterialBackdrop {
    private static final Map<View,Shared> WINDOWS=new WeakHashMap<>();
    private ShadeMaterialBackdrop() { }
    public static void screenBounds(View host,RectF local,RectF out) {
        Matrix matrix=new Matrix();host.transformMatrixToGlobal(matrix);
        float[] origin={0,0};matrix.mapPoints(origin);
        int[] location=new int[2];host.getLocationOnScreen(location);
        matrix.postTranslate(location[0]-origin[0],location[1]-origin[1]);
        out.set(local);matrix.mapRect(out);
    }
    public static MaterialFrame frame(View host) {
        return frame(host, null);
    }
    public static MaterialFrame frame(View host, RectF screenBounds) {
        if(!host.isHardwareAccelerated()||!host.isAttachedToWindow())return null;
        View root=host.getRootView();Shared shared=WINDOWS.get(root);
        boolean glass = screenBounds != null && ModuleSettings.liquidIsland();
        if (!FrostedSurface.requested() && !glass) {
            if(shared!=null)shared.release(host);
            return null;
        }
        try {
            if(shared==null){shared=new Shared(root);WINDOWS.put(root,shared);}
            Client client = shared.clients.computeIfAbsent(host, unused -> new Client());
            client.glass = glass;
            if (glass) {
                float padding = host.getResources().getDisplayMetrics().density * 48f;
                client.bounds.set((int)Math.floor(screenBounds.left - padding), (int)Math.floor(screenBounds.top - padding),
                        (int)Math.ceil(screenBounds.right + padding), (int)Math.ceil(screenBounds.bottom + padding));
            }
            shared.start();
            return shared.frame != null && shared.frame.isLiquid() == glass ? shared.frame : null;
        }catch(Throwable t){XLog.once("shade material capture",t);return null;}
    }
    public static void release(View host) {
        Shared shared=WINDOWS.get(host.getRootView());if(shared!=null)shared.release(host);
    }
    private static boolean visible(View view) {
        if(!view.isAttachedToWindow()||!view.isShown()||view.getWindowVisibility()!=View.VISIBLE)return false;
        for(View node=view;node!=null;) {
            if(node.getAlpha()<=.01f)return false;
            ViewParent parent=node.getParent();node=parent instanceof View ? (View)parent : null;
        }
        return view.getGlobalVisibleRect(new Rect());
    }
    private static final class Client {
        boolean glass;
        final Rect bounds = new Rect();
    }

    private static final class Shared {
        final View root;
        final Handler main=new dev.android.dynamicisland.xposed.GuardedHandler(Looper.getMainLooper());
        final Map<View,Client> clients = new WeakHashMap<>();
        final Rect crop = new Rect();
        final MaterialCapture capture;
        final Point size=new Point();
        final Runnable prune=this::prune;
        MaterialFrame frame;
        boolean scheduled,destroyed;
        Shared(View root) {
            this.root=root;
            capture=new MaterialCapture(root,next -> {
                if(frame==next)return;
                frame=next;
                for(View view:clients.keySet())if(visible(view))view.invalidate();
            });
            root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                public void onViewAttachedToWindow(View v) { }
                public void onViewDetachedFromWindow(View v) {
                    destroyed=true;main.removeCallbacks(prune);capture.destroy();clients.clear();WINDOWS.remove(root);
                    v.removeOnAttachStateChangeListener(this);
                }
            });
        }
        void start() {
            if(destroyed||root.getDisplay()==null)return;
            crop.setEmpty();
            for (Map.Entry<View, Client> entry : clients.entrySet()) {
                if (entry.getKey() != null && entry.getValue().glass && visible(entry.getKey())) {
                    crop.union(entry.getValue().bounds);
                }
            }
            boolean glass = !crop.isEmpty();
            if (!glass) {
                root.getDisplay().getRealSize(size);
                crop.set(0, 0, size.x, size.y);
            }
            capture.update(crop, !clients.isEmpty(), false, glass);
            if(!scheduled){scheduled=true;main.postDelayed(prune,400);}
        }
        void release(View view) {clients.remove(view);if(clients.isEmpty()){capture.stop();frame=null;}}
        void prune() {
            scheduled=false;
            for (Iterator<Map.Entry<View, Client>> it = clients.entrySet().iterator(); it.hasNext();) {
                Map.Entry<View, Client> entry = it.next();
                if (entry.getKey() == null || !visible(entry.getKey())
                        || !(entry.getValue().glass ? ModuleSettings.liquidIsland() : FrostedSurface.requested())) it.remove();
            }
            if(clients.isEmpty()){capture.stop();frame=null;}else start();
        }
    }
}
