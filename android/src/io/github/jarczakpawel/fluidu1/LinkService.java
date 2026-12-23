package io.github.jarczakpawel.fluidu1;

import android.annotation.TargetApi;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

public final class LinkService extends Service {
    static void set(Context context, boolean on) {
        Intent intent = new Intent(context, LinkService.class);
        if (!on) {
            context.stopService(intent);
        } else if (Build.VERSION.SDK_INT >= 26) {
            startForeground(context, intent);
        } else {
            context.startService(intent);
        }
    }

    @TargetApi(26)
    private static void startForeground(Context context, Intent intent) {
        context.startForegroundService(intent);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent tap = PendingIntent.getActivity(this, 0, open, Build.VERSION.SDK_INT >= 23 ? 0x04000000 : 0);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26 ? channel() : new Notification.Builder(this);
        builder.setSmallIcon(R.drawable.status).setContentTitle(getString(R.string.app_name))
                .setContentText(Words.text(this, R.string.connected)).setContentIntent(tap).setOngoing(true);
        startForeground(1, builder.getNotification());
        return START_NOT_STICKY;
    }

    @TargetApi(26)
    private Notification.Builder channel() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        manager.createNotificationChannel(new NotificationChannel("link", getString(R.string.app_name),
                NotificationManager.IMPORTANCE_LOW));
        return new Notification.Builder(this, "link");
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
