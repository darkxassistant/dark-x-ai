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

/** Floating Dual Wave crystal voice surface; the window itself stays transparent. */
class VoicePopup(private val activity: Activity, private val onText: (String) -> Unit) {
    private fun dp(n: Int) = (n * activity.resources.displayMetrics.density).toInt()
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var transcript = ""
    private var dialog: Dialog? = null
    private var statusLabel: TextView? = null
    private var orbView: VoiceOrb? = null
    private var actionButton: Button? = null

    fun show() {
        if (dialog?.isShowing == true) return
        val window = Dialog(activity)
        window.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog = window
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(8), dp(16), dp(18))
            setBackgroundColor(Color.TRANSPARENT)
        }
        val orb = VoiceOrb(activity)
        orbView = orb
        val orbHeight = 116
        body.addView(orb, LinearLayout.LayoutParams(dp(150), dp(orbHeight)))
        val title = TextView(activity).apply {
            text = "DARK X AI"; textSize = 10f; gravity = Gravity.CENTER
            setTextColor(0xff8da9d4.toInt()); letterSpacing = .22f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        body.addView(title)
        val status = TextView(activity).apply {
            text = "Ready when you are"; textSize = 16f; gravity = Gravity.CENTER
            setTextColor(0xffedf2ff.toInt()); setPadding(0, dp(2), 0, dp(3))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        statusLabel = status
        body.addView(status)
        val actions = LinearLayout(activity).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) }
        fun action(label: String, click: () -> Unit) = Button(activity).apply {
            text = label; isAllCaps = false; setTextColor(0xffedf2ff.toInt())
            background = GradientDrawable().apply {
                setColor(0xff182943.toInt()); cornerRadius = dp(22).toFloat()
                setStroke(dp(1), 0xff668fce.toInt())
            }
            setOnClickListener { click() }
        }
        val cancel = action("Close") { window.dismiss() }
        actions.addView(cancel, LinearLayout.LayoutParams(-2, dp(40)).apply { marginEnd = dp(10) })
        lateinit var toggle: Button
        fun stop() {
            if (listening) {
                listening = false; orb.setListening(false)
                toggle.isEnabled = false; recognizer?.stopListening(); status.text = "Finishing…"
            }
        }
        fun start() {
            if (!SpeechRecognizer.isRecognitionAvailable(activity)) {
                status.text = "Speech recognition is unavailable."; return
            }
            try {
                if (recognizer == null) recognizer = SpeechRecognizer.createSpeechRecognizer(activity)
                recognizer?.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { status.text = "Listening…"; orb.setListening(true) }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() { orb.setListening(false) }
                    override fun onError(error: Int) {
                        listening = false; orb.setListening(false); toggle.isEnabled = true; toggle.text = "Try again"
                        status.text = if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
                            "Microphone permission is required." else "Could not hear that. Try again."
                    }
                    override fun onResults(results: Bundle?) {
                        listening = false; orb.setListening(false); toggle.isEnabled = true
                        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!text.isNullOrBlank()) {
                            val normalized = text.trim().lowercase(java.util.Locale.ROOT)
                            val stopPhrases = setOf(
                                "ok thanks", "okay thanks", "thanks", "thank you",
                                "বন্ধ করো", "বন্ধ করুন", "ধন্যবাদ", "ঠিক আছে ধন্যবাদ"
                            )
                            if (normalized in stopPhrases) {
                                transcript = ""
                                status.text = "Voice session closed."
                                window.dismiss()
                            } else {
                                transcript = text; status.text = text; onText(text); window.dismiss()
                            }
                        } else { status.text = "No speech detected."; toggle.text = "Try again" }
                    }
                    override fun onPartialResults(partialResults: Bundle?) {
                        partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { status.text = it }
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                transcript = ""; listening = true; toggle.text = "Stop"; status.text = "Listening…"; orb.setListening(true)
                recognizer?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                })
            } catch (_: Exception) {
                listening = false; orb.setListening(false); status.text = "Could not start microphone."; toggle.text = "Try again"
            }
        }
        toggle = action("Stop") {
            when { transcript.isNotBlank() -> { onText(transcript); window.dismiss() }; listening -> stop(); else -> start() }
        }
        actionButton = toggle
        actions.addView(toggle, LinearLayout.LayoutParams(-2, dp(40)))
        body.addView(actions)
        window.setContentView(body)
        window.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(.12f); addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setGravity(Gravity.BOTTOM)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        }
        window.setOnDismissListener { close() }
        window.show()
        window.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        start()
    }
    fun setAssistantState(label: String, active: Boolean) {
        statusLabel?.text = label
        orbView?.setListening(active)
        if (!active) {
            transcript = ""
            actionButton?.isEnabled = true
            actionButton?.text = "Speak again"
        }
    }
    fun close() {
        statusLabel = null; orbView = null; actionButton = null
        recognizer?.cancel(); recognizer?.destroy(); recognizer = null
        listening = false; transcript = ""
        val current = dialog; dialog = null
        current?.setOnDismissListener(null)
        if (current?.isShowing == true) current.dismiss()
    }
}

/** Animated faceted crystal with intersecting orbital ribbons and dual audio waves. */
private class VoiceOrb(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private var active = false
    private var animator: ValueAnimator? = null
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    fun setListening(value: Boolean) {
        active = value
        animator?.cancel(); animator = null
        if (ValueAnimator.areAnimatorsEnabled()) {
            animator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
                duration = if (value) 850 else 4200
                repeatCount = ValueAnimator.INFINITE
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
        val r = min(width * .27f, height * .34f)
        if (r <= 0) return
        canvas.save(); canvas.translate(cx, cy)
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(0f, 0f, r * 1.65f,
            intArrayOf(0x554aaaff, 0x223f6dff, 0x004f48ff), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(0f, 0f, r * 1.65f, paint)
        paint.shader = null; paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(1.2f)
        paint.color = 0x9988dfff.toInt()
        canvas.save(); canvas.rotate(phase * 28f)
        canvas.drawOval(-r * 1.62f, -r * .48f, r * 1.62f, r * .48f, paint)
        paint.color = 0x997f78ff.toInt(); canvas.rotate(65f)
        canvas.drawOval(-r * 1.62f, -r * .48f, r * 1.62f, r * .48f, paint)
        canvas.restore()
        val path = Path().apply {
            moveTo(0f, -r); lineTo(r * .78f, -r * .55f); lineTo(r, 0f)
            lineTo(r * .68f, r * .72f); lineTo(0f, r); lineTo(-r * .76f, r * .68f)
            lineTo(-r, 0f); lineTo(-r * .72f, -r * .66f); close()
        }
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(-r, -r, r, r,
            intArrayOf(0xff9cecff.toInt(), 0xff286fd1.toInt(), 0xff4b319e.toInt(), 0xffb48aff.toInt()),
            null, Shader.TileMode.CLAMP)
        canvas.drawPath(path, paint)
        canvas.save(); canvas.clipPath(path)
        val center = Path().apply { moveTo(0f, 0f); lineTo(0f, -r); lineTo(r * .78f, -r * .55f); close() }
        paint.shader = LinearGradient(0f, -r, r, 0f, 0x99e8ffff.toInt(), 0x224d8dff, Shader.TileMode.CLAMP)
        canvas.drawPath(center, paint)
        val facets = listOf(
            floatArrayOf(0f,0f,r*.78f,-r*.55f,r,0f),
            floatArrayOf(0f,0f,r,r*.0f,r*.68f,r*.72f),
            floatArrayOf(0f,0f,r*.68f,r*.72f,0f,r),
            floatArrayOf(0f,0f,0f,r,-r*.76f,r*.68f),
            floatArrayOf(0f,0f,-r*.76f,r*.68f,-r,0f),
            floatArrayOf(0f,0f,-r,0f,-r*.72f,-r*.66f)
        )
        facets.forEachIndexed { index, pts ->
            val facet = Path().apply { moveTo(pts[0],pts[1]); lineTo(pts[2],pts[3]); lineTo(pts[4],pts[5]); close() }
            paint.shader = null; paint.color = if (index % 2 == 0) 0x334deaff else 0x557e6dff
            canvas.drawPath(facet, paint)
        }
        paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(1f); paint.color = 0x88d5f7ff.toInt()
        canvas.drawPath(path, paint); canvas.restore()
        paint.shader = null; paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(2f)
        paint.color = 0xff8edfff.toInt()
        val bars = 5
        for (i in 0 until bars) {
            val h = r * (.12f + .17f * kotlin.math.abs(sin(phase + i * .9f)))
            val x = r * (1.2f + i * .12f)
            canvas.drawLine(x, -h, x, h, paint)
            canvas.drawLine(-x, -h, -x, h, paint)
        }
        canvas.restore()
    }
    private fun dp(value: Float) = value * resources.displayMetrics.density
}