package dev.android.dynamicisland.island;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Switch;
import dev.android.dynamicisland.R;
import dev.android.dynamicisland.island.feedback.AudioLevels;
import dev.android.dynamicisland.island.model.IslandItem;
import dev.android.dynamicisland.island.view.IslandHost;
import dev.android.dynamicisland.island.view.IslandView;
import dev.android.dynamicisland.island.window.IslandWindow;
import dev.android.dynamicisland.settings.ModuleSettings;
import dev.android.dynamicisland.settings.SettingsActivity;
import java.time.Duration;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h800dp-mdpi")
public class FullscreenVisibilityTest {
    @Test public void fullscreenOptInKeepsPortraitContentButRespectsLockAodAndRotation() {
        SettingsActivity activity = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        SharedPreferences prefs = ModuleSettings.openStore(activity);
        ModuleSettings.configurePreview(prefs);
        ReflectionHelpers.callInstanceMethod(activity, "visibilityPage");
        Switch option = findSwitch(activity.findViewById(android.R.id.content), activity.getString(R.string.show_in_fullscreen));
        assertNotNull(option);
        assertFalse(option.isChecked());

        IslandPlacement placement = new IslandPlacement(activity, new Handler(Looper.getMainLooper()),
                getClass().getClassLoader(), IslandHost.NONE, new IslandWindow.Listener() {
                    @Override public void onWindowConfigurationChanged() { }
                    @Override public void onWindowInsetsChanged() { }
                }, new AudioLevels());
        placement.ensureWindow(true);
        IslandView view = placement.view();
        assertNotNull(view);
        placement.setStatusBarWindowState(2);
        assertTrue(view.isSuppressedNow());

        option.performClick();
        assertTrue(prefs.getBoolean(ModuleSettings.KEY_SHOW_IN_FULLSCREEN, false));
        ModuleSettings.configurePreview(prefs);
        placement.updateGeometry();
        assertFalse(view.isSuppressedNow());

        placement.setBarState(1);
        assertTrue(view.isSuppressedNow());
        placement.setBarState(0);
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(201));
        assertFalse(view.isSuppressedNow());
        placement.setDozing(true);
        assertTrue(view.isSuppressedNow());
        placement.setDozing(false);
        assertTrue("AOD exit waits for the same safe reveal as unlock", view.isSuppressedNow());
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(201));
        assertFalse(view.isSuppressedNow());

        RuntimeEnvironment.setQualifiers("w800dp-h360dp-land-mdpi");
        placement.updateGeometry();
        assertTrue(view.isSuppressedNow());
        RuntimeEnvironment.setQualifiers("w360dp-h800dp-port-mdpi");
        placement.updateGeometry();
        assertFalse(view.isSuppressedNow());

        option.performClick();
        ModuleSettings.configurePreview(prefs);
        placement.updateGeometry();
        assertTrue(view.isSuppressedNow());
        placement.setStatusBarWindowState(0);
        assertFalse(view.isSuppressedNow());
    }

    @Test public void landscapeOptInKeepsTheIslandInLandscapeAndInFullScreenGamesButNotOnTheLockScreen() {
        SettingsActivity activity = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        SharedPreferences prefs = ModuleSettings.openStore(activity);
        ModuleSettings.configurePreview(prefs);
        assertFalse(prefs.getBoolean(ModuleSettings.KEY_SHOW_IN_LANDSCAPE, false));

        IslandPlacement placement = new IslandPlacement(activity, new Handler(Looper.getMainLooper()),
                getClass().getClassLoader(), IslandHost.NONE, new IslandWindow.Listener() {
                    @Override public void onWindowConfigurationChanged() { }
                    @Override public void onWindowInsetsChanged() { }
                }, new AudioLevels());
        placement.ensureWindow(true);
        IslandView view = placement.view();
        RuntimeEnvironment.setQualifiers("w800dp-h360dp-land-mdpi");
        placement.updateGeometry();
        assertTrue("hidden in landscape by default", view.isSuppressedNow());

        prefs.edit().putBoolean(ModuleSettings.KEY_SHOW_IN_LANDSCAPE, true).commit();
        ModuleSettings.configurePreview(prefs);
        placement.updateGeometry();
        assertFalse("shown in landscape", view.isSuppressedNow());
        placement.setStatusBarWindowState(2);
        assertFalse("shown in a landscape full-screen game", view.isSuppressedNow());
        placement.setBarState(1);
        assertTrue("still hidden on the lock screen", view.isSuppressedNow());
        placement.setBarState(0);

        RuntimeEnvironment.setQualifiers("w360dp-h800dp-port-mdpi");
        placement.updateGeometry();
        assertTrue("portrait full screen still follows its own option", view.isSuppressedNow());
    }

    @Test public void landscapeCardExpandsAndFoldsAtTheTopCenter() {
        RuntimeEnvironment.setQualifiers("w800dp-h360dp-land-mdpi");
        Context context = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = ModuleSettings.openStore(context);
        prefs.edit().putBoolean(ModuleSettings.KEY_SHOW_IN_LANDSCAPE, true)
                .putBoolean(ModuleSettings.KEY_I_MODE, true)
                .putBoolean(ModuleSettings.KEY_LANDSCAPE_AT_CAMERA, false)
                .putInt(ModuleSettings.KEY_PILL_ANCHOR, ModuleSettings.ANCHOR_LEFT)
                .putInt(ModuleSettings.KEY_PILL_Y_DP, 30)
                .commit();
        ModuleSettings.configurePreview(prefs);
        try {
            IslandPlacement placement = new IslandPlacement(context, new Handler(Looper.getMainLooper()),
                    getClass().getClassLoader(), IslandHost.NONE, null, new AudioLevels());
            placement.ensureWindow(true);
            IslandWindow window = placement.window();
            IslandView view = window.view;
            RectF pill = new RectF();
            view.getRestingPillBounds(pill);
            assertEquals(window.windowBounds().width() / 2f, pill.centerX(), .01f);
            assertTrue(pill.top >= 4f && pill.top < 10f);

            IslandItem timer = new IslandItem("timer");
            timer.kind = IslandItem.Kind.TIMER;
            timer.title = "Timer";
            timer.trailing = IslandItem.Trailing.TEXT;
            timer.trailingText = "1:30";
            view.setItems(List.of(timer));
            for (int i = 0; i < 50; i++) {
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
                view.doFrame(android.os.SystemClock.uptimeMillis() * 1_000_000L);
            }
            ReflectionHelpers.callInstanceMethod(ReflectionHelpers.getField(view, "director"), "expand",
                    ReflectionHelpers.ClassParameter.from(List.class, List.of(timer)),
                    ReflectionHelpers.ClassParameter.from(long.class, 0L));
            assertTrue(view.isExpanded());
            Object card = ((List<?>) ReflectionHelpers.getField(ReflectionHelpers.getField(view, "scene"), "cards")).get(0);
            assertEquals(pill.centerX(), springValue(card, "cx", "value"), .5f);
            float width = ReflectionHelpers.getField(card, "targetW");
            assertTrue(width > springValue(card, "w", "value"));
            assertEquals(pill.centerX(), springValue(card, "cx", "target"), .01f);

            view.collapse();
            assertFalse(view.isExpanded());
            assertEquals(pill.centerX(), springValue(card, "cx", "target"), .01f);
            assertEquals(pill.centerY(), (float) ReflectionHelpers.getField(card, "targetCy"), .01f);
        } finally {
            prefs.edit().clear().commit();
            ModuleSettings.configurePreview(prefs);
            RuntimeEnvironment.setQualifiers("w360dp-h800dp-port-mdpi");
        }
    }

    private static float springValue(Object card, String field, String getter) {
        return ReflectionHelpers.callInstanceMethod(ReflectionHelpers.getField(card, field), getter);
    }

    private Switch findSwitch(View view, String title) {
        if (view instanceof Switch && title.contentEquals(view.getContentDescription())) return (Switch) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                Switch found = findSwitch(group.getChildAt(i), title);
                if (found != null) return found;
            }
        }
        return null;
    }
}
