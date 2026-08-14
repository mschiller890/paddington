package com.mschiller890.paddington

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SeslSeekBar
import androidx.appcompat.widget.SeslSwitchBar
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.mschiller890.paddington.databinding.ActivityMainBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val MIN_PADDING_DP = 0
private const val MAX_PADDING_DP = 64
private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
private const val VIBRATE_MIN_AMPLITUDE = 70
private const val VIBRATE_MAX_AMPLITUDE = 255
private const val VIBRATE_MIN_DURATION_MS = 12
private const val VIBRATE_MAX_DURATION_MS = 45
private const val VIBRATE_INTERVAL_MS = 55

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val scope = CoroutineScope(Dispatchers.IO)

    private val prefs by lazy {
        getSharedPreferences(Hook.Settings.PREFS_NAME, Context.MODE_PRIVATE)
    }

    private var paddingValue: Float = 0f
    private var strip: Bitmap? = null
    private var currentPreview: Bitmap? = null
    private var stockInset = 0
    private var cutoutL = 0
    private var cutoutR = 0
    private var stripHeight = 0
    private var capturing = false
    private var lastTick = Int.MIN_VALUE
    private var lastVibrateAt = 0L
    private var enabled = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbarLayout.apply {
            setTitle(getString(R.string.app_name))
            setExpanded(false, true)
        }

        val density = resources.displayMetrics.density
        val cutout = cutoutLeftRight(this)
        cutoutL = cutout.first
        cutoutR = cutout.second
        stockInset = readStockInsetPx(this)
        stripHeight = statusBarHeightPx(this)

        paddingValue = prefs
            .getInt(Hook.Settings.KEY_PADDING_DP, Hook.Settings.DEFAULT_PADDING_DP)
            .toFloat()

        binding.dpValue.text = paddingValue.toInt().toString()
        binding.paddingSlider.max = MAX_PADDING_DP
        binding.paddingSlider.min = MIN_PADDING_DP
        binding.paddingSlider.progress = paddingValue.toInt()

        enabled = prefs.getBoolean(Hook.Settings.KEY_ENABLED, true)
        binding.enableSwitch.setSwitchBarText(R.string.switch_on, R.string.switch_off)
        binding.enableSwitch.setChecked(enabled)
        binding.paddingSlider.isEnabled = enabled
        binding.enableSwitch.addOnSwitchChangeListener(
            object : SeslSwitchBar.OnSwitchChangeListener {
                override fun onSwitchChanged(switchView: SwitchCompat, isChecked: Boolean) {
                    onEnabledChanged(isChecked)
                }
            }
        )

        binding.paddingSlider.setOnSeekBarChangeListener(
            object : SeslSeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeslSeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser && progress != lastTick) {
                        lastTick = progress
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastVibrateAt >= VIBRATE_INTERVAL_MS) {
                            lastVibrateAt = now
                            vibrateTick(progress)
                        }
                    }
                    paddingValue = progress.toFloat()
                    binding.dpValue.text = progress.toString()
                    updatePreview()
                    updateMeasurements(density)
                }

                override fun onStartTrackingTouch(seekBar: SeslSeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeslSeekBar?) = Unit
            }
        )

        binding.applyButton.setOnClickListener {
            val dp = save(paddingValue)
            toast(getString(R.string.saved_restarting, dp))
            restartSystemUi()
        }

        binding.saveButton.setOnClickListener {
            val dp = save(paddingValue)
            toast(getString(R.string.saved_only_toast, dp))
        }

        WindowCompat.getInsetsController(window, window.decorView).systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        checkRoot()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) syncStatusBar()
    }

    override fun onDestroy() {
        if (strip != null) {
            showStatusBar()
        }
        super.onDestroy()
    }

    private fun refresh() {
        runOnUiThread {
            capturing = true
            binding.captureOverlay.visibility = View.VISIBLE
            showStatusBar()
        }
        scope.launch {
            val captured = withContext(Dispatchers.IO) {
                captureStatusBarStrip(stripHeight, cutoutL, cutoutR)
                    ?: BitmapFactory.decodeResource(resources, R.drawable.statusbar_native)
            }
            strip = captured
            runOnUiThread {
                capturing = false
                binding.captureOverlay.visibility = View.GONE
                updatePreview()
                updateMeasurements(resources.displayMetrics.density)
                syncStatusBar()
            }
        }
    }

    private fun updatePreview() {
        val s = strip ?: return
        val effective = if (enabled) paddingValue else 0f
        val preview = buildPreviewBitmap(
            s,
            resources.displayMetrics.density,
            actualLeftInset(s, cutoutR),
            effective,
            stockInset,
            cutoutL,
            cutoutR
        )
        currentPreview?.takeIf { it !== preview }?.recycle()
        currentPreview = preview
        binding.previewStrip.apply {
            setImageBitmap(preview)
            visibility = View.VISIBLE
        }
    }

    private fun updateMeasurements(density: Float) {
        val s = strip ?: return
        val stockDp = formatDp(stockInset, density)
        val nowDp = formatDp(actualLeftInset(s, cutoutR), density)
        val effective = if (enabled) paddingValue else 0f
        val newDp = formatDp(stockInset + (effective * density).roundToInt(), density)
        binding.stockValue.text = getString(R.string.stock_line, stockDp)
        binding.nowValue.text = getString(R.string.now_line, nowDp)
        binding.afterValue.text = getString(R.string.after_line, newDp)
        binding.stockValue.visibility = View.VISIBLE
        binding.nowValue.visibility = View.VISIBLE
        binding.afterValue.visibility = View.VISIBLE
        binding.statusCard.visibility = View.VISIBLE
    }

    private fun syncStatusBar() {
        if (!capturing && strip != null) {
            hideStatusBar()
        } else {
            showStatusBar()
        }
    }

    private fun hideStatusBar() {
        WindowCompat.getInsetsController(window, window.decorView)
            .hide(WindowInsetsCompat.Type.statusBars())
    }

    private fun showStatusBar() {
        WindowCompat.getInsetsController(window, window.decorView)
            .show(WindowInsetsCompat.Type.statusBars())
    }

    private fun checkRoot() {
        scope.launch {
            val root = checkRootAvailable()
            if (!root) {
                withContext(Dispatchers.Main) { showRootWarning() }
            }
        }
    }

    private fun showRootWarning() {
        AlertDialog.Builder(this)
            .setTitle(R.string.root_warning_title)
            .setMessage(R.string.root_warning_message)
            .setCancelable(false)
            .setPositiveButton(R.string.quit) { _, _ -> finish() }
            .show()
    }

    private fun onEnabledChanged(checked: Boolean) {
        enabled = checked
        prefs.edit().putBoolean(Hook.Settings.KEY_ENABLED, checked).apply()
        binding.paddingSlider.isEnabled = checked
        if (checked) {
            save(paddingValue)
        }
        updatePreview()
        updateMeasurements(resources.displayMetrics.density)
        restartSystemUi()
    }

    /** Clamps, saves to prefs, and returns the stored value. */
    private fun save(value: Float): Int {
        val dp = value.toInt().coerceIn(MIN_PADDING_DP, MAX_PADDING_DP)
        prefs.edit()
            .putInt(Hook.Settings.KEY_PADDING_DP, dp)
            .putBoolean(Hook.Settings.KEY_ENABLED, true)
            .apply()
        return dp
    }

    private fun toast(message: String) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun vibrateTick(progress: Int) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as android.os.VibratorManager)
                    .defaultVibrator
            } else {
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            val t = progress.toFloat() / MAX_PADDING_DP
            val duration = (VIBRATE_MIN_DURATION_MS + (VIBRATE_MAX_DURATION_MS - VIBRATE_MIN_DURATION_MS) * t)
                .roundToInt()
                .toLong()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val amplitude = (VIBRATE_MIN_AMPLITUDE +
                    (VIBRATE_MAX_AMPLITUDE - VIBRATE_MIN_AMPLITUDE) * t)
                    .roundToInt()
                    .coerceIn(1, 255)
                try {
                    vibrator.vibrate(VibrationEffect.createOneShot(duration, amplitude))
                    Log.i("Paddington", "vibrate $progress -> ${duration}ms/$amplitude amp")
                } catch (e: IllegalArgumentException) {
                    Log.i("Paddington", "vibrate amplitude unsupported, using default")
                    vibrator.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE))
                }
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(duration)
            }
        } catch (t: Throwable) {
            Log.i("Paddington", "vibrate tick failed: $t")
        }
    }

    /**
     * Restarts the System UI process so the module re-reads the settings.
     * Tries to kill it as root first (LSPosed modules are expected to run on
     * a rooted device), and falls back to `am force-stop`.
     */
    private fun restartSystemUi() {
        scope.launch {
            val ok = killAsRoot() || forceStop()
            val message = if (ok) {
                getString(R.string.system_ui_restarted)
            } else {
                getString(R.string.could_not_restart)
            }
            withContext(Dispatchers.Main) { toast(message) }
        }
    }

    /** Checks whether root access is available on this device. */
    private suspend fun checkRootAvailable(): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val process = ProcessBuilder("su", "-c", "id").start()
                process.waitFor() == 0
            } catch (t: Throwable) {
                false
            }
        }
}

private fun formatDp(px: Int, density: Float): String = "%.1f".format(px / density)

private fun readStockInsetPx(context: Context): Int {
    val id = context.resources.getIdentifier("status_bar_indicator_corner_padding", "dimen", "android")
    val px = if (id != 0) context.resources.getDimensionPixelSize(id) else 44
    Log.i("Paddington", "preview stock inset id=$id px=$px")
    return px
}

private fun cutoutLeftRight(context: Context): Pair<Int, Int> {
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager
    val cutout = wm?.defaultDisplay?.cutout
    if (cutout != null) {
        val rect = cutout.getBoundingRectTop()
        if (!rect.isEmpty) {
            Log.i("Paddington", "preview cutout ${rect.left}-${rect.right}")
            return rect.left to rect.right
        }
    }
    Log.i("Paddington", "preview cutout fallback 506-574")
    return 506 to 574
}

private fun statusBarHeightPx(context: Context): Int {
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager
    val cutout = wm?.defaultDisplay?.cutout
    if (cutout != null && cutout.safeInsetTop > 0) {
        Log.i("Paddington", "preview strip height=${cutout.safeInsetTop}")
        return cutout.safeInsetTop
    }
    Log.i("Paddington", "preview strip height fallback 92")
    return 92
}

private fun captureStatusBarStrip(heightPx: Int, cutoutL: Int, cutoutR: Int): Bitmap? {
    repeat(3) { attempt ->
        try {
            if (attempt == 0) Thread.sleep(900L) else Thread.sleep(600L)
            val process = ProcessBuilder("su", "-c", "screencap -p").start()
            val bytes = process.inputStream.use { it.readBytes() }
            if (!process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroy()
            }
            val full = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val w = full.width
            val cropH = minOf(heightPx, full.height)
            val strip = Bitmap.createBitmap(full, 0, 0, w, cropH)
            full.recycle()
            if (looksLikeStatusBar(strip, cutoutL, cutoutR)) {
                Log.i("Paddington", "preview captured ${w}x$cropH (attempt $attempt)")
                return strip
            }
            strip.recycle()
        } catch (t: Throwable) {
            Log.i("Paddington", "preview capture attempt $attempt failed: $t")
        }
    }
    return null
}

private fun looksLikeStatusBar(strip: Bitmap, cutoutL: Int, cutoutR: Int): Boolean {
    var left = 0
    var right = 0
    var x = 0
    while (x < cutoutL - 8) {
        var y = 0
        while (y < strip.height) {
            val c = strip.getPixel(x, y)
            val sum = (c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF)
            if (sum > 300) left++
            y += 4
        }
        x += 4
    }
    x = cutoutR + 8
    while (x < strip.width) {
        var y = 0
        while (y < strip.height) {
            val c = strip.getPixel(x, y)
            val sum = (c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF)
            if (sum > 300) right++
            y += 4
        }
        x += 4
    }
    return left > 10 && right > 10
}

private fun actualLeftInset(strip: Bitmap, cutoutR: Int): Int =
    (strip.width - rightClusterEnd(strip, cutoutR)).coerceAtLeast(0)

private fun rightClusterEnd(strip: Bitmap, cutoutR: Int): Int {
    for (x in strip.width - 1 downTo cutoutR + 8) {
        var y = 0
        while (y < strip.height) {
            val c = strip.getPixel(x, y)
            val sum = (c shr 16 and 0xFF) + (c shr 8 and 0xFF) + (c and 0xFF)
            if (sum > 300) return x
            y += 2
        }
    }
    return cutoutR + 8
}

private fun buildPreviewBitmap(
    strip: Bitmap,
    density: Float,
    curLeft: Int,
    paddingDp: Float,
    stockInset: Int,
    cutoutL: Int,
    cutoutR: Int
): Bitmap {
    val w = strip.width
    val h = strip.height
    val newLeft = stockInset + (paddingDp * density).roundToInt()
    val delta = newLeft - curLeft

    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawBitmap(strip, 0f, 0f, null)

    if (delta != 0) {
        val sampleY = (h - 6).coerceAtLeast(0)
        val leftBandStart = curLeft
        val leftBandEnd = cutoutL - 8
        val rightBandStart = cutoutR + 8
        val rightBandEnd = w - curLeft
        if (leftBandStart < leftBandEnd) {
            val bg = strip.getPixel((cutoutL - 24).coerceIn(0, w - 1), sampleY)
            val erase = Paint().apply { color = bg }
            canvas.drawRect(leftBandStart.toFloat(), 0f, leftBandEnd.toFloat(), h.toFloat(), erase)
            val leftSrc = Bitmap.createBitmap(strip, leftBandStart, 0, leftBandEnd - leftBandStart, h)
            canvas.drawBitmap(leftSrc, (leftBandStart + delta).toFloat(), 0f, null)
        }
        if (rightBandStart < rightBandEnd) {
            val bg = strip.getPixel((cutoutR + 24).coerceIn(0, w - 1), sampleY)
            val erase = Paint().apply { color = bg }
            canvas.drawRect(rightBandStart.toFloat(), 0f, rightBandEnd.toFloat(), h.toFloat(), erase)
            val rightSrc = Bitmap.createBitmap(strip, rightBandStart, 0, rightBandEnd - rightBandStart, h)
            canvas.drawBitmap(rightSrc, (rightBandStart - delta).toFloat(), 0f, null)
        }
    }

    val accent = Paint()
    accent.color = 0x55FFB300.toInt()
    if (delta > 0) {
        canvas.drawRect(curLeft.toFloat(), 0f, newLeft.toFloat(), h.toFloat(), accent)
        canvas.drawRect((w - newLeft).toFloat(), 0f, (w - curLeft).toFloat(), h.toFloat(), accent)
    }

    val nowPaint = Paint()
    nowPaint.style = Paint.Style.STROKE
    nowPaint.strokeWidth = 2f
    nowPaint.color = 0x66FFFFFF.toInt()
    val stockPaint = Paint()
    stockPaint.style = Paint.Style.STROKE
    stockPaint.strokeWidth = 2f
    stockPaint.color = 0x80FFFFFF.toInt()
    val newPaint = Paint()
    newPaint.style = Paint.Style.STROKE
    newPaint.strokeWidth = 3f
    newPaint.color = android.graphics.Color.WHITE

    canvas.drawLine(stockInset.toFloat(), 0f, stockInset.toFloat(), h.toFloat(), stockPaint)
    canvas.drawLine((w - stockInset).toFloat(), 0f, (w - stockInset).toFloat(), h.toFloat(), stockPaint)
    canvas.drawLine(curLeft.toFloat(), 0f, curLeft.toFloat(), h.toFloat(), nowPaint)
    canvas.drawLine((w - curLeft).toFloat(), 0f, (w - curLeft).toFloat(), h.toFloat(), nowPaint)
    if (newLeft != curLeft) {
        canvas.drawLine(newLeft.toFloat(), 0f, newLeft.toFloat(), h.toFloat(), newPaint)
        canvas.drawLine((w - newLeft).toFloat(), 0f, (w - newLeft).toFloat(), h.toFloat(), newPaint)
    }

    return out
}

private fun killAsRoot(): Boolean = try {
    val process = ProcessBuilder("su", "-c", "pkill -f $SYSTEM_UI_PACKAGE").start()
    process.waitFor() == 0
} catch (t: Throwable) {
    false
}

private fun forceStop(): Boolean = try {
    val process = ProcessBuilder("am", "force-stop", SYSTEM_UI_PACKAGE).start()
    process.waitFor() == 0
} catch (t: Throwable) {
    false
}
