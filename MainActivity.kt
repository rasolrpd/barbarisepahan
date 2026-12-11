package ir.barbari.quote

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {

    private val h = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private var config: JSONObject? = null
    private var screen = ""

    private var timerRunnable: Runnable? = null
    private var pollRunnable: Runnable? = null
    private var tipRunnable: Runnable? = null
    private var adminRefresh: Runnable? = null

    private var elapsed = 0
    private var late = false

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this)
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL
        root.setBackgroundColor(Ui.BG)
        setContentView(root)
        window.statusBarColor = Ui.BROWN

        Notifier.ensureChannels(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 11)
        }
        route()
    }

    override fun onStart() {
        super.onStart()
        AppState.visible = true
        AlarmPlayer.stop()
    }

    override fun onStop() {
        super.onStop()
        AppState.visible = false
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        AlarmPlayer.stop()
        if (Store.adminToken(this).isNotEmpty()) showAdmin()
    }

    override fun onDestroy() {
        stopTimers()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- helpers

    private fun bg(block: () -> Unit) {
        Thread {
            try {
                block()
            } catch (e: Exception) {
            }
        }.start()
    }

    private fun ui(block: () -> Unit) {
        runOnUiThread {
            if (!isDestroyed && !isFinishing) block()
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun stopTimers() {
        timerRunnable?.let { h.removeCallbacks(it) }
        pollRunnable?.let { h.removeCallbacks(it) }
        tipRunnable?.let { h.removeCallbacks(it) }
        adminRefresh?.let { h.removeCallbacks(it) }
        timerRunnable = null
        pollRunnable = null
        tipRunnable = null
        adminRefresh = null
    }

    private fun setScreen(content: View) {
        root.removeAllViews()
        root.addView(
            Ui.page(this, content),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
    }

    private fun toEn(s: String): String {
        val sb = StringBuilder()
        for (ch in s) {
            when (ch) {
                in '۰'..'۹' -> sb.append('0' + (ch - '۰'))
                in '٠'..'٩' -> sb.append('0' + (ch - '٠'))
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun dial(phone: String) {
        try {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
        } catch (e: Exception) {
        }
    }

    private fun showErr(tv: TextView, msg: String) {
        tv.text = msg
        tv.visibility = View.VISIBLE
    }

    private fun route() {
        stopTimers()
        when {
            Store.adminToken(this).isNotEmpty() -> {
                PollService.sync(this)
                showAdmin()
            }
            Store.reqId(this) > 0 -> {
                PollService.sync(this)
                showWaiting(0)
            }
            else -> showCustomerForm()
        }
    }

    private fun showLoading() {
        val col = Ui.column(this)
        col.gravity = Gravity.CENTER
        col.addv(Ui.text(this, "در حال بارگذاری...", 16f, false, Ui.MUTED, true))
        setScreen(col)
    }

    private fun loadConfig(fallbackEmpty: Boolean, after: () -> Unit) {
        bg {
            try {
                val j = Api.get("/config")
                ui {
                    config = j
                    after()
                }
            } catch (e: Exception) {
                ui {
                    if (fallbackEmpty) {
                        config = JSONObject()
                        after()
                    } else {
                        showConfigError(e.message ?: "")
                    }
                }
            }
        }
    }

    private fun showConfigError(msg: String) {
        val col = Ui.column(this)
        col.gravity = Gravity.CENTER
        col.addv(Ui.text(this, "ارتباط با سرور برقرار نشد", 18f, true, Ui.RED, true), 0, 6)
        col.addv(Ui.text(this, msg, 12f, false, Ui.MUTED, true), 0, 16)
        col.addv(Ui.button(this, "تلاش دوباره") { showCustomerForm() }, 0, 12)
        col.addv(adminLink(), 8, 0)
        setScreen(col)
    }

    private fun adminLink(): TextView {
        val t = Ui.text(this, "ورود مدیر", 13f, false, Ui.MUTED, true)
        t.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14))
        t.setOnClickListener { showAdminLogin() }
        return t
    }

    // ---------------------------------------------------------------- customer: form

    private fun showCustomerForm() {
        stopTimers()
        screen = "form"
        val cfg = config
        if (cfg == null) {
            showLoading()
            loadConfig(false) { showCustomerForm() }
            return
        }

        val col = Ui.column(this)
        col.addv(Ui.text(this, "رزرو آنلاین باربری", 24f, true, Ui.DEEP, true))
        col.addv(
            Ui.text(this, "مبدا و مقصد را وارد کنید تا در کوتاه‌ترین زمان قیمت را برای شما اعلام کنیم.", 13f, false, Ui.MUTED, true),
            4, 16
        )

        val etO = Ui.input(this, "مبدا (مثلاً: تهران)")
        val etD = Ui.input(this, "مقصد (مثلاً: اصفهان)")
        col.addv(etO, 0, 10)
        col.addv(etD, 0, 10)

        val vehicles = cfg.optJSONArray("vehicles") ?: JSONArray()
        val spinner: Spinner? = if (vehicles.length() > 0) Spinner(this) else null
        if (spinner != null) {
            val items = ArrayList<String>()
            items.add("وسیله مورد نیاز را انتخاب کنید")
            for (i in 0 until vehicles.length()) items.add(vehicles.getString(i))
            spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, items)
            spinner.background = Ui.rounded(this, Color.WHITE, Ui.LINE, 14, 1)
            spinner.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8))
            col.addv(spinner, 0, 10)
        }

        val phoneMode = cfg.optString("phone_mode", "optional")
        val etP: EditText? = if (phoneMode != "off") {
            Ui.input(
                this,
                if (phoneMode == "required") "شماره موبایل" else "شماره موبایل (اختیاری)",
                1,
                InputType.TYPE_CLASS_PHONE
            )
        } else null
        if (etP != null) col.addv(etP, 0, 10)

        val etDesc = Ui.input(this, "توضیحات بار (نوع بار، تعداد اقلام، طبقه و آسانسور...)", 3)
        col.addv(etDesc, 0, 10)

        val err = Ui.text(this, "", 13f, false, Ui.RED)
        err.visibility = View.GONE
        col.addv(err, 0, 10)

        val btn = Ui.button(this, "ثبت درخواست و دریافت قیمت") {}
        btn.setOnClickListener {
            err.visibility = View.GONE
            val o = etO.text.toString().trim()
            val d = etD.text.toString().trim()
            val veh = if (spinner != null && spinner.selectedItemPosition > 0) spinner.selectedItem.toString() else ""
            val ph = toEn((etP?.text?.toString() ?: "").trim())

            if (o.length < 2 || d.length < 2) {
                showErr(err, "لطفاً مبدا و مقصد را وارد کنید.")
                return@setOnClickListener
            }
            if (spinner != null && veh.isEmpty()) {
                showErr(err, "لطفاً وسیله نقلیه را انتخاب کنید.")
                return@setOnClickListener
            }
            if (phoneMode == "required" && ph.isEmpty()) {
                showErr(err, "شماره موبایل را وارد کنید.")
                return@setOnClickListener
            }

            btn.isEnabled = false
            btn.text = "در حال ارسال..."
            val desc = etDesc.text.toString().trim()
            bg {
                try {
                    val r = Api.post(
                        "/request",
                        mapOf("origin" to o, "dest" to d, "desc" to desc, "phone" to ph, "vehicle" to veh, "website" to "")
                    )
                    if (r.optBoolean("success")) {
                        val data = r.getJSONObject("data")
                        Store.saveReq(this, data.getInt("id"), data.getString("token"))
                        ui {
                            PollService.sync(this)
                            showWaiting(0)
                        }
                    } else {
                        val m = r.optJSONObject("data")?.optString("message") ?: "خطایی رخ داد."
                        ui {
                            btn.isEnabled = true
                            btn.text = "ثبت درخواست و دریافت قیمت"
                            showErr(err, m)
                        }
                    }
                } catch (e: Exception) {
                    ui {
                        btn.isEnabled = true
                        btn.text = "ثبت درخواست و دریافت قیمت"
                        showErr(err, "ارتباط با سرور برقرار نشد. دوباره تلاش کنید.")
                    }
                }
            }
        }
        col.addv(btn, 0, 10)

        val cp = cfg.optString("contact_phone")
        if (cp.isNotEmpty()) {
            col.addv(Ui.button(this, "تماس با ما: $cp", false) { dial(cp) }, 0, 6)
        }
        col.addv(adminLink(), 10, 0)
        setScreen(col)
    }

    // ---------------------------------------------------------------- customer: waiting

    private fun showWaiting(startElapsed: Int) {
        val cfg = config
        if (cfg == null) {
            showLoading()
            loadConfig(true) { showWaiting(startElapsed) }
            return
        }
        stopTimers()
        screen = "wait"
        elapsed = startElapsed
        late = false
        val maxWait = cfg.optInt("max_wait", 5) * 60
        val tips = cfg.optJSONArray("tips") ?: JSONArray()
        val cp = cfg.optString("contact_phone")

        val col = Ui.column(this)
        col.gravity = Gravity.CENTER_VERTICAL
        col.addv(Ui.text(this, "🚚", 56f, false, Ui.DEEP, true))
        col.addv(Ui.text(this, "کارشناس ما در حال بررسی و قیمت‌گذاری است", 20f, true, Ui.DEEP, true), 8, 0)
        col.addv(Ui.text(this, "قیمت استعلام شما همین‌جا نمایش داده خواهد شد", 12f, false, Ui.MUTED, true), 2, 8)
        val route = Ui.text(this, "", 13f, false, Ui.MUTED, true)
        col.addv(route, 0, 8)

        val timer = Ui.text(this, "00:00", 40f, true, Ui.BROWN, true)
        col.addv(timer, 0, 12)

        val lateBox = Ui.card(this)
        lateBox.addv(
            Ui.text(
                this,
                "پاسخ کمی طول کشیده است. می‌توانید با ما تماس بگیرید یا منتظر بمانید؛ به‌محض اعلام قیمت، به شما خبر می‌دهیم.",
                14f, false, Ui.DEEP, true
            ),
            0, 10
        )
        if (cp.isNotEmpty()) lateBox.addv(Ui.button(this, "تماس با ما", true) { dial(cp) })
        lateBox.visibility = View.GONE
        col.addv(lateBox, 0, 12)

        val tipText = Ui.text(this, "", 14f, false, Ui.DEEP)
        if (tips.length() > 0) {
            val tipBox = Ui.card(this)
            tipBox.addv(Ui.text(this, "💡 نکته", 13f, true, Ui.BROWN), 0, 4)
            tipBox.addv(tipText)
            col.addv(tipBox, 0, 12)
            tipText.text = tips.optString(0)
        }
        setScreen(col)

        fun render() {
            timer.text = String.format("%02d:%02d", elapsed / 60, elapsed % 60)
            if (!late && elapsed >= maxWait) {
                late = true
                timer.visibility = View.GONE
                lateBox.visibility = View.VISIBLE
                timerRunnable?.let { h.removeCallbacks(it) }
            }
        }
        render()

        val tr = object : Runnable {
            override fun run() {
                elapsed++
                render()
                h.postDelayed(this, 1000)
            }
        }
        timerRunnable = tr
        h.postDelayed(tr, 1000)

        if (tips.length() > 1) {
            var idx = 0
            val tp = object : Runnable {
                override fun run() {
                    idx = (idx + 1) % tips.length()
                    tipText.text = tips.optString(idx)
                    h.postDelayed(this, 7000)
                }
            }
            tipRunnable = tp
            h.postDelayed(tp, 7000)
        }

        val pr = object : Runnable {
            override fun run() {
                bg {
                    try {
                        val r = Api.get(
                            "/request/status", null,
                            mapOf("id" to Store.reqId(this@MainActivity).toString(), "token" to Store.reqToken(this@MainActivity))
                        )
                        ui {
                            if (screen != "wait") return@ui
                            if (!r.optBoolean("success")) {
                                if (r.optJSONObject("data")?.optBoolean("gone") == true) {
                                    Store.clearReq(this@MainActivity)
                                    PollService.sync(this@MainActivity)
                                    showCustomerForm()
                                }
                                return@ui
                            }
                            val d = r.getJSONObject("data")
                            route.text = "از " + d.optString("origin") + " به " + d.optString("dest")
                            if (d.optString("status") == "priced") {
                                showDone(d)
                            } else {
                                elapsed = d.optInt("elapsed", elapsed)
                                render()
                            }
                        }
                    } catch (e: Exception) {
                    }
                }
                h.postDelayed(this, 4000)
            }
        }
        pollRunnable = pr
        h.post(pr)
    }

    // ---------------------------------------------------------------- customer: price

    private fun showDone(d: JSONObject) {
        stopTimers()
        screen = "done"
        Store.setReqNotified(this)
        val cp = config?.optString("contact_phone") ?: ""

        val col = Ui.column(this)
        col.gravity = Gravity.CENTER_VERTICAL
        col.addv(Ui.text(this, "✅", 56f, false, Ui.GREEN, true))
        col.addv(Ui.text(this, "قیمت شما اعلام شد", 22f, true, Ui.DEEP, true), 6, 4)
        col.addv(Ui.text(this, "از " + d.optString("origin") + " به " + d.optString("dest"), 13f, false, Ui.MUTED, true), 0, 8)
        col.addv(Ui.text(this, Notifier.money(d.optInt("price")) + " تومان", 36f, true, Ui.GREEN, true), 0, 8)

        val note = d.optString("note")
        if (note.isNotEmpty()) {
            val nb = Ui.card(this)
            nb.addv(Ui.text(this, note, 14f, false, Ui.DEEP, true))
            col.addv(nb, 0, 12)
        }

        val okBox = Ui.card(this)
        okBox.addv(
            Ui.text(this, "✅ تایید شما ثبت شد و برای مدیر ارسال گردید. همکاران ما برای هماهنگی نهایی در ارتباط خواهند بود.", 14f, false, Ui.GREEN, true)
        )
        okBox.visibility = if (d.optBoolean("confirmed")) View.VISIBLE else View.GONE
        col.addv(okBox, 0, 12)

        val err = Ui.text(this, "", 13f, false, Ui.RED)
        err.visibility = View.GONE
        col.addv(err, 0, 8)

        val confirm = Ui.button(this, "تایید قیمت و ثبت درخواست") {}
        confirm.visibility = if (d.optBoolean("confirmed")) View.GONE else View.VISIBLE
        confirm.setOnClickListener {
            confirm.isEnabled = false
            confirm.text = "در حال ثبت..."
            bg {
                try {
                    val r = Api.post(
                        "/request/confirm",
                        mapOf("id" to Store.reqId(this).toString(), "token" to Store.reqToken(this))
                    )
                    ui {
                        if (r.optBoolean("success")) {
                            confirm.visibility = View.GONE
                            okBox.visibility = View.VISIBLE
                        } else {
                            confirm.isEnabled = true
                            confirm.text = "تایید قیمت و ثبت درخواست"
                            showErr(err, r.optJSONObject("data")?.optString("message") ?: "خطایی رخ داد.")
                        }
                    }
                } catch (e: Exception) {
                    ui {
                        confirm.isEnabled = true
                        confirm.text = "تایید قیمت و ثبت درخواست"
                        showErr(err, "ارتباط با سرور برقرار نشد.")
                    }
                }
            }
        }
        col.addv(confirm, 0, 10)
        if (cp.isNotEmpty()) col.addv(Ui.button(this, "تماس برای هماهنگی", false) { dial(cp) }, 0, 10)
        col.addv(Ui.button(this, "استعلام جدید", false) {
            Store.clearReq(this)
            PollService.sync(this)
            showCustomerForm()
        })
        setScreen(col)
    }

    // ---------------------------------------------------------------- admin

    private fun showAdminLogin() {
        val et = Ui.input(this, "کلید اپ مدیر (از تنظیمات افزونه)")
        val wrap = LinearLayout(this)
        wrap.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), 0)
        wrap.addView(et, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        AlertDialog.Builder(this)
            .setTitle("ورود مدیر")
            .setView(wrap)
            .setPositiveButton("ورود") { _, _ ->
                val t = et.text.toString().trim()
                bg {
                    try {
                        val r = Api.get("/admin/ping", t)
                        if (r.optBoolean("success")) {
                            Store.setAdminToken(this, t)
                            Store.setLastTs(this, 0L)
                            ui {
                                PollService.sync(this)
                                showAdmin()
                            }
                        } else {
                            ui { toast("ورود ناموفق بود.") }
                        }
                    } catch (e: Exception) {
                        ui { toast("ورود ناموفق: " + (e.message ?: "")) }
                    }
                }
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun showAdmin() {
        stopTimers()
        screen = "admin"
        val token = Store.adminToken(this)

        val col = Ui.column(this)
        col.addv(Ui.text(this, "پنل مدیر", 24f, true, Ui.DEEP, true))
        col.addv(Ui.text(this, "✅ اپ در حال دریافت درخواست‌هاست؛ با درخواست جدید، زنگ و لرزش فعال می‌شود.", 12f, false, Ui.MUTED, true), 4, 14)

        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        col.addv(list, 0, 16)

        col.addv(Ui.text(this, "ابزارها", 14f, true, Ui.BROWN), 4, 8)
        col.addv(Ui.button(this, "به‌روزرسانی لیست", false) { refreshList(list, token) }, 0, 8)
        col.addv(Ui.button(this, "تست آلارم", false) { testAlarm() }, 0, 8)
        col.addv(Ui.button(this, "انتخاب صدای دلخواه آلارم", false) { pickAlarmSound() }, 0, 8)
        if (Store.alarmUri(this).isNotEmpty()) {
            col.addv(Ui.button(this, "بازگشت به صدای پیش‌فرض", false) {
                Store.setAlarmUri(this, "")
                toast("صدای پیش‌فرض آلارم برگردانده شد.")
                showAdmin()
            }, 0, 8)
        }
        col.addv(Ui.button(this, "جلوگیری از بسته‌شدن اپ (باتری)", false) { batterySettings() }, 0, 8)
        if (Build.VERSION.SDK_INT >= 34) {
            col.addv(Ui.button(this, "اجازه نمایش آلارم روی صفحه قفل", false) { fullScreenSettings() }, 0, 8)
        }
        col.addv(Ui.button(this, "خروج مدیر", false) {
            Store.setAdminToken(this, "")
            Store.setLastTs(this, 0L)
            PollService.sync(this)
            showCustomerForm()
        }, 0, 8)
        setScreen(col)

        refreshList(list, token)
        val ar = object : Runnable {
            override fun run() {
                if (screen == "admin") refreshList(list, token)
                h.postDelayed(this, 15000)
            }
        }
        adminRefresh = ar
        h.postDelayed(ar, 15000)
    }

    private fun refreshList(list: LinearLayout, token: String) {
        bg {
            try {
                val r = Api.get("/admin/requests", token, mapOf("limit" to "40"))
                val items = r.optJSONArray("items") ?: JSONArray()
                ui {
                    if (screen != "admin") return@ui
                    list.removeAllViews()
                    if (items.length() == 0) {
                        list.addv(Ui.text(this, "هنوز درخواستی ثبت نشده است.", 14f, false, Ui.MUTED, true), 10, 10)
                    }
                    for (i in 0 until items.length()) {
                        list.addv(requestCard(items.getJSONObject(i), token), 0, 10)
                    }
                }
            } catch (e: Exception) {
                ui {
                    if (screen != "admin") return@ui
                    list.removeAllViews()
                    list.addv(Ui.text(this, "خطا در دریافت لیست: " + (e.message ?: ""), 13f, false, Ui.RED, true), 10, 10)
                }
            }
        }
    }

    private fun requestCard(q: JSONObject, token: String): View {
        val card = Ui.card(this)
        card.addv(Ui.text(this, q.optString("origin") + " ← " + q.optString("dest"), 16f, true, Ui.DEEP), 0, 4)

        val veh = q.optString("vehicle")
        if (veh.isNotEmpty()) card.addv(Ui.text(this, "🚛 $veh", 13f, false, Ui.MUTED), 0, 2)
        val desc = q.optString("desc")
        if (desc.isNotEmpty()) card.addv(Ui.text(this, "📝 $desc", 13f, false, Ui.MUTED), 0, 2)
        val phone = q.optString("phone")
        if (phone.isNotEmpty()) {
            val pt = Ui.text(this, "📞 $phone", 14f, true, Ui.BROWN)
            pt.setOnClickListener { dial(phone) }
            card.addv(pt, 2, 2)
        }

        val price = q.optInt("price")
        val status = q.optString("status")
        val st = when {
            status == "confirmed" -> "✅ تایید شد: " + Notifier.money(price) + " تومان"
            price > 0 -> "💰 قیمت: " + Notifier.money(price) + " تومان"
            else -> "⏳ در انتظار قیمت"
        }
        card.addv(Ui.text(this, st, 14f, true, if (status == "confirmed") Ui.GREEN else Ui.DEEP), 4, 2)

        val created = q.optLong("created") * 1000L
        card.addv(
            Ui.text(this, DateUtils.getRelativeTimeSpanString(created, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(), 11f, false, Ui.MUTED),
            2, 6
        )
        card.addv(Ui.button(this, if (price > 0) "ویرایش قیمت" else "ثبت قیمت", price <= 0) {
            priceDialog(q, token)
        })
        return card
    }

    private fun priceDialog(q: JSONObject, token: String) {
        val etPrice = Ui.input(this, "قیمت (تومان)", 1, InputType.TYPE_CLASS_NUMBER)
        val etNote = Ui.input(this, "توضیح برای مشتری (اختیاری)")
        val oldPrice = q.optInt("price")
        if (oldPrice > 0) etPrice.setText(oldPrice.toString())
        etNote.setText(q.optString("note"))

        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL
        wrap.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), 0)
        wrap.addv(etPrice, 0, 10)
        wrap.addv(etNote)

        val id = q.optInt("id")
        AlertDialog.Builder(this)
            .setTitle(q.optString("origin") + " ← " + q.optString("dest"))
            .setView(wrap)
            .setPositiveButton("ثبت قیمت") { _, _ ->
                val p = toEn(etPrice.text.toString().trim())
                val n = etNote.text.toString().trim()
                bg {
                    try {
                        val r = Api.post("/admin/price", mapOf("id" to id.toString(), "price" to p, "note" to n), token)
                        ui {
                            if (r.optBoolean("success")) {
                                toast("قیمت ثبت شد و برای مشتری نمایش داده می‌شود.")
                                showAdmin()
                            } else {
                                toast(r.optString("message", "خطایی رخ داد."))
                            }
                        }
                    } catch (e: Exception) {
                        ui { toast("خطا: " + (e.message ?: "")) }
                    }
                }
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun testAlarm() {
        AlarmPlayer.start(this)
        AlertDialog.Builder(this)
            .setTitle("تست آلارم")
            .setMessage("اگر صدا و لرزش را حس کردید، همه‌چیز درست است.")
            .setPositiveButton("قطع صدا") { _, _ -> AlarmPlayer.stop() }
            .setOnDismissListener { AlarmPlayer.stop() }
            .show()
    }

    private fun pickAlarmSound() {
        try {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "audio/*"
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            startActivityForResult(i, 21)
        } catch (e: Exception) {
            toast("انتخاب فایل در این گوشی ممکن نیست.")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 21 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) {
        }
        Store.setAlarmUri(this, uri.toString())
        toast("صدای آلارم انتخاب شد. برای شنیدن آن «تست آلارم» را بزنید.")
        if (Store.adminToken(this).isNotEmpty()) showAdmin()
    }

    private fun batterySettings() {
        try {
            val pm = getSystemService(PowerManager::class.java)
            if (pm.isIgnoringBatteryOptimizations(packageName)) {
                toast("محدودیت باتری از قبل برداشته شده است ✅")
            } else {
                val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                i.data = Uri.parse("package:$packageName")
                startActivity(i)
            }
        } catch (e: Exception) {
            toast("از تنظیمات گوشی، محدودیت باتری این اپ را بردارید.")
        }
    }

    private fun fullScreenSettings() {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val i = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
                i.data = Uri.parse("package:$packageName")
                startActivity(i)
            }
        } catch (e: Exception) {
            toast("از تنظیمات اعلان‌های اپ، نمایش تمام‌صفحه را فعال کنید.")
        }
    }
}
