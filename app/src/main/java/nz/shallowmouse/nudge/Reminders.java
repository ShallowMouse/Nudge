package nz.shallowmouse.nudge;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * The page writes six weeks of reminders ahead ("plan"), leaving out days off, sick days and days already done.
 * This class only decides when to show today's one.
 */
final class Reminders {
    private Reminders() {}

    static final String DAILY = "nz.shallowmouse.nudge.DAILY", AFTER_HOME = "nz.shallowmouse.nudge.AFTER_HOME",
            SNOOZE = "nz.shallowmouse.nudge.SNOOZE", SNOOZED = "nz.shallowmouse.nudge.SNOOZED", SKIP = "nz.shallowmouse.nudge.SKIP";
    private static final long HOUR = 60 * 60 * 1000L;
    private static final String CHANNEL = "nudges";
    /** Nothing is shown later than this. */
    private static final LocalTime LATEST = LocalTime.of(21, 30);
    /** Getting home much earlier than the usual reminder waits for the usual time. */
    private static final long EARLY = 3 * 60 * 60 * 1000L;

    private static PendingIntent alarm(Context c, String action) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, Events.class).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static long at(LocalDate day, LocalTime time) {
        return ZonedDateTime.of(day, time, ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    static JSONObject plan(Context c) {
        try {
            return new JSONObject(Store.prefs(c).getString("plan", "{}"));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static LocalTime usual(JSONObject plan) {
        try {
            return LocalTime.parse(plan.optString("time", "17:30"));
        } catch (RuntimeException e) {
            return LocalTime.of(17, 30);
        }
    }

    private static String todaysLine(JSONObject plan) { return today(plan, "days", "t"); }

    /** One field of today's entry in one of the plan's lists, or null. */
    static String today(JSONObject plan, String list, String field) {
        String today = LocalDate.now().toString();
        JSONArray days = plan.optJSONArray(list);
        for (int i = 0; days != null && i < days.length(); i++) {
            JSONObject d = days.optJSONObject(i);
            if (d != null && today.equals(d.optString("d"))) return d.optString(field);
        }
        return null;
    }

    static void schedule(Context c) {
        LocalTime time = usual(plan(c));
        long next = at(LocalDate.now(), time);
        if (next <= System.currentTimeMillis() + 1000) next = at(LocalDate.now().plusDays(1), time);
        c.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm(c, DAILY));
    }

    static void daily(Context c, Runnable done) {
        schedule(c);
        SharedPreferences p = Store.prefs(c);
        boolean usesHome = Store.homeSet(c) && Store.canLocateInBackground(c) && p.contains("atHome");
        // Out: arriving home will start the countdown. Just in: the countdown is already running.
        if (usesHome && (!p.getBoolean("atHome", true) || p.getLong("due", 0) > System.currentTimeMillis())) done.run();
        else show(c, false, done);
    }

    /** "In an hour" on the notification. */
    static void snooze(Context c) {
        dismiss(c);
        c.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + HOUR, alarm(c, SNOOZED));
    }

    /** The hour is up. If she has moved, or is resting, since then, there is no line for today and nothing shows. */
    static void snoozed(Context c, Runnable done) {
        show(c, true, done);
    }

    static void dismiss(Context c) {
        c.getSystemService(NotificationManager.class).cancel(1);
    }

    static void arrived(Context c) {
        SharedPreferences p = Store.prefs(c);
        boolean wasOut = p.contains("atHome") && !p.getBoolean("atHome", true);
        p.edit().putBoolean("atHome", true).apply();
        JSONObject plan = plan(c);
        if (!wasOut || todaysLine(plan) == null) return;
        long due = System.currentTimeMillis() + p.getInt("delay", 30) * 60_000L;
        if (due < at(LocalDate.now(), usual(plan)) - EARLY || due > at(LocalDate.now(), LATEST)) return;
        p.edit().putLong("due", due).apply();
        c.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, alarm(c, AFTER_HOME));
    }

    static void left(Context c) {
        Store.prefs(c).edit().putBoolean("atHome", false).remove("due").apply();
        c.getSystemService(AlarmManager.class).cancel(alarm(c, AFTER_HOME));
    }

    static void afterHome(Context c, Runnable done) {
        SharedPreferences p = Store.prefs(c);
        p.edit().remove("due").apply();
        if (p.getBoolean("atHome", true)) show(c, false, done);
        else done.run();
    }

    private static void show(Context c, boolean again, Runnable done) {
        JSONObject plan = plan(c);
        String line = again ? today(plan, "days", "s") : todaysLine(plan), today = LocalDate.now().toString();
        if (line == null || !again && today.equals(Store.prefs(c).getString("shown", "")) || LocalTime.now().isAfter(LATEST)) { done.run(); return; }
        Steps.week(c, days -> {
            Integer steps = days.get(today);
            if (steps == null || steps < plan.optInt("goal", Integer.MAX_VALUE)) post(c, plan, line, today);
            done.run();
        });
    }

    private static void post(Context c, JSONObject plan, String line, String today) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (!nm.areNotificationsEnabled()) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Exercise reminders", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
        int colour = 0xffcf2f4c;
        try { colour = Color.parseColor(plan.optString("color", "#cf2f4c")); } catch (IllegalArgumentException ignored) { }
        Notification.Builder b = new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_note).setColor(colour)
                .setContentTitle(plan.optString("who", "Nudge")).setContentText(line)
                .setStyle(new Notification.BigTextStyle().bigText(line)).setContentIntent(open).setAutoCancel(true);
        // Not offered when the hour would run past the latest time of day.
        if (System.currentTimeMillis() + HOUR < at(LocalDate.now(), LATEST))
            b.addAction(new Notification.Action.Builder(null, "In an hour", alarm(c, SNOOZE)).build());
        b.addAction(new Notification.Action.Builder(null, "Not today", alarm(c, SKIP)).build());
        Bitmap face = BitmapFactory.decodeFile(new File(c.getFilesDir(), "face.png").getPath());
        if (face != null) b.setLargeIcon(face);
        nm.notify(1, b.build());
        Store.prefs(c).edit().putString("shown", today).apply();
    }
}
