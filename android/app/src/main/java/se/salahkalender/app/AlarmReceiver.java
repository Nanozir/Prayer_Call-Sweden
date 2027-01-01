package se.salahkalender.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import androidx.core.content.ContextCompat;

/** An alarm went off: start the ringing service and set the alarms that come next. */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        String title = intent.getStringExtra("title");
        String body = intent.getStringExtra("body");
        if (AlarmFallback.ACTION_DISMISS.equals(action)) {
            AlarmFallback.cancel(context);
        } else if (AlarmFallback.ACTION_SNOOZE.equals(action)) {
            AlarmFallback.cancel(context);
            AlarmScheduler.set(context, AlarmScheduler.SNOOZE_ID, System.currentTimeMillis() + AlarmService.SNOOZE_MS, title, body);
        } else if (AlarmScheduler.ACTION_REARM.equals(action)) {
            AlarmScheduler.scheduleStored(context);
        } else if (AlarmScheduler.ACTION_FIRE.equals(action)) {
            try {
                ContextCompat.startForegroundService(context, new Intent(context, AlarmService.class)
                    .setAction(AlarmService.ACTION_START).putExtra("title", title).putExtra("body", body));
            } catch (Exception e) {
                // Without the exact-alarm permission Android 12+ refuses to start the service from the background.
                AlarmFallback.show(context, title, body);
            }
            AlarmScheduler.scheduleStored(context);
        }
    }
}
