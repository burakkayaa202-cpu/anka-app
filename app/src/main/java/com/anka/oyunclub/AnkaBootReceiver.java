package com.anka.oyunclub;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class AnkaBootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent i) {
        try {
            AnkaAlarmReceiver.schedule(ctx);
            JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null && js.getPendingJob(1001) == null) {
                js.schedule(new JobInfo.Builder(1001, new ComponentName(ctx, AnkaNotifyJob.class))
                    .setPeriodic(15 * 60 * 1000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build());
            }
        } catch (Throwable t) {
            Log.e("ANKA", "boot hatasi", t);
        }
    }
}
