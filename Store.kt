package ir.barbari.quote

import android.content.Context

/** ذخیره‌سازی ساده تنظیمات و وضعیت درخواست مشتری */
object Store {
    private fun sp(c: Context) = c.getSharedPreferences("bq", Context.MODE_PRIVATE)

    fun adminToken(c: Context): String = sp(c).getString("admin_token", "") ?: ""
    fun setAdminToken(c: Context, v: String) {
        sp(c).edit().putString("admin_token", v).apply()
    }

    fun lastTs(c: Context): Long = sp(c).getLong("last_ts", 0L)
    fun setLastTs(c: Context, v: Long) {
        sp(c).edit().putLong("last_ts", v).apply()
    }

    fun seen(c: Context): Set<String> = sp(c).getStringSet("seen", emptySet()) ?: emptySet()
    fun addSeen(c: Context, key: String) {
        val cur = HashSet<String>(seen(c))
        if (cur.size > 400) cur.clear()
        cur.add(key)
        sp(c).edit().putStringSet("seen", cur).apply()
    }

    /** آدرس صدای دلخواه آلارم (خالی = صدای پیش‌فرض آلارم گوشی) */
    fun alarmUri(c: Context): String = sp(c).getString("alarm_uri", "") ?: ""
    fun setAlarmUri(c: Context, v: String) {
        sp(c).edit().putString("alarm_uri", v).apply()
    }

    fun reqId(c: Context): Int = sp(c).getInt("req_id", 0)
    fun reqToken(c: Context): String = sp(c).getString("req_token", "") ?: ""
    fun reqTs(c: Context): Long = sp(c).getLong("req_ts", 0L)
    fun reqNotified(c: Context): Boolean = sp(c).getBoolean("req_notified", false)

    fun saveReq(c: Context, id: Int, token: String) {
        sp(c).edit()
            .putInt("req_id", id)
            .putString("req_token", token)
            .putLong("req_ts", System.currentTimeMillis())
            .putBoolean("req_notified", false)
            .apply()
    }

    fun setReqNotified(c: Context) {
        sp(c).edit().putBoolean("req_notified", true).apply()
    }

    fun clearReq(c: Context) {
        sp(c).edit()
            .remove("req_id")
            .remove("req_token")
            .remove("req_ts")
            .remove("req_notified")
            .apply()
    }
}

/** آیا صفحه اپ الان جلوی چشم کاربر است؟ */
object AppState {
    @Volatile
    var visible: Boolean = false
}
