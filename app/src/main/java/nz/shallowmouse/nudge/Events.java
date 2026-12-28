package nz.shallowmouse.nudge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Alarms, arriving home, restarts and install results all land here. */
public class Events extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Context c = context.getApplicationContext();
        String action = intent.getAction();
        if (action == null) return;
        switch (action) {
            case Reminders.DAILY: {
                PendingResult wait = goAsync();
                Reminders.daily(c, wait::finish);
                break;
            }
            case Reminders.AFTER_HOME: {
                PendingResult wait = goAsync();
                Reminders.afterHome(c, wait::finish);
                break;
            }
            case Reminders.SNOOZED: {
                PendingResult wait = goAsync();
                Reminders.snoozed(c, wait::finish);
                break;
            }
            case Reminders.SNOOZE:
                Reminders.snooze(c);
                break;
            case Reminders.SKIP:
                Reminders.dismiss(c);
                break;
            case Home.CROSSED:
                Home.crossed(c, intent);
                break;
            case Updater.INSTALL:
                Updater.installResult(c, intent);
                break;
            default: // restarted, updated, or the clock changed
                Reminders.schedule(c);
                Home.watch(c);
                Steps.start(c);
                Widget.refresh(c, null);
        }
    }
}
