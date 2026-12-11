package ir.barbari.quote

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/** صفحه آلارم روی صفحه قفل */
class AlarmActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val col = Ui.column(this, 24)
        col.layoutDirection = View.LAYOUT_DIRECTION_RTL
        col.gravity = Gravity.CENTER_VERTICAL
        col.addv(Ui.text(this, "🚚", 64f, false, Ui.DEEP, true))
        col.addv(Ui.text(this, "درخواست جدید باربری", 24f, true, Ui.DEEP, true), 8, 8)
        col.addv(Ui.text(this, intent.getStringExtra("route") ?: "", 20f, true, Ui.BROWN, true), 0, 8)
        col.addv(Ui.text(this, intent.getStringExtra("details") ?: "", 15f, false, Ui.MUTED, true), 0, 24)

        col.addv(Ui.button(this, "قطع صدا") { AlarmPlayer.stop() }, 0, 10)
        col.addv(Ui.button(this, "باز کردن و قیمت‌گذاری", false) {
            AlarmPlayer.stop()
            val i = Intent(this, MainActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            startActivity(i)
            finish()
        })
        setContentView(Ui.page(this, col))
    }
}
