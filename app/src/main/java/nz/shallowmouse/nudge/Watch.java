package nz.shallowmouse.nudge;

import android.annotation.TargetApi;
import android.content.Context;
import android.content.SharedPreferences;
import android.health.connect.AggregateRecordsGroupedByPeriodResponse;
import android.health.connect.AggregateRecordsRequest;
import android.health.connect.HealthConnectException;
import android.health.connect.HealthConnectManager;
import android.health.connect.HealthPermissions;
import android.health.connect.LocalTimeRangeFilter;
import android.health.connect.datatypes.StepsRecord;
import android.os.Build;
import android.os.OutcomeReceiver;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Steps the watch's own app has shared through Health Connect, which is part of Android 14 and newer. */
final class Watch {
    private Watch() {}

    static boolean possible(Context c) {
        return Build.VERSION.SDK_INT >= 34 && c.getSystemService(HealthConnectManager.class) != null;
    }

    static boolean on(Context c) {
        return possible(c) && Store.has(c, HealthPermissions.READ_STEPS);
    }

    static void week(Context c, Steps.Result result) {
        if (on(c)) read(c, result);
        else result.got(new LinkedHashMap<>());
    }

    @TargetApi(34)
    private static void read(Context c, Steps.Result result) {
        AggregateRecordsRequest<Long> request = new AggregateRecordsRequest.Builder<Long>(new LocalTimeRangeFilter.Builder()
                .setStartTime(LocalDate.now().minusDays(6).atStartOfDay()).setEndTime(LocalDateTime.now()).build())
                .addAggregationType(StepsRecord.STEPS_COUNT_TOTAL).build();
        try {
            c.getSystemService(HealthConnectManager.class).aggregateGroupByPeriod(request, Period.ofDays(1), c.getMainExecutor(),
                    new OutcomeReceiver<List<AggregateRecordsGroupedByPeriodResponse<Long>>, HealthConnectException>() {
                        @Override
                        public void onResult(List<AggregateRecordsGroupedByPeriodResponse<Long>> days) {
                            Map<String, Integer> out = new LinkedHashMap<>();
                            for (AggregateRecordsGroupedByPeriodResponse<Long> day : days) {
                                Long n = day.get(StepsRecord.STEPS_COUNT_TOTAL);
                                if (n != null) out.put(day.getStartTime().toLocalDate().toString(), n.intValue());
                            }
                            String today = LocalDate.now().toString();
                            Store.prefs(c).edit().putString("watchDay", today).putInt("watchSteps", out.getOrDefault(today, 0)).apply();
                            result.got(out);
                        }

                        @Override
                        public void onError(HealthConnectException e) { result.got(last(c)); }
                    });
        } catch (RuntimeException e) {
            result.got(last(c));
        }
    }

    /** Android may refuse while Nudge is closed, so reminders and the widget fall back to the last count seen today. */
    private static Map<String, Integer> last(Context c) {
        SharedPreferences p = Store.prefs(c);
        Map<String, Integer> out = new LinkedHashMap<>();
        String today = LocalDate.now().toString();
        if (today.equals(p.getString("watchDay", ""))) out.put(today, p.getInt("watchSteps", 0));
        return out;
    }
}
