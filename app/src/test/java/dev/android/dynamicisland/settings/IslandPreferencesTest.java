package dev.android.dynamicisland.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;
import dev.android.dynamicisland.island.model.IslandItem;
import java.lang.reflect.Proxy;
import java.util.HashSet;
import org.junit.Test;

public final class IslandPreferencesTest {
    @Test public void liquidBlurStartsInTheMiddleAndKeepsBothEndsOfTheSlider() {
        assertEquals(50, ModuleSettings.readLiquidBlur(intPreference(ModuleSettings.KEY_LIQUID_BLUR, null)));
        assertEquals(0, ModuleSettings.readLiquidBlur(intPreference(ModuleSettings.KEY_LIQUID_BLUR, 0)));
        assertEquals(0, ModuleSettings.readLiquidBlur(intPreference(ModuleSettings.KEY_LIQUID_BLUR, -1)));
        assertEquals(64, ModuleSettings.readLiquidBlur(intPreference(ModuleSettings.KEY_LIQUID_BLUR, 64)));
        assertEquals(100, ModuleSettings.readLiquidBlur(intPreference(ModuleSettings.KEY_LIQUID_BLUR, 100)));
        assertEquals(100, ModuleSettings.readLiquidBlur(intPreference(ModuleSettings.KEY_LIQUID_BLUR, 101)));
    }

    @Test public void expandedShadowStartsAt35PercentAndCanBeTurnedOff() {
        assertEquals(35, ModuleSettings.readIslandShadow(intPreference(ModuleSettings.KEY_ISLAND_SHADOW, null)));
        assertEquals(0, ModuleSettings.readIslandShadow(intPreference(ModuleSettings.KEY_ISLAND_SHADOW, 0)));
        assertEquals(100, ModuleSettings.readIslandShadow(intPreference(ModuleSettings.KEY_ISLAND_SHADOW, 110)));
    }

    private static SharedPreferences intPreference(String key, Integer value) {
        return (SharedPreferences) Proxy.newProxyInstance(SharedPreferences.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class}, (proxy, method, args) -> {
                    assertEquals("getInt", method.getName());
                    assertEquals(key, args[0]);
                    return value == null ? args[1] : value;
                });
    }

    @Test public void speedPresetsKeepOrdinaryAnimationAtItsCurrentRate() {
        assertTrue(ModuleSettings.speedMultiplier(0) < 1f);
        assertEquals(1f, ModuleSettings.speedMultiplier(ModuleSettings.MOTION_STANDARD), 0);
        assertTrue(ModuleSettings.speedMultiplier(2) > 1f);
        assertEquals(1f, ModuleSettings.speedMultiplier(99), 0);
    }

    @Test public void categoriesSeparateClockCodesAndTheTwoRecordingSources() {
        var masks = new HashSet<Integer>();
        for (IslandActivityType type : IslandActivityType.values()) assertTrue(masks.add(type.mask()));
        classify(IslandActivityType.CLOCK, "oa:timer", IslandItem.Kind.TIMER);
        classify(IslandActivityType.VOICE_RECORDING, "oa:voice", IslandItem.Kind.RECORDING);
        classify(IslandActivityType.CASTING, "cast:share", IslandItem.Kind.RECORDING);
        classify(IslandActivityType.RULES, "rule:delivery", IslandItem.Kind.TASK);
        classify(IslandActivityType.NAVIGATION, "rule:navigation", IslandItem.Kind.NAVIGATION);
        classify(IslandActivityType.TRANSFERS, "task:copy", IslandItem.Kind.TASK);
        var recorder = new IslandItem("cast:share");
        recorder.kind = IslandItem.Kind.RECORDING;
        recorder.screenRecording = true;
        assertEquals(IslandActivityType.SCREEN_RECORDING, IslandActivityType.forItem(recorder));
        var code = new IslandItem("peek:message");
        code.kind = IslandItem.Kind.PEEK;
        code.otpCode = "123456";
        assertEquals(IslandActivityType.CODES, IslandActivityType.forItem(code));
    }

    private static void classify(IslandActivityType type, String key, IslandItem.Kind kind) {
        var item = new IslandItem(key);
        item.kind = kind;
        assertEquals(type, IslandActivityType.forItem(item));
    }
}
