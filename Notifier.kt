package ir.barbari.quote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

object Notifier {
    const val CH_ALARM = "bq_alarm_v2"
    const val CH_INFO = "bq_info_v1"
    const val CH_SERVICE = "bq_service_v1"

    fun ensureChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        nm.deleteNotificationChannel("bq_alarm_v1")

        // صدا و لرزش را خودِ AlarmPlayer پخش می‌کند (تا صدای دلخواه انتخاب‌شده کار کند)
        val alarm = NotificationChannel(CH_ALARM, "درخواست جدید (آلارم)", NotificationManager.IMPORTANCE_HIGH)
        alarm.description = "هنگام ورود درخواست جدید باربری، آلارم و لرزش"
        alarm.setSound(null, null)
        alarm.enableVibration(false)
        alarm.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        alarm.setBypassDnd(true)
        nm.createNotificationChannel(alarm)

        val info = NotificationChannel(CH_INFO, "اعلان‌ها", NotificationManager.IMPORTANCE_HIGH)
        info.enableVibration(true)
        info.vibrationPattern = longArrayOf(0, 400, 200, 400)
        nm.createNotificationChannel(info)

        val svc = NotificationChannel(CH_SERVICE, "وضعیت اپ", NotificationManager.IMPORTANCE_LOW)
        svc.setShowBadge(false)
        nm.createNotificationChannel(svc)
    }

    private fun openApp(c: Context, code: Int): PendingIntent {
        val i = Intent(c, MainActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun money(v: Int): String = NumberFormat.getIntegerInstance(Locale("fa")).format(v.toLong())

    private fun details(e: JSONObject): String {
        val sb = StringBuilder()
        val veh = e.optString("vehicle")
        val desc = e.optString("desc")
        val phone = e.optString("phone")
        if (veh.isNotEmpty()) sb.append("وسیله: ").append(veh).append('\n')
        if (desc.isNotEmpty()) sb.append("توضیحات: ").append(desc.take(200)).append('\n')
        if (phone.isNotEmpty()) sb.append("شماره: ").append(phone)
        return sb.toString().trim()
    }

    /** درخواست جدید برای مدیر: اعلان آلارمی + تمام‌صفحه روی قفل */
    fun showNewRequest(c: Context, e: JSONObject) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        val id = e.optInt("id")
        val route = e.optString("origin") + " ← " + e.optString("dest")
        val det = details(e)

        val full = Intent(c, AlarmActivity::class.java)
        full.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        full.putExtra("route", route)
        full.putExtra("details", det)
        val fullPi = PendingIntent.getActivity(
            c, 100000 + id, full, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val n = Notification.Builder(c, CH_ALARM)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("🚚 درخواست جدید باربری")
            .setContentText(route)
            .setStyle(Notification.BigTextStyle().bigText(route + "\n" + det))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openApp(c, id))
            .setFullScreenIntent(fullPi, true)
            .setWhen(System.currentTimeMillis())
            .build()
        nm.notify(id, n)
    }

    fun showConfirmed(c: Context, e: JSONObject) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        val id = e.optInt("id")
        val text = e.optString("origin") + " ← " + e.optString("dest") + " | " + money(e.optInt("price")) + " تومان"
        val n = Notification.Builder(c, CH_INFO)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("✅ مشتری قیمت را تایید کرد")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text + "\n" + details(e)))
            .setAutoCancel(true)
            .setContentIntent(openApp(c, 500000 + id))
            .build()
        nm.notify(500000 + id, n)
    }

    /** برای مشتری: قیمت اعلام شد */
    fun showPrice(c: Context, d: JSONObject) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        val text = money(d.optInt("price")) + " تومان. برای مشاهده و تایید وارد اپ شوید."
        val n = Notification.Builder(c, CH_INFO)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("✅ قیمت باربری شما اعلام شد")
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openApp(c, 900000))
            .build()
        nm.notify(900000, n)
    }
}

/** زنگ و لرزش تکرارشونده (تا ۶۰ ثانیه یا تا قطع دستی) */
object AlarmPlayer {
    private var mp: MediaPlayer? = null
    private var wl: PowerManager.WakeLock? = null
    private var vib: Vibrator? = null
    private val h = Handler(Looper.getMainLooper())
    private val stopper = Runnable { stop() }

    @Synchronized
    fun start(c: Context) {
        val app = c.applicationContext
        stopInternal()
        try {
            val pm = app.getSystemService(PowerManager::class.java)
            val lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bq:alarm")
            lock.acquire(70000L)
            wl = lock
        } catch (e: Exception) {
        }
        try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val defaultUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val custom = Store.alarmUri(app)
            var player: MediaPlayer? = null
            if (custom.isNotEmpty()) {
                try {
                    val p = MediaPlayer()
                    p.setAudioAttributes(attrs)
                    p.setDataSource(app, android.net.Uri.parse(custom))
                    p.isLooping = true
                    p.prepare()
                    player = p
                } catch (e: Exception) {
                    player = null // فایل پاک شده یا در دسترس نیست: صدای پیش‌فرض
                }
            }
            if (player == null) {
                val p = MediaPlayer()
                p.setAudioAttributes(attrs)
                p.setDataSource(app, defaultUri)
                p.isLooping = true
                p.prepare()
                player = p
            }
            player.start()
            mp = player
        } catch (e: Exception) {
        }
        try {
            val v = app.getSystemService(Vibrator::class.java)
            v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 400, 700, 400), 0))
            vib = v
        } catch (e: Exception) {
        }
        h.removeCallbacks(stopper)
        h.postDelayed(stopper, 60000L)
    }

    @Synchronized
    fun stop() {
        h.removeCallbacks(stopper)
        stopInternal()
    }

    private fun stopInternal() {
        try {
            mp?.stop()
        } catch (e: Exception) {
        }
        try {
            mp?.release()
        } catch (e: Exception) {
        }
        mp = null
        try {
            vib?.cancel()
        } catch (e: Exception) {
        }
        vib = null
        try {
            if (wl?.isHeld == true) wl?.release()
        } catch (e: Exception) {
        }
        wl = null
    }
}
