package com.darkxassistant.dxr

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** A window-sized voice composer. Recording ends when the window closes. */
class VoicePopup(private val activity: Activity, private val onText: (String) -> Unit) {
    private fun dp(n: Int) = (n * activity.resources.displayMetrics.density).toInt()
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var transcript = ""
    private var dialog: Dialog? = null

    fun show() {
        if (dialog?.isShowing == true) return
        val window = Dialog(activity)
        window.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog = window
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(14), dp(20), dp(18))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff192841.toInt(), 0xff101727.toInt(), 0xff201a35.toInt())).apply {
                cornerRadius = dp(28).toFloat()
                setStroke(dp(1), 0xff465c91.toInt())
            }
        }
        val orb = VoiceOrb(activity)
        val orbHeight = if (activity.resources.configuration.screenHeightDp < 500) 70 else 110
        body.addView(orb, LinearLayout.LayoutParams(-1, dp(orbHeight)))
        val title = TextView(activity).apply {
            text = "DARK X AI Voice"; textSize = 19f; gravity = Gravity.CENTER
            setTextColor(0xffedf2ff.toInt()); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        body.addView(title)
        val status = TextView(activity).apply {
            text = "Preparing microphone…"; textSize = 14f; gravity = Gravity.CENTER
            setTextColor(0xffb3c3e5.toInt()); setPadding(0, dp(10), 0, dp(10))
            maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        body.addView(status)
        val actions = LinearLayout(activity).apply { gravity = Gravity.CENTER }
        fun action(label: String, click: () -> Unit) = Button(activity).apply {
            text = label; isAllCaps = false; setTextColor(Color.WHITE)
            background = GradientDrawable().apply { setColor(0xff304575.toInt()); cornerRadius = dp(18).toFloat() }
            setOnClickListener { click() }
        }
        val cancel = action("Cancel") { window.dismiss() }
        actions.addView(cancel, LinearLayout.LayoutParams(-2, dp(44)).apply { marginEnd = dp(8) })
        lateinit var toggle: Button
        fun stop() {
            if (listening) {
                listening = false; orb.setListening(false)
                toggle.isEnabled = false
                recognizer?.stopListening(); status.text = "Finishing…"
            }
        }
        fun start() {
            if (!SpeechRecognizer.isRecognitionAvailable(activity)) {
                status.text = "Speech recognition is unavailable on this device."; return
            }
            try {
                if (recognizer == null) recognizer = SpeechRecognizer.createSpeechRecognizer(activity)
                recognizer?.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        status.text = "Listening…"; orb.setListening(true)
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() { orb.setListening(false) }
                    override fun onError(error: Int) {
                        listening = false; orb.setListening(false); toggle.isEnabled = true; toggle.text = "Start again"
                        status.text = when (error) {
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Try again."
                            else -> "Speech recognition failed. Try again."
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        listening = false; orb.setListening(false); toggle.isEnabled = true
                        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!text.isNullOrBlank()) {
                            transcript = text; status.text = text; toggle.text = "Use text"
                        } else { status.text = "No speech detected."; toggle.text = "Start again" }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { status.text = it }
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                transcript = ""; listening = true; toggle.text = "Stop"; status.text = "Listening…"
                orb.setListening(true)
                recognizer?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                })
            } catch (_: Exception) {
                listening = false; orb.setListening(false); status.text = "Could not start microphone."; toggle.text = "Start again"
            }
        }
        toggle = action("Stop") {
            when {
                transcript.isNotBlank() -> { onText(transcript); window.dismiss() }
                listening -> stop()
                else -> start()
            }
        }
        actions.addView(toggle, LinearLayout.LayoutParams(-2, dp(44)))
        body.addView(actions)
        window.setContentView(body)
        window.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(.35f); addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        }
        window.setOnDismissListener { close() }
        window.show()
        val width = min(activity.resources.displayMetrics.widthPixels - dp(24), dp(420))
        window.window?.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
        start()
    }
    fun close() {
        recognizer?.cancel(); recognizer?.destroy(); recognizer = null
        listening = false; transcript = ""
        val current = dialog; dialog = null
        current?.setOnDismissListener(null)
        if (current?.isShowing == true) current.dismiss()
    }
}

/** Layered animated glass sphere with luminous flowing ribbons. */
private class VoiceOrb(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private var active = false
    private var animator: ValueAnimator? = null
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    fun setListening(value: Boolean) {
        active = value
        animator?.cancel(); animator = null
        if (value && ValueAnimator.areAnimatorsEnabled()) {
            animator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
                duration = 3000; repeatCount = ValueAnimator.INFINITE
                addUpdateListener { phase = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        invalidate()
    }
    override fun onDetachedFromWindow() { animator?.cancel(); animator = null; super.onDetachedFromWindow() }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f; val cy = height / 2f
        val r = min(width * .22f, height * .39f)
        if (r <= 0) return
        canvas.save(); canvas.translate(cx, cy)
        paint.style = Paint.Style.FILL; paint.color = Color.WHITE
        paint.shader = RadialGradient(0f, 0f, r * 1.5f,
            intArrayOf(0x776a8fff, 0x446d59ff, 0x006b5cff), floatArrayOf(0f,.65f,1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(0f, 0f, r * 1.5f, paint)
        paint.shader = LinearGradient(-r, -r, r, r,
            intArrayOf(0xffb9efff.toInt(), 0xff4985ff.toInt(), 0xff7851d9.toInt(), 0xff221c64.toInt()),
            null, Shader.TileMode.CLAMP)
        canvas.drawCircle(0f, 0f, r, paint)
        canvas.save()
        val clip = Path().apply { addCircle(0f, 0f, r, Path.Direction.CW) }
        canvas.clipPath(clip)
        for (i in 0..2) {
            val path = Path()
            for (step in 0..80) {
                val x = -r + 2 * r * step / 80f
                val y = r * ((i - 1) * .40f + .30f * sin(step / 80.0 * Math.PI * 2 + phase + i * .8).toFloat())
                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            paint.shader = LinearGradient(-r, 0f, r, 0f,
                intArrayOf(0x0044e5ff, 0xffaaf5ff.toInt(), 0xffd3a4ff.toInt(), 0x00785cff),
                null, Shader.TileMode.CLAMP)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = r * (.07f + i * .018f)
            paint.strokeCap = Paint.Cap.ROUND
            canvas.drawPath(path, paint)
        }
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(-r * .38f, -r * .48f, r * .8f,
            0x99ffffff.toInt(), 0x00ffffff, Shader.TileMode.CLAMP)
        canvas.drawCircle(0f, 0f, r, paint)
        canvas.restore()
        paint.shader = null; paint.style = Paint.Style.STROKE; paint.strokeWidth = r * .025f
        paint.color = 0x99c2d8ff.toInt(); canvas.drawCircle(0f, 0f, r, paint)
        paint.style = Paint.Style.FILL
        if (active) for (i in 0..3) {
            val x = r * (1.45f + i * .22f)
            val h = r * (.10f + .14f * kotlin.math.abs(cos(phase.toDouble() + i).toFloat()))
            paint.color = 0xff9abaff.toInt()
            canvas.drawRoundRect(x, -h, x + r * .045f, h, r * .03f, r * .03f, paint)
            canvas.drawRoundRect(-x - r * .045f, -h, -x, h, r * .03f, r * .03f, paint)
        }
        canvas.restore()
    }
}
