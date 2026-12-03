package top.niunaijun.blackboxa.vault

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.database.Cursor
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import top.niunaijun.blackboxa.view.main.MainActivity
import javax.crypto.Cipher

// ------------------------------------------------------------------ look

object Ui {
    fun dark(c: Context) =
        (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    fun bg(c: Context) = if (dark(c)) 0xFF101114.toInt() else 0xFFF6F7F9.toInt()
    fun fg(c: Context) = if (dark(c)) 0xFFF2F3F5.toInt() else 0xFF15171A.toInt()
    fun sub(c: Context) = if (dark(c)) 0xFF9AA0A6.toInt() else 0xFF5F6368.toInt()
    fun card(c: Context) = if (dark(c)) 0xFF1B1D22.toInt() else 0xFFFFFFFF.toInt()
    val accent = 0xFF3E7BFF.toInt()
    val error = 0xFFE5484D.toInt()
    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density + 0.5f).toInt()

    /** Matches status/navigation bars to the screen and fixes icon contrast in light mode. */
    fun style(a: Activity) {
        a.window.statusBarColor = bg(a)
        a.window.navigationBarColor = bg(a)
        if (!dark(a) && Build.VERSION.SDK_INT >= 23) {
            var f = a.window.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            if (Build.VERSION.SDK_INT >= 26) f = f or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            a.window.decorView.systemUiVisibility = f
        }
    }
}

// ------------------------------------------------------------------ lock screen

class LockActivity : FragmentActivity() {
    private lateinit var vault: VaultManager
    private val pinLen = 6
    private val entry = StringBuilder()
    private var first: String? = null
    private var busy = false
    private var pwMode = false
    private var relock = false

    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var err: TextView
    private lateinit var dotsRow: LinearLayout
    private lateinit var keypad: LinearLayout
    private lateinit var pwBox: LinearLayout
    private lateinit var pwField: EditText
    private lateinit var toggle: TextView
    private lateinit var progress: ProgressBar
    private val dots = ArrayList<View>()

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        Ui.style(this)
        vault = Vault.get(this)
        relock = intent.getBooleanExtra("relock", false)
        LockGuard.lockShowing = true
        if (vault.isUnlocked) {
            proceed()
            return
        }
        setContentView(buildUi())
        refreshTexts()
        updateDots()
        if (vault.isSetup && vault.biometricEnabled) window.decorView.post { bio() }
    }

    override fun onDestroy() {
        LockGuard.lockShowing = false
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        moveTaskToBack(true)
    }

    private fun proceed() {
        if (!relock) {
            // open the app's original start screen (read from its manifest at build time)
            val target: Class<*> = try { Class.forName(LauncherTarget.NAME) } catch (e: Exception) { MainActivity::class.java }
            startActivity(Intent(this, target))
        }
        finish()
    }

    private fun buildUi(): View {
        val fg = Ui.fg(this)
        val sub = Ui.sub(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Ui.bg(this@LockActivity))
            setPadding(dp(24), dp(56), dp(24), dp(24))
        }
        val badge = FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Ui.accent) }
        }
        val icon = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_lock_idle_lock)
            setColorFilter(Color.WHITE)
        }
        badge.addView(icon, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
        root.addView(badge, LinearLayout.LayoutParams(dp(64), dp(64)))

        title = TextView(this).apply {
            textSize = 24f; setTextColor(fg); gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, 0)
        }
        subtitle = TextView(this).apply {
            textSize = 14f; setTextColor(sub); gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(26))
        }
        root.addView(title)
        root.addView(subtitle)

        dotsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        for (i in 0 until pinLen) {
            val d = View(this)
            dots.add(d)
            dotsRow.addView(d, LinearLayout.LayoutParams(dp(14), dp(14)).apply { setMargins(dp(8), 0, dp(8), 0) })
        }
        root.addView(dotsRow)
        root.addView(View(this), LinearLayout.LayoutParams(1, dp(26)))

        keypad = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"))
        for (r in rows) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (d in r) row.addView(key(d, 26f) { tap(d) })
            keypad.addView(row)
        }
        val last = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        last.addView(key("Finger-\nprint", 11f, if (vault.isSetup && vault.biometricEnabled) ({ bio() }) else null))
        last.addView(key("0", 26f) { tap("0") })
        last.addView(key("\u232B", 22f) { back() })
        keypad.addView(last)
        root.addView(keypad)

        pwBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        pwField = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = "Password"
            setTextColor(fg); setHintTextColor(sub)
        }
        pwBox.addView(pwField, LinearLayout.LayoutParams(dp(280), LinearLayout.LayoutParams.WRAP_CONTENT))
        pwBox.addView(Button(this).apply {
            text = "Continue"
            setOnClickListener { if (!busy) submit(pwField.text.toString()) }
        })
        root.addView(pwBox)

        progress = ProgressBar(this).apply { isIndeterminate = true; visibility = View.INVISIBLE }
        root.addView(progress, LinearLayout.LayoutParams(dp(26), dp(26)).apply { setMargins(0, dp(14), 0, 0) })

        err = TextView(this).apply {
            textSize = 14f; setTextColor(Ui.error); gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }
        root.addView(err)

        toggle = TextView(this).apply {
            textSize = 14f; setTextColor(Ui.accent); gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener {
                if (busy) return@setOnClickListener
                pwMode = !pwMode
                entry.setLength(0); pwField.setText(""); err.text = ""
                dotsRow.visibility = if (pwMode) View.GONE else View.VISIBLE
                keypad.visibility = if (pwMode) View.GONE else View.VISIBLE
                pwBox.visibility = if (pwMode) View.VISIBLE else View.GONE
                refreshTexts(); updateDots()
            }
        }
        root.addView(toggle)

        return ScrollView(this).apply { isFillViewport = true; setBackgroundColor(Ui.bg(this@LockActivity)); addView(root) }
    }

    private fun key(label: String, size: Float, onClick: (() -> Unit)?): View {
        val tv = TextView(this).apply {
            text = label; textSize = size; gravity = Gravity.CENTER
            setTextColor(if (label.length > 1 && label[0] == 'F') Ui.sub(this@LockActivity) else Ui.fg(this@LockActivity))
        }
        if (onClick != null) {
            tv.isClickable = true
            tv.setOnClickListener { onClick() }
            val out = TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true)
            tv.setBackgroundResource(out.resourceId)
        }
        tv.layoutParams = LinearLayout.LayoutParams(dp(76), dp(76)).apply { setMargins(dp(6), dp(4), dp(6), dp(4)) }
        return tv
    }

    private fun refreshTexts() {
        val setup = !vault.isSetup
        title.text = if (setup) (if (first == null) "Create a PIN" else "Confirm your PIN") else "Private Space"
        subtitle.text = when {
            setup && first == null -> if (pwMode) "Choose a password (6+ characters)" else "Choose a 6-digit PIN"
            setup -> "Enter it once more"
            pwMode -> "Enter your password"
            else -> "Enter your PIN to unlock"
        }
        toggle.text = if (pwMode) "Use PIN instead" else "Use a password instead"
    }

    private fun updateDots() {
        for (i in dots.indices) {
            val on = i < entry.length
            dots[i].background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (on) Ui.accent else Color.TRANSPARENT)
                setStroke(dp(2), if (on) Ui.accent else Ui.sub(this@LockActivity))
            }
        }
    }

    private fun showError(m: String) { err.text = m }

    private fun setBusy(on: Boolean) {
        busy = on
        progress.visibility = if (on) View.VISIBLE else View.INVISIBLE
    }

    private fun tap(d: String) {
        if (busy || entry.length >= pinLen) return
        entry.append(d)
        err.text = ""
        updateDots()
        if (entry.length == pinLen) submit(entry.toString())
    }

    private fun back() {
        if (busy || entry.isEmpty()) return
        entry.setLength(entry.length - 1)
        updateDots()
    }

    private fun submit(value: String) {
        if (value.length < 6) { showError("Use at least 6 characters"); return }
        if (!vault.isSetup) {
            val f = first
            if (f == null) {
                first = value; entry.setLength(0); pwField.setText("")
                refreshTexts(); updateDots()
                return
            }
            if (value != f) {
                first = null; entry.setLength(0); pwField.setText("")
                showError("Codes did not match. Start again.")
                refreshTexts(); updateDots()
                return
            }
        }
        setBusy(true)
        Thread {
            var msg: String? = null
            try {
                if (!vault.isSetup) vault.setup(value.toCharArray()) else vault.unlockWithPin(value.toCharArray())
            } catch (e: BadPinException) {
                msg = if (e.attemptsLeft > 0) "Wrong code. ${e.attemptsLeft} tries left before a delay." else "Wrong code."
            } catch (e: LockedOutException) {
                val s = ((e.untilMs - System.currentTimeMillis()) / 1000).coerceAtLeast(1)
                msg = "Too many tries. Wait ${s}s."
            } catch (e: Exception) {
                msg = e.message ?: "Something went wrong"
            }
            val m = msg
            runOnUiThread {
                if (m == null) {
                    proceed()
                } else {
                    setBusy(false); entry.setLength(0); pwField.setText(""); updateDots(); showError(m)
                }
            }
        }.start()
    }

    private fun bio() {
        if (!vault.isSetup || !vault.biometricEnabled || busy) return
        val cipher = try {
            vault.bioUnlockCipher()
        } catch (e: KeyPermanentlyInvalidatedException) {
            vault.disableBiometric(); showError("Fingerprints changed. Use your PIN."); return
        } catch (e: Exception) {
            return
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Private Space").setNegativeButtonText("Use PIN")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG).build()
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) {
                val c = r.cryptoObject?.cipher ?: return
                try { vault.finishBioUnlock(c); proceed() } catch (e: Exception) { showError("Fingerprint failed. Use your PIN.") }
            }
        }).authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }
}

// ------------------------------------------------------------------ security settings

class SecurityActivity : FragmentActivity() {
    private lateinit var vault: VaultManager
    private lateinit var list: LinearLayout
    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Ui.style(this)
        vault = Vault.get(this)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(48), dp(16), dp(24))
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(Ui.bg(this@SecurityActivity)); addView(list) })
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun bioAvailable() = BiometricManager.from(this)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    private fun textBlock(t: String, s: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextView(context).apply { text = t; textSize = 16f; setTextColor(Ui.fg(context)) })
        if (s.isNotEmpty()) addView(TextView(context).apply { text = s; textSize = 13f; setTextColor(Ui.sub(context)) })
    }

    private fun row(t: String, s: String, onClick: () -> Unit): View {
        val r = LinearLayout(this).apply {
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(Ui.card(this@SecurityActivity)) }
            isClickable = true
            setOnClickListener { onClick() }
        }
        r.addView(textBlock(t, s))
        return r
    }

    private fun gap() = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(10)) }

    private fun render() {
        list.removeAllViews()
        list.addView(TextView(this).apply {
            text = "Security"; textSize = 28f; setTextColor(Ui.fg(this@SecurityActivity))
            setPadding(dp(4), 0, 0, dp(18))
        })

        // fingerprint
        val fpRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(Ui.card(this@SecurityActivity)) }
        }
        fpRow.addView(
            textBlock("Fingerprint unlock", if (bioAvailable()) "Hardware-backed key" else "Add a fingerprint in phone settings first"),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val sw = Switch(this).apply { isChecked = vault.biometricEnabled; isEnabled = bioAvailable() }
        sw.setOnCheckedChangeListener { _, on -> if (on) enableBio() else { vault.disableBiometric(); render() } }
        fpRow.addView(sw)
        list.addView(fpRow)
        list.addView(gap())

        // auto-lock
        val labels = arrayOf("Immediately", "15 seconds", "30 seconds", "1 minute", "5 minutes")
        val values = longArrayOf(0, 15_000, 30_000, 60_000, 300_000)
        val cur = values.indexOf(vault.autoLockMs).let { if (it < 0) 2 else it }
        list.addView(row("Auto-lock", labels[cur]) {
            AlertDialog.Builder(this).setTitle("Auto-lock after leaving the app")
                .setSingleChoiceItems(labels, cur) { d, which -> vault.autoLockMs = values[which]; d.dismiss(); render() }
                .show()
        })
        list.addView(gap())

        list.addView(row("Change PIN / password", "") { changePin() })
        list.addView(gap())
        list.addView(row("Lock now", "") { vault.lock(); finish() })
    }

    private fun enableBio() {
        try {
            val c = vault.bioEnableCipher()
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Enable fingerprint unlock").setNegativeButtonText("Cancel")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG).build()
            BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) {
                    val cc = r.cryptoObject?.cipher ?: return
                    try { vault.finishBioEnable(cc) } catch (e: Exception) { toast("Could not enable fingerprint") }
                    render()
                }
                override fun onAuthenticationError(code: Int, msg: CharSequence) { render() }
            }).authenticate(info, BiometricPrompt.CryptoObject(c))
        } catch (e: Exception) {
            toast("Could not enable fingerprint"); render()
        }
    }

    private fun changePin() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val oldF = EditText(this).apply { hint = "Current"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        val newF = EditText(this).apply { hint = "New (6+ characters)"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        box.addView(oldF); box.addView(newF)
        AlertDialog.Builder(this).setTitle("Change PIN / password").setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Change") { _, _ ->
                val o = oldF.text.toString(); val n = newF.text.toString()
                Thread {
                    val res = try { vault.changePin(o.toCharArray(), n.toCharArray()); "PIN changed" }
                    catch (e: BadPinException) { "Current PIN was wrong" }
                    catch (e: LockedOutException) { "Too many tries. Wait a moment." }
                    catch (e: Exception) { e.message ?: "Failed" }
                    runOnUiThread { toast(res) }
                }.start()
            }.show()
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
}

// ------------------------------------------------------------------ the guard

/**
 * Starts with the process (via GuardProvider). Blocks screenshots, locks when the screen
 * turns off or the app has been in the background longer than the auto-lock time,
 * and puts the lock screen in front of the host UI whenever the vault is locked.
 */
object LockGuard : Application.ActivityLifecycleCallbacks {
    @Volatile var lockShowing = false
    private var started = 0
    private var installed = false
    private const val MAIN_NAME = "top.niunaijun.blackboxa.view.main.MainActivity"

    fun install(app: Application) {
        if (installed) return
        installed = true
        app.registerActivityLifecycleCallbacks(this)
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { Vault.get(app).lock() }
        }, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    override fun onActivityCreated(a: Activity, s: Bundle?) {
        a.window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onActivityStarted(a: Activity) {
        val vault = Vault.get(a)
        if (started == 0) vault.onForeground()
        started++
        if (a is LockActivity) return
        if (!vault.isUnlocked && !lockShowing) {
            lockShowing = true
            a.startActivity(Intent(a, LockActivity::class.java).putExtra("relock", true))
        }
    }

    override fun onActivityStopped(a: Activity) {
        started--
        if (started <= 0) { started = 0; Vault.get(a).onBackground() }
    }

    override fun onActivityResumed(a: Activity) {
        if (a.javaClass.name != MAIN_NAME) return
        if (a.window.decorView.findViewWithTag<View>("ps_btn") != null) return
        val btn = ImageView(a).apply {
            tag = "ps_btn"
            setImageResource(android.R.drawable.ic_lock_idle_lock)
            setColorFilter(Color.WHITE)
            val pad = Ui.dp(a, 10)
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Ui.accent) }
            elevation = Ui.dp(a, 6).toFloat()
            setOnClickListener { a.startActivity(Intent(a, SecurityActivity::class.java)) }
        }
        val lp = FrameLayout.LayoutParams(Ui.dp(a, 44), Ui.dp(a, 44), Gravity.TOP or Gravity.END)
            .apply { setMargins(0, Ui.dp(a, 48), Ui.dp(a, 12), 0) }
        a.addContentView(btn, lp)
    }

    override fun onActivityPaused(a: Activity) {}
    override fun onActivitySaveInstanceState(a: Activity, o: Bundle) {}
    override fun onActivityDestroyed(a: Activity) {}
}

/** Runs at process start so the guard is active even when Android restores the app directly. */
class GuardProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        (context?.applicationContext as? Application)?.let { LockGuard.install(it) }
        return true
    }
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?): Int = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int = 0
}
