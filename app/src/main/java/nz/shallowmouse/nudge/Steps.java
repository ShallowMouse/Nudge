package nz.shallowmouse.nudge;

import android.content.Context;

import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.fitness.FitnessLocal;
import com.google.android.gms.fitness.LocalRecordingClient;
import com.google.android.gms.fitness.data.LocalBucket;
import com.google.android.gms.fitness.data.LocalDataPoint;
import com.google.android.gms.fitness.data.LocalDataSet;
import com.google.android.gms.fitness.data.LocalDataType;
import com.google.android.gms.fitness.data.LocalField;
import com.google.android.gms.fitness.request.LocalDataReadRequest;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Steps come from the phone's own recorder, which counts while Nudge is closed. No account needed. */
final class Steps {
    private Steps() {}

    interface Result { void got(Map<String, Integer> byDay); }

    static boolean ready(Context c) {
        return Store.canCountSteps(c) && GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(
                c, LocalRecordingClient.LOCAL_RECORDING_CLIENT_MIN_VERSION_CODE) == ConnectionResult.SUCCESS;
    }

    @SuppressWarnings("MissingPermission")
    static void start(Context c) {
        if (ready(c)) FitnessLocal.getLocalRecordingClient(c).subscribe(LocalDataType.TYPE_STEP_COUNT_DELTA);
    }

    /** Totals for today and the six days before it. An empty map means they could not be read. */
    @SuppressWarnings("MissingPermission")
    static void week(Context c, Result result) {
        Map<String, Integer> days = new LinkedHashMap<>();
        if (!ready(c)) { result.got(days); return; }
        ZoneId zone = ZoneId.systemDefault();
        long from = LocalDate.now().minusDays(6).atStartOfDay(zone).toEpochSecond();
        LocalDataReadRequest request = new LocalDataReadRequest.Builder()
                .aggregate(LocalDataType.TYPE_STEP_COUNT_DELTA)
                .bucketByTime(1, TimeUnit.HOURS)
                .setTimeRange(from, System.currentTimeMillis() / 1000, TimeUnit.SECONDS)
                .build();
        FitnessLocal.getLocalRecordingClient(c).readData(request).addOnSuccessListener(response -> {
            // Hourly buckets, so days stay right when the clocks change.
            for (LocalBucket bucket : response.getBuckets()) {
                String day = java.time.Instant.ofEpochMilli(bucket.getStartTime(TimeUnit.MILLISECONDS)).atZone(zone).toLocalDate().toString();
                for (LocalDataSet set : bucket.getDataSets())
                    for (LocalDataPoint point : set.getDataPoints())
                        days.merge(day, point.getValue(LocalField.FIELD_STEPS).asInt(), Integer::sum);
            }
            result.got(days);
        }).addOnFailureListener(e -> result.got(days));
    }
}
