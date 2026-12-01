package dev.android.dynamicisland.settings;

import dev.android.dynamicisland.R;
import dev.android.dynamicisland.island.model.IslandItem;

/** Visibility categories shared by the settings list and the live island. */
public enum IslandActivityType {
    MEDIA(R.string.activity_media),
    CLOCK(R.string.activity_clock),
    CALLS(R.string.group_calls),
    SCREEN_RECORDING(R.string.setting_screen_recording),
    VOICE_RECORDING(R.string.activity_voice_recording),
    CASTING(R.string.activity_casting),
    NAVIGATION(R.string.activity_navigation),
    TRANSFERS(R.string.activity_transfers),
    LIVE(R.string.activity_live),
    ALERTS(R.string.activity_alerts),
    CODES(R.string.group_codes),
    RULES(R.string.activity_rules),
    CHARGING(R.string.group_events_power),
    SOUND(R.string.activity_sound),
    BLUETOOTH(R.string.activity_bluetooth),
    QUICK_SETTINGS(R.string.activity_quick_settings),
    TORCH(R.string.setting_torch_pill),
    HOTSPOT(R.string.activity_hotspot),
    UNLOCK(R.string.activity_unlock),
    PRIVACY(R.string.group_privacy),
    OTHER(R.string.activity_other);

    public final int label;

    IslandActivityType(int label) {
        this.label = label;
    }

    public int mask() {
        return 1 << ordinal();
    }

    public static IslandActivityType forItem(IslandItem item) {
        String key = item.key;
        if (item.screenRecording) return SCREEN_RECORDING;
        if (key.startsWith("cast:")) return CASTING;
        if (key.startsWith("charging:") || key.startsWith("event:charging") || key.startsWith("event:lowbattery")) return CHARGING;
        if (key.startsWith("event:ringer")) return SOUND;
        if (key.startsWith("event:bt:") || key.startsWith("event:headset")) return BLUETOOTH;
        if (key.startsWith("event:toggle:")) return QUICK_SETTINGS;
        if (key.startsWith("torch:")) return TORCH;
        if (key.startsWith("event:hotspot")) return HOTSPOT;
        if (key.startsWith("event:unlock")) return UNLOCK;
        if (key.startsWith("event:privacy")) return PRIVACY;
        if (item.otpCode != null) return CODES;
        if (item.kind == IslandItem.Kind.NAVIGATION) return NAVIGATION;
        if (key.startsWith("rule:")) return RULES;
        if (item.transfer || key.startsWith("task:")) return TRANSFERS;
        return switch (item.kind) {
            case MEDIA -> MEDIA;
            case TIMER -> CLOCK;
            case CALL -> CALLS;
            case RECORDING -> VOICE_RECORDING;
            case CHARGING -> CHARGING;
            case LIVE -> LIVE;
            case PEEK -> ALERTS;
            default -> OTHER;
        };
    }
}
