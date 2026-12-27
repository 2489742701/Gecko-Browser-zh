package com.example.geckobrowser;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.core.app.NotificationCompat;

/** Keeps the browser alive while another app plays a video through {@link VideoProxy}. */
public class VideoProxyService extends Service {
    private static final int NOTIFICATION_ID = 1050;
    private static final String CHANNEL = "video_proxy";
    private static final String ACTION_STOP = "com.example.geckobrowser.STOP_VIDEO_PROXY";
    private static final long IDLE_STOP_MS = 10 * 60 * 1000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable idleCheck = new Runnable() {
        @Override
        public void run() {
            if (VideoProxy.idleMs() > IDLE_STOP_MS) {
                stopForeground(true);
                stopSelf();
            } else {
                handler.postDelayed(this, 60 * 1000L);
            }
        }
    };

    static void start(Context context) {
        Intent intent = new Intent(context, VideoProxyService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                    getString(R.string.video_proxy_channel), NotificationManager.IMPORTANCE_LOW));
        }
        int immutable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                ? PendingIntent.FLAG_IMMUTABLE : 0;
        Notification notification = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(getString(R.string.video_proxy_title))
                .setContentText(getString(R.string.video_proxy_text))
                .setOngoing(true)
                .setContentIntent(PendingIntent.getService(this, 0,
                        new Intent(this, VideoProxyService.class).setAction(ACTION_STOP), immutable))
                .build();
        startForeground(NOTIFICATION_ID, notification);
        handler.removeCallbacks(idleCheck);
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            stopForeground(true);
            stopSelf();
        } else {
            handler.postDelayed(idleCheck, 60 * 1000L);
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(idleCheck);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
