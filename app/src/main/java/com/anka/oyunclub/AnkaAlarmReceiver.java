package com.anka.oyunclub;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

public class AnkaAlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent i) {
        schedule(ctx); // zinciri devam ettir
        try {
            JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) {
                js.schedule(new JobInfo.Builder(1003, new ComponentName(ctx, AnkaNotifyJob.class))
                    .setOverrideDeadline(1000)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build());
            }
        } catch (Throwable t) {
            Log.e("ANKA", "alarm->job hatasi", t);
        }
    }

    static void schedule(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            PendingIntent pi = PendingIntent.getBroadcast(ctx, 77,
                new Intent(ctx, AnkaAlarmReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
            long at = System.currentTimeMillis() + 10 * 60 * 1000L;

            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                // Tam alarm izni yoksa yine de çalışan (az hassas) alarm kur
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else if (Build.VERSION.SDK_INT >= 23) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (Throwable t) {
            Log.e("ANKA", "alarm kurulamadi", t);
            // Son çare: izinsiz çalışan alarm
            try {
                AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
                PendingIntent pi = PendingIntent.getBroadcast(ctx, 77,
                    new Intent(ctx, AnkaAlarmReceiver.class),
                    PendingIntent.FLAG_UPDATE_CURRENT
                        | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
                long at = System.currentTimeMillis() + 10 * 60 * 1000L;
                if (am != null) {
                    if (Build.VERSION.SDK_INT >= 23) {
                        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                    } else {
                        am.set(AlarmManager.RTC_WAKEUP, at, pi);
                    }
                }
            } catch (Throwable t2) {
                Log.e("ANKA", "yedek alarm da kurulamadi", t2);
            }
        }
    }
}
