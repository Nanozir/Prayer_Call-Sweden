package se.salahkalender.app;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.content.SharedPreferences;
import android.app.NotificationManager;
import androidx.core.app.NotificationManagerCompat;
import org.json.JSONArray;
import org.json.JSONObject;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Small native helpers the web part cannot do itself: reads status, opens system settings
 * screens, updates the widget and sets the prayer alarm clocks (see AlarmScheduler).
 */
@CapacitorPlugin(name = "SalahNative")
public class SalahNativePlugin extends Plugin {

    /** Whether the system may pause the app to save battery (can delay notifications). */
    @PluginMethod
    public void batteryStatus(PluginCall call) {
        Context ctx = getContext();
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        JSObject ret = new JSObject();
        ret.put("unrestricted", pm != null && pm.isIgnoringBatteryOptimizations(ctx.getPackageName()));
        ret.put("manufacturer", Build.MANUFACTURER);
        call.resolve(ret);
    }

    /** Opens the battery optimisation list where the user can set the app to "unrestricted". */
    @PluginMethod
    public void openBatterySettings(PluginCall call) {
        startSettings(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), call);
    }

    /** Opens this app's notification settings. */
    @PluginMethod
    public void openNotificationSettings(PluginCall call) {
        Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, getContext().getPackageName());
        startSettings(intent, call);
    }

    /** Stores the coming prayer times for the home-screen widget and redraws it. */
    @PluginMethod
    public void updateWidget(PluginCall call) {
        JSArray prayers = call.getArray("prayers", new JSArray());
        SharedPreferences prefs = getContext().getSharedPreferences(NextPrayerWidget.PREFS, Context.MODE_PRIVATE);
        prefs.edit().putString(NextPrayerWidget.KEY, prayers.toString()).apply();
        NextPrayerWidget.refresh(getContext());
        call.resolve();
    }

    /** Replaces all prayer alarm clocks: alarms = [{ id, at (epoch ms), title, body }]. */
    @PluginMethod
    public void setAlarms(PluginCall call) {
        JSArray alarms = call.getArray("alarms", new JSArray());
        JSONArray clean = new JSONArray();
        for (int i = 0; i < alarms.length(); i++) {
            JSONObject a = alarms.optJSONObject(i);
            if (a == null || a.optLong("at") <= 0) continue;
            clean.put(a);
        }
        AlarmScheduler.replaceAll(getContext(), clean);
        call.resolve();
    }

    @PluginMethod
    public void cancelAlarms(PluginCall call) {
        AlarmScheduler.switchOff(getContext());
        call.resolve();
    }

    /** Whether alarms may be exact, shown over the lock screen and shown as notifications at all. */
    @PluginMethod
    public void alarmStatus(PluginCall call) {
        Context ctx = getContext();
        boolean fullScreen = true;
        if (Build.VERSION.SDK_INT >= 34) {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            fullScreen = nm != null && nm.canUseFullScreenIntent();
        }
        JSObject ret = new JSObject();
        ret.put("canScheduleExact", AlarmScheduler.canScheduleExact(ctx));
        ret.put("canFullScreen", fullScreen);
        ret.put("canNotify", NotificationManagerCompat.from(ctx).areNotificationsEnabled());
        call.resolve(ret);
    }

    /** which: 'exact' (Alarms & reminders) or 'fullscreen' (full-screen notifications). */
    @PluginMethod
    public void openAlarmSettings(PluginCall call) {
        Uri pkg = Uri.fromParts("package", getContext().getPackageName(), null);
        Intent intent;
        if ("fullscreen".equals(call.getString("which")) && Build.VERSION.SDK_INT >= 34) {
            intent = new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg);
        } else if ("exact".equals(call.getString("which")) && Build.VERSION.SDK_INT >= 31) {
            intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg);
        } else {
            intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg);
        }
        startSettings(intent, call);
    }

    private void startSettings(Intent intent, PluginCall call) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
        } catch (Exception e) {
            // Fallback: the app's own details page always exists.
            Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", getContext().getPackageName(), null));
            details.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(details);
        }
        call.resolve();
    }
}
