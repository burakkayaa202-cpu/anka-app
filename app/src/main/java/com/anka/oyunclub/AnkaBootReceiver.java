package com.anka.oyunclub;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class AnkaBootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent i) {
        try {
            AnkaNotifyJob.schedule(ctx);
        } catch (Throwable t) {
            Log.e("ANKA", "boot hatasi", t);
        }
    }
}
