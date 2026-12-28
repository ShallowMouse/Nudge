package nz.shallowmouse.nudge;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import com.google.android.gms.location.Geofence;
import com.google.android.gms.location.GeofencingEvent;
import com.google.android.gms.location.GeofencingRequest;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;

import java.util.function.Consumer;

/** Knows whether she is home by asking Android to watch one circle. The spot is stored only on this phone. */
final class Home {
    private Home() {}

    static final String CROSSED = "nz.shallowmouse.nudge.CROSSED";
    private static final float METRES = 150;

    private static PendingIntent intent(Context c) {
        // Play services fills in the event, so this one has to be mutable.
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        return PendingIntent.getBroadcast(c, 1, new Intent(c, Events.class).setAction(CROSSED), flags);
    }

    @SuppressWarnings("MissingPermission")
    static void setHere(Context c, Consumer<Boolean> done) {
        if (!Store.canLocate(c)) { done.accept(false); return; }
        LocationServices.getFusedLocationProviderClient(c).getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                .addOnSuccessListener(at -> {
                    if (at == null) { done.accept(false); return; }
                    Store.prefs(c).edit().putString("lat", String.valueOf(at.getLatitude())).putString("lng", String.valueOf(at.getLongitude()))
                            .putBoolean("atHome", true).apply();
                    watch(c);
                    done.accept(true);
                }).addOnFailureListener(e -> done.accept(false));
    }

    /** Android forgets circles after a restart or an update, so this is called again each time. */
    @SuppressWarnings("MissingPermission")
    static void watch(Context c) {
        SharedPreferences p = Store.prefs(c);
        if (!Store.homeSet(c) || !Store.canLocateInBackground(c)) return;
        Geofence circle = new Geofence.Builder().setRequestId("home")
                .setCircularRegion(Double.parseDouble(p.getString("lat", "0")), Double.parseDouble(p.getString("lng", "0")), METRES)
                .setExpirationDuration(Geofence.NEVER_EXPIRE).setNotificationResponsiveness(2 * 60 * 1000)
                .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER | Geofence.GEOFENCE_TRANSITION_EXIT).build();
        LocationServices.getGeofencingClient(c).addGeofences(new GeofencingRequest.Builder()
                .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER | GeofencingRequest.INITIAL_TRIGGER_EXIT)
                .addGeofence(circle).build(), intent(c));
    }

    static void forget(Context c) {
        LocationServices.getGeofencingClient(c).removeGeofences(intent(c));
        Reminders.left(c);
        Store.prefs(c).edit().remove("lat").remove("lng").remove("atHome").apply();
    }

    static void crossed(Context c, Intent i) {
        GeofencingEvent event = GeofencingEvent.fromIntent(i);
        if (event == null || event.hasError() || !Store.homeSet(c)) return;
        if (event.getGeofenceTransition() == Geofence.GEOFENCE_TRANSITION_ENTER) Reminders.arrived(c);
        else if (event.getGeofenceTransition() == Geofence.GEOFENCE_TRANSITION_EXIT) Reminders.left(c);
    }
}
