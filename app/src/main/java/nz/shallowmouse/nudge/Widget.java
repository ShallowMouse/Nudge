package nz.shallowmouse.nudge;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONObject;

import java.io.File;
import java.text.NumberFormat;
import java.time.LocalDate;

/** Her buddy, today's plan and today's steps on the home screen. Android refreshes it about every half hour. */
public class Widget extends AppWidgetProvider {
    static ComponentName name(Context c) { return new ComponentName(c, Widget.class); }

    static boolean placed(Context c) {
        return AppWidgetManager.getInstance(c).getAppWidgetIds(name(c)).length > 0;
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        PendingResult wait = goAsync();
        refresh(c.getApplicationContext(), wait::finish);
    }

    static void refresh(Context c, Runnable done) {
        if (!placed(c)) { if (done != null) done.run(); return; }
        Steps.week(c, days -> {
            draw(c, days.getOrDefault(LocalDate.now().toString(), 0));
            if (done != null) done.run();
        });
    }

    private static int mix(int a, int b, float part) {
        return Color.rgb(Math.round(Color.red(a) * part + Color.red(b) * (1 - part)),
                Math.round(Color.green(a) * part + Color.green(b) * (1 - part)), Math.round(Color.blue(a) * part + Color.blue(b) * (1 - part)));
    }

    private static void draw(Context c, int counted) {
        JSONObject plan = Reminders.plan(c), typed = plan.optJSONObject("man");
        String status = Reminders.today(plan, "wid", "s"), today = LocalDate.now().toString();
        int goal = Math.max(1, plan.optInt("goal", 4000));
        int steps = typed != null && today.equals(typed.optString("d")) ? Math.max(counted, typed.optInt("n")) : counted;
        if ("Moving day".equals(status) && steps >= goal) status = "Step goal reached";

        // The same colours as the app: made from her top, light or dark.
        boolean dark = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int top = 0xffcf2f4c;
        try { top = Color.parseColor(plan.optString("color", "#cf2f4c")); } catch (IllegalArgumentException ignored) { }
        int back = dark ? mix(top, 0xff1f1826, .2f) : mix(top, Color.WHITE, .13f), ink = dark ? mix(top, Color.WHITE, .08f) : mix(top, 0xff170d18, .28f);
        int track = dark ? mix(top, 0xff241b2c, .45f) : mix(top, Color.WHITE, .3f), fill = dark ? mix(top, Color.WHITE, .5f) : top;

        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setInt(R.id.back, "setColorFilter", back);
        v.setTextColor(R.id.status, ink);
        v.setTextColor(R.id.steps, ink);
        v.setTextViewText(R.id.status, status == null ? "Open Nudge to start" : status);
        NumberFormat n = NumberFormat.getIntegerInstance();
        v.setTextViewText(R.id.steps, n.format(steps) + " of " + n.format(goal) + " steps");
        v.setImageViewBitmap(R.id.bar, bar(Math.min(1f, steps / (float) goal), track, fill));
        Bitmap face = BitmapFactory.decodeFile(new File(c.getFilesDir(), "face.png").getPath());
        if (face != null) v.setImageViewBitmap(R.id.face, face);
        v.setViewVisibility(R.id.steps, status == null ? View.GONE : View.VISIBLE);
        v.setViewVisibility(R.id.bar, status == null ? View.GONE : View.VISIBLE);
        v.setOnClickPendingIntent(R.id.all, PendingIntent.getActivity(c, 2, new Intent(c, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE));
        AppWidgetManager.getInstance(c).updateAppWidget(name(c), v);
    }

    private static Bitmap bar(float part, int track, int fill) {
        int w = 480, h = 32;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas on = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(track);
        on.drawRoundRect(0, 0, w, h, h / 2f, h / 2f, p);
        p.setColor(fill);
        if (part > 0) on.drawRoundRect(0, 0, Math.max(h, w * part), h, h / 2f, h / 2f, p);
        return b;
    }
}
