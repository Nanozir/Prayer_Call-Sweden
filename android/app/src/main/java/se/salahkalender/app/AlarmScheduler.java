package se.salahkalender.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Prayer alarm clocks. The list sent by the app is kept in SharedPreferences, so
 * AlarmBootReceiver can set them again after a reboot, time change or update without the web part.
 * Android allows 500 alarms per app and the notifications use up to 400, so only the next
 * MAX_SET are handed to the system. AlarmReceiver tops them up every time an alarm goes off.
 * Uses AlarmManager.setAlarmClock: shown in the status bar and exempt from Doze.
 */
final class AlarmScheduler {
    static final String PREFS = "salah_alarms";
    static final String KEY = "list";
    static final String ACTION_FIRE = "se.salahkalender.app.ALARM_FIRE";
    static final int SNOOZE_ID = 2_000_000_050; // request code of the snooze alarm, apart from the prayer alarm ids

    static final String ACTION_REARM = "se.salahkalender.app.ALARM_REARM";
    private static final int REARM_ID = 2_000_000_051;
    private static final long REARM_MS = 6 * 60 * 60_000L;
    private static final int MAX_SET = 50;

    private AlarmScheduler() {}

    static boolean canScheduleExact(Context ctx) {
        if (Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    /** Cancels everything set earlier, stores the new list and sets the future ones. */
    static void replaceAll(Context ctx, JSONArray alarms) {
        cancelAll(ctx);
        prefs(ctx).edit().putString(KEY, alarms.toString()).apply();
        scheduleStored(ctx);
    }

    static void cancelAll(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am != null) {
            JSONArray list = stored(ctx);
            for (int i = 0; i < list.length(); i++) {
                JSONObject a = list.optJSONObject(i);
                if (a == null) continue;
                PendingIntent set = PendingIntent.getBroadcast(ctx, a.optInt("id"), baseIntent(ctx, a.optInt("id")),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_NO_CREATE);
                if (set != null) am.cancel(set);
            }
        }
        if (am != null) am.cancel(rearmIntent(ctx));
        prefs(ctx).edit().remove(KEY).apply();
    }

    /** Sets the next MAX_SET stored alarms (the list is sorted, earliest first). Safe to repeat. */
    static void scheduleStored(Context ctx) {
        long now = System.currentTimeMillis();
        JSONArray list = stored(ctx);
        int count = 0;
        for (int i = 0; i < list.length() && count < MAX_SET; i++) {
            JSONObject a = list.optJSONObject(i);
            if (a == null || a.optLong("at") <= now) continue;
            count++;
            set(ctx, a.optInt("id"), a.optLong("at"), a.optString("title"), a.optString("body"));
        }
        if (count > 0) setRearm(ctx, now + REARM_MS);
    }

    /** The user switched all alarms off: also end one that is ringing or snoozed. */
    static void switchOff(Context ctx) {
        cancelAll(ctx);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(fireIntent(ctx, SNOOZE_ID, "", ""));
        AlarmFallback.cancel(ctx);
        ctx.stopService(new Intent(ctx, AlarmService.class));
    }

    /**
     * Android removes exact alarms without telling the app when the user withdraws the permission.
     * This inexact wake-up is not removed, and sets them again the way that is then allowed.
     */
    private static void setRearm(Context ctx, long at) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, rearmIntent(ctx));
    }

    private static PendingIntent rearmIntent(Context ctx) {
        return PendingIntent.getBroadcast(ctx, REARM_ID, new Intent(ctx, AlarmReceiver.class).setAction(ACTION_REARM),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void set(Context ctx, int id, long at, String title, String body) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent fire = fireIntent(ctx, id, title, body);
        try {
            if (canScheduleExact(ctx)) {
                PendingIntent show = PendingIntent.getActivity(ctx, 0, new Intent(ctx, MainActivity.class),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, show), fire);
            } else {
                // No permission to be exact: better late than never.
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, fire);
            }
        } catch (SecurityException ignored) {
            // Permission revoked between the check and the call; the app sets them again when opened.
        }
    }

    private static PendingIntent fireIntent(Context ctx, int id, String title, String body) {
        Intent i = baseIntent(ctx, id)
            .putExtra("title", title)
            .putExtra("body", body);
        return PendingIntent.getBroadcast(ctx, id, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** What identifies an alarm to the system (extras do not count). */
    private static Intent baseIntent(Context ctx, int id) {
        return new Intent(ctx, AlarmReceiver.class).setAction(ACTION_FIRE).setData(Uri.parse("salah-alarm://" + id));
    }

    private static JSONArray stored(Context ctx) {
        try {
            return new JSONArray(prefs(ctx).getString(KEY, "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
