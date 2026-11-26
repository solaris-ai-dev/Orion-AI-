package com.localagent
import android.app.*
import android.content.Intent
import android.os.IBinder

class AgentService : Service() {
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("agent", "Agent", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "agent").setContentTitle("Agent en cours").setSmallIcon(android.R.drawable.ic_popup_sync).setOngoing(true).build()
        startForeground(1, n)
        return START_NOT_STICKY
    }
    override fun onBind(i: Intent?): IBinder? = null
}
