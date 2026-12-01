package dev.android.dynamicisland.island.view;

import android.graphics.Matrix;

/** Maps the compact row onto the camera edge. Expanded cards use the window's normal axes. */
final class SideCamera {
    final Matrix pillToView = new Matrix();
    final Matrix viewToPill = new Matrix();
    final int rotation;
    final int screenWidth;
    final int screenHeight;
    final float x;
    final float y;
    final float clearance;

    SideCamera(int screenWidth, int screenHeight, boolean left, float x, float y, float clearance) {
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
        this.x = x;
        this.y = y;
        this.clearance = clearance;
        rotation = left ? -90 : 90;
        pillToView.setRotate(rotation);
        pillToView.postTranslate(left ? 0f : screenWidth, left ? screenHeight : 0f);
        pillToView.invert(viewToPill);
    }

    float pillX() { return rotation < 0 ? screenHeight - y : y; }
    float pillY() { return rotation < 0 ? x : screenWidth - x; }

    float cardCenterX(float width, float margin) {
        float distance = clearance + width / 2f;
        float center = x + (rotation < 0 ? distance : -distance);
        return Math.max(margin + width / 2f, Math.min(center, screenWidth - margin - width / 2f));
    }

    float cardTop(float height, float margin) {
        return Math.max(margin, Math.min(y - height / 2f, screenHeight - margin - height));
    }

    boolean matches(int width, int height, boolean left, float px, float py, float space) {
        return screenWidth == width && screenHeight == height && (rotation < 0) == left
                && x == px && y == py && clearance == space;
    }
}
