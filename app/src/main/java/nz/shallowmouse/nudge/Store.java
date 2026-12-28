package nz.shallowmouse.nudge;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

/** Everything the app remembers outside the page, and which permissions it holds. All of it stays on the phone. */
final class Store {
    private Store() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("nudge", Context.MODE_PRIVATE);
    }

    static boolean has(Context c, String permission) {
        return c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean canCountSteps(Context c) {
        return Build.VERSION.SDK_INT < 29 || has(c, Manifest.permission.ACTIVITY_RECOGNITION);
    }

    static boolean canLocate(Context c) {
        return has(c, Manifest.permission.ACCESS_FINE_LOCATION);
    }

    static boolean canLocateInBackground(Context c) {
        return canLocate(c) && (Build.VERSION.SDK_INT < 29 || has(c, Manifest.permission.ACCESS_BACKGROUND_LOCATION));
    }

    static boolean homeSet(Context c) {
        return prefs(c).contains("lat");
    }
}
