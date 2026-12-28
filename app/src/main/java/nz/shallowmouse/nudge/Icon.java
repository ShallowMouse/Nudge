package nz.shallowmouse.nudge;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

/** Makes the home screen icon match the chosen character, by switching on one of the aliases in the manifest. */
final class Icon {
    private Icon() {}

    private static final String[] ALL = {"bunny", "cat", "duck", "frog", "axolotl", "dino", "witch", "rottie"};
    private static final int ON = PackageManager.COMPONENT_ENABLED_STATE_ENABLED, OFF = PackageManager.COMPONENT_ENABLED_STATE_DISABLED;

    static void choose(Context c, String pet) {
        for (String known : ALL) if (known.equals(pet)) Store.prefs(c).edit().putString("icon", pet).apply();
    }

    /** Called as the app leaves the screen, because some launchers blink when an icon changes. */
    static void apply(Context c) {
        String want = Store.prefs(c).getString("icon", ALL[0]);
        set(c, want, true); // the new one first, so there is never a moment without an icon
        for (String pet : ALL) if (!pet.equals(want)) set(c, pet, false);
    }

    private static void set(Context c, String pet, boolean on) {
        PackageManager pm = c.getPackageManager();
        ComponentName icon = new ComponentName(c, "nz.shallowmouse.nudge.Icon_" + pet);
        int now = pm.getComponentEnabledSetting(icon);
        boolean isOn = now == ON || now == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && pet.equals(ALL[0]);
        if (isOn != on) pm.setComponentEnabledSetting(icon, on ? ON : OFF, PackageManager.DONT_KILL_APP);
    }
}
