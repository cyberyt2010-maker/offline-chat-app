package com.abdr.offlinechat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

// حالة الواجهة: هل التطبيق في المقدمة؟
object AppState {
    @Volatile var foreground: Boolean = false
}

// خدمة أمامية مؤقتة فقط: تظهر أثناء تحميل نموذج أو توليد رد، وتختفي بعدهما.
// لا إشعار ثابت دائم.
class KeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                if (activeTasks <= 0) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
            else -> {
                val title = intent?.getStringExtra("title") ?: "PocketMind"
                val text = intent?.getStringExtra("text") ?: ""
                val progress = intent?.getIntExtra("progress", -1) ?: -1
                val notif = buildNotif(title, text, progress)
                if (Build.VERSION.SDK_INT >= 34) {
                    ServiceCompat.startForeground(
                        this, NOTIF_ID, notif,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                } else {
                    startForeground(NOTIF_ID, notif)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun buildNotif(title: String, text: String, progress: Int): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_WORK, "التحميل والتوليد", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = NotificationCompat.Builder(this, CHANNEL_WORK)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
        if (progress in 0..100) b.setProgress(100, progress, false)
        else if (progress == -2) b.setProgress(0, 0, true)
        return b.build()
    }

    companion object {
        const val NOTIF_ID = 1
        const val CHANNEL_WORK = "work"
        const val CHANNEL_REPLIES = "replies"
        private const val ACTION_STOP = "com.abdr.offlinechat.STOP_WORK"

        @Volatile private var activeTasks = 0

        // ابدأ مهمة (تحميل/توليد): يظهر الإشعار المؤقت
        fun begin(context: Context, title: String, text: String, progress: Int = -2) {
            synchronized(this) { activeTasks++ }
            send(context, title, text, progress)
        }

        // حدّث نص/تقدم الإشعار أثناء المهمة
        fun update(context: Context, title: String, text: String, progress: Int) {
            if (activeTasks <= 0) return
            send(context, title, text, progress)
        }

        // انتهت مهمة: إذا ما بقات حتى مهمة، يختفي الإشعار والخدمة
        fun end(context: Context) {
            val left = synchronized(this) {
                if (activeTasks > 0) activeTasks--
                activeTasks
            }
            if (left <= 0) {
                try {
                    context.startService(
                        Intent(context, KeepAliveService::class.java).setAction(ACTION_STOP)
                    )
                } catch (_: Throwable) {
                    try { context.stopService(Intent(context, KeepAliveService::class.java)) }
                    catch (_: Throwable) {}
                }
            }
        }

        private fun send(context: Context, title: String, text: String, progress: Int) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, KeepAliveService::class.java)
                        .putExtra("title", title)
                        .putExtra("text", text)
                        .putExtra("progress", progress)
                )
            } catch (_: Throwable) {}
        }

        // إشعار رد اكتمل والتطبيق في الخلفية: الاسم + بداية الرد، الضغط يفتح المحادثة
        fun notifyReply(context: Context, assistantName: String, reply: String, chatId: Long) {
            try {
                val nm = context.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_REPLIES, "ردود المساعد",
                        NotificationManager.IMPORTANCE_DEFAULT
                    )
                )
                val open = PendingIntent.getActivity(
                    context, chatId.toInt(),
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra("open_chat_id", chatId),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                val preview = reply.replace("\n", " ").take(160)
                val notif = NotificationCompat.Builder(context, CHANNEL_REPLIES)
                    .setSmallIcon(android.R.drawable.stat_notify_chat)
                    .setContentTitle(assistantName)
                    .setContentText(preview)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build()
                nm.notify(1000 + (chatId % 100000).toInt(), notif)
            } catch (_: Throwable) {}
        }

        // إشعار اكتمال تحميل نموذج
        fun notifyDownloadDone(context: Context, modelName: String) {
            try {
                val nm = context.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_REPLIES, "ردود المساعد",
                        NotificationManager.IMPORTANCE_DEFAULT
                    )
                )
                val open = PendingIntent.getActivity(
                    context, 7,
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                val notif = NotificationCompat.Builder(context, CHANNEL_REPLIES)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("PocketMind")
                    .setContentText("كمل تحميل $modelName، تقدر تكلمو درك بلا إنترنت")
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build()
                nm.notify(999, notif)
            } catch (_: Throwable) {}
        }
    }
}
