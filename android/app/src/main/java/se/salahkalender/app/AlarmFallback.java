package se.salahkalender.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.net.Uri;
import androidx.core.app.NotificationCompat;

/**
 * Used when Android does not let AlarmService start (no exact-alarm permission): a notification
 * whose sound the system itself repeats on the alarm stream, so the alarm is still heard.
 */
final class AlarmFallback {
    static final String ACTION_DISMISS = "se.salahkalender.app.FALLBACK_DISMISS";
    static final String ACTION_SNOOZE = "se.salahkalender.app.FALLBACK_SNOOZE";
    private static final String CHANNEL = "alarm_fallback";
    private static final int NOTIFICATION_ID = 2_000_000_061;

    private AlarmFallback() {}

    static void show(Context ctx, String title, String body) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        createChannel(ctx, nm);
        PendingIntent open = PendingIntent.getActivity(ctx, 5, new Intent(ctx, MainActivity.class),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_salah)
            .setContentTitle(title == null || title.isEmpty() ? "Alarm" : title)
            .setContentText(body)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(AlarmService.MAX_RING_MS)
            .addAction(0, "Snooza 5 min", action(ctx, 6, ACTION_SNOOZE, title, body))
            .addAction(0, "Stäng av", action(ctx, 7, ACTION_DISMISS, title, body))
            .build();
        n.flags |= Notification.FLAG_INSISTENT; // repeat the sound until the user reacts
        nm.notify(NOTIFICATION_ID, n);
    }

    static void cancel(Context ctx) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(NOTIFICATION_ID);
    }

    private static PendingIntent action(Context ctx, int code, String action, String title, String body) {
        Intent i = new Intent(ctx, AlarmReceiver.class).setAction(action).putExtra("title", title).putExtra("body", body);
        return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static void createChannel(Context ctx, NotificationManager nm) {
        if (nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Alarm (reserv)", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Används när appen saknar tillståndet \"Alarm och påminnelser\"");
        ch.setSound(Uri.parse("android.resource://" + ctx.getPackageName() + "/raw/salah_adhan"),
            new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
        ch.enableVibration(true);
        ch.setVibrationPattern(new long[] {0, 800, 600, 800, 600, 800});
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);
    }
}
