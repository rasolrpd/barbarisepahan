package ir.barbari.quote

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import org.json.JSONArray

/**
 * سرویس پیش‌زمینه:
 *  - حالت مدیر: هر چند ثانیه درخواست‌های جدید را می‌پرسد و زنگ/لرزش می‌زند.
 *  - حالت مشتری: تا اعلام قیمت (حداکثر ۴۵ دقیقه) منتظر می‌ماند و اعلان می‌دهد.
 */
class PollService : Service() {

    @Volatile
    private var running = false
    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifier.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startFg()
        if (!running) {
            running = true
            val t = Thread { loop() }
            t.isDaemon = true
            worker = t
            t.start()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        worker?.interrupt()
        super.onDestroy()
    }

    private fun startFg() {
        val admin = Store.adminToken(this).isNotEmpty()
        val i = Intent(this, MainActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(this, Notifier.CH_SERVICE)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(if (admin) "دریافت درخواست‌های باربری فعال است" else "در انتظار قیمت شما")
            .setContentText(
                if (admin) "با ورود درخواست جدید، آلارم به صدا درمی‌آید"
                else "به‌محض اعلام قیمت به شما خبر می‌دهیم"
            )
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 1, n, type)
    }

    private fun loop() {
        while (running) {
            try {
                val admin = Store.adminToken(this).isNotEmpty()
                if (admin) {
                    pollAdmin()
                } else if (!pollCustomer()) {
                    break
                }
            } catch (e: Exception) {
                // خطای شبکه: دور بعد دوباره تلاش می‌شود
            }
            var waited = 0
            while (running && waited < INTERVAL_MS) {
                try {
                    Thread.sleep(500)
                } catch (e: InterruptedException) {
                    return
                }
                waited += 500
            }
        }
        stopSelfSafe()
    }

    private fun stopSelfSafe() {
        running = false
        Handler(Looper.getMainLooper()).post {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun pollAdmin() {
        val token = Store.adminToken(this)
        val since = Store.lastTs(this)
        if (since <= 0L) {
            val r = Api.get("/admin/events", token, mapOf("since" to "0"))
            Store.setLastTs(this, r.optLong("now"))
            return
        }
        val r = Api.get("/admin/events", token, mapOf("since" to since.toString()))
        val events = r.optJSONArray("events") ?: JSONArray()
        val seen = Store.seen(this)
        var ring = false
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            val key = e.optString("type") + ":" + e.optInt("id")
            if (seen.contains(key)) continue
            Store.addSeen(this, key)
            if (e.optString("type") == "new") {
                Notifier.showNewRequest(this, e)
                ring = true
            } else {
                Notifier.showConfirmed(this, e)
            }
        }
        if (ring) AlarmPlayer.start(this)
        Store.setLastTs(this, r.optLong("now"))
    }

    /** true یعنی ادامه بده؛ false یعنی کار تمام شد */
    private fun pollCustomer(): Boolean {
        val id = Store.reqId(this)
        if (id <= 0 || Store.reqNotified(this)) return false
        if (System.currentTimeMillis() - Store.reqTs(this) > 45 * 60 * 1000L) return false

        val r = Api.get("/request/status", null, mapOf("id" to id.toString(), "token" to Store.reqToken(this)))
        if (!r.optBoolean("success")) {
            val gone = r.optJSONObject("data")?.optBoolean("gone") == true
            if (gone) {
                Store.clearReq(this)
                return false
            }
            return true
        }
        val d = r.getJSONObject("data")
        if (d.optString("status") == "priced") {
            Store.setReqNotified(this)
            if (!AppState.visible) Notifier.showPrice(this, d)
            return false
        }
        return true
    }

    companion object {
        private const val INTERVAL_MS = 8000

        /** اگر مدیر وارد شده یا مشتری درخواستی در انتظار دارد، سرویس را روشن می‌کند؛ وگرنه خاموش. */
        fun sync(c: Context) {
            val need = Store.adminToken(c).isNotEmpty() || Store.reqId(c) > 0
            val i = Intent(c, PollService::class.java)
            if (need) {
                try {
                    c.startForegroundService(i)
                } catch (e: Exception) {
                }
            } else {
                c.stopService(i)
            }
        }
    }
}
