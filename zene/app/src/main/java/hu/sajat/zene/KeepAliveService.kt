package hu.sajat.zene

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager

/** Előtér-szolgáltatás: életben tartja az appot és a CPU-t, amíg a TikTok-hang szól kikapcsolt képernyővel. */
class KeepAliveService : Service() {
    private var lock: PowerManager.WakeLock? = null
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("zene", "Lejátszás", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "zene").setContentTitle("Zene – lejátszás folyamatban")
            .setSmallIcon(android.R.drawable.ic_media_play).setContentIntent(open).build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        if (lock == null) lock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zene:play").apply { acquire() }
        return START_STICKY
    }

    override fun onDestroy() { lock?.release(); lock = null }
}
