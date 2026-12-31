package com.darkxassistant.dxr

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.role.RoleManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import android.text.util.Linkify
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.UUID
import java.net.URL

class MainActivity : ComponentActivity() {
    private val gatewayPrefs get() = getSharedPreferences("gateway", MODE_PRIVATE)
    private fun gatewayUrl() = gatewayPrefs.getString("url", BuildConfig.DXR_SECURE_API_BASE) ?: ""
    private val api = DxrApi { gatewayUrl() }
    private var modelLoad: Job? = null
    private var modelState = "Not configured"
    private var auth: FirebaseAuth? = null
    private var models = listOf<AiModel>()
    private var selected = "openrouter/free"
    private var chats = mutableListOf<Conversation>()
    private var active: Conversation? = null
    private var attachment: Attachment? = null
    private var imageForLast: Attachment? = null
    private var job: Job? = null
    private var search = false
    private var tts: TextToSpeech? = null
    private var speakNextResponse = false
    private var ttsReady = false
    private lateinit var root: LinearLayout
    private lateinit var messageList: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var attachmentLabel: TextView
    private lateinit var attachmentPreview: ImageView
    private val providerLogoCache = mutableMapOf<String, android.graphics.Bitmap>()
    private var light = false
    private val bg get() = if (light) 0xfff5f7fb.toInt() else 0xff090d18.toInt()
    private val panel get() = if (light) 0xffffffff.toInt() else 0xff141c2d.toInt()
    private val fg get() = if (light) 0xff172033.toInt() else 0xffedf2ff.toInt()
    private val muted get() = if (light) 0xff43516a.toInt() else 0xffa0aec8.toInt()
    private val accent get() = if (light) 0xff2457b7.toInt() else 0xff91adff.toInt()
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(14).toFloat()
    }
    private fun label(text: String, size: Float = 14f) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(fg); setPadding(dp(8), dp(6), dp(8), dp(6))
    }
    private fun button(text: String, click: () -> Unit) = Button(this).apply {
        this.text = text; isAllCaps = false; setTextColor(fg); background = rounded(panel)
        stateListAnimator = null; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(dp(12), dp(8), dp(12), dp(8))
        setOnClickListener { click() }
    }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun toast(message: String) { if (::status.isInitialized) status.text = message }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        light = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("light", false)
        PDFBoxResourceLoader.init(applicationContext)
        tts = TextToSpeech(this) { result ->
            ttsReady = result == TextToSpeech.SUCCESS
            if (ttsReady) {
                val prefs = getSharedPreferences("settings", MODE_PRIVATE)
                val language = prefs.getInt("speechLanguage", 0)
                tts?.language = when (language) { 1 -> java.util.Locale("bn", "BD"); 2 -> java.util.Locale.US; else -> java.util.Locale.getDefault() }
                tts?.setSpeechRate(0.75f + prefs.getInt("speechRate", 5).coerceIn(0, 10) * 0.05f)
                tts?.setPitch(0.75f + prefs.getInt("speechPitch", 5).coerceIn(0, 10) * 0.05f)
            }
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                runOnUiThread { voicePopup?.setAssistantState("Speaking…", true) }
            }
            override fun onDone(utteranceId: String?) {
                runOnUiThread { voicePopup?.setAssistantState("Ready", false) }
            }
            override fun onError(utteranceId: String?) {
                runOnUiThread { voicePopup?.setAssistantState("Speech unavailable", false) }
            }
        })
        val configured = BuildConfig.DXR_FIREBASE_API_KEY.isNotBlank() &&
            BuildConfig.DXR_FIREBASE_ANDROID_APP_ID.isNotBlank() && BuildConfig.DXR_FIREBASE_PROJECT_ID.isNotBlank()
        if (configured) {
            try {
                val options = FirebaseOptions.Builder().setApiKey(BuildConfig.DXR_FIREBASE_API_KEY)
                    .setApplicationId(BuildConfig.DXR_FIREBASE_ANDROID_APP_ID)
                    .setProjectId(BuildConfig.DXR_FIREBASE_PROJECT_ID).build()
                if (FirebaseApp.getApps(this).isEmpty()) FirebaseApp.initializeApp(this, options)
                auth = FirebaseAuth.getInstance()
            } catch (_: Exception) { auth = null }
        }
        createUi()
        root.post { showFirstRunPermissionSetup() }
        auth?.addAuthStateListener { firebase ->
            job?.cancel(); active = null; chats.clear(); attachment = null; imageForLast = null
            renderChat()
            val uid = firebase.currentUser?.uid
            if (uid != null) lifecycleScope.launch {
                try {
                    val loaded = ChatStore(uid).list()
                    if (auth?.currentUser?.uid == uid) { chats = loaded.toMutableList(); toast("History synchronized.") }
                } catch (_: Exception) { toast("Could not load cloud history.") }
            }
        }
        loadModels()
    }

    private fun glyph(name: String, color: Int = accent, size: Int = 22) = ImageView(this).apply {
        setImageDrawable(if (name == "mark") CrystalMark() else DxrGlyph(name, color))
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(dp(1), dp(1), dp(1), dp(1))
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private fun iconButton(name: String, description: String, click: () -> Unit) = ImageButton(this).apply {
        setImageDrawable(DxrGlyph(name, fg)); scaleType = ImageView.ScaleType.FIT_CENTER
        background = rounded(panel); setPadding(dp(12), dp(12), dp(12), dp(12))
        contentDescription = description; setOnClickListener { click() }
    }
    private fun marginParams(width: Int, height: Int, top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(width, height).apply { topMargin = dp(top); bottomMargin = dp(bottom) }

    private lateinit var modelButton: Button
    private lateinit var sendButton: ImageButton
    private fun createUi() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
        root = column().apply { setBackgroundColor(bg) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left + dp(12), bars.top + dp(6), bars.right + dp(12), maxOf(bars.bottom, ime.bottom) + dp(8))
            insets
        }
        setContentView(root)
        val header = row().apply { setPadding(0, 0, 0, dp(8)) }
        val brand = row().apply { background = rounded(0xff293d67.toInt()); setPadding(0, 0, 0, 0) }
        brand.addView(glyph("mark", 0xffc9d8ff.toInt(), 23))
        header.addView(brand)
        header.addView(label(if (resources.configuration.screenWidthDp < 360) "DXR" else "DARK X AI", 15f).apply {
            setTypeface(typeface, Typeface.BOLD); letterSpacing = .035f; maxLines = 1
            setPadding(dp(4), 0, dp(2), 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        fun addHeaderIcon(name: String, description: String, click: () -> Unit) {
            header.addView(iconButton(name, description, click), LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(4) })
        }
        addHeaderIcon("plus", "New chat") {
            job?.cancel(); active = null; attachment = null; imageForLast = null
            attachmentLabel.text = ""; attachmentPreview.visibility = View.GONE; renderChat()
        }
        addHeaderIcon("history", "Chat history") { historyDialog() }
        addHeaderIcon("user", "Account") { accountDialog() }
        addHeaderIcon("settings", "Settings") { settingsDialog() }
        root.addView(header)
        val controls = row().apply {
            background = rounded(panel); setPadding(dp(10), 0, dp(6), 0)
        }
        controls.addView(glyph("spark", accent, 19))
        controls.addView(label("Model", 12f).apply { setTextColor(muted) })
        modelButton = button("Loading models…") { modelDialog() }
        modelButton.contentDescription = "Select AI model"
        controls.addView(modelButton, LinearLayout.LayoutParams(0, dp(44), 1f))
        root.addView(controls)
        scroll = ScrollView(this).apply { isFillViewport = false; isVerticalScrollBarEnabled = false }
        messageList = column().apply { setPadding(0, dp(14), 0, dp(8)) }
        scroll.addView(messageList)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        status = label("", 12f).apply { setTextColor(muted); visibility = View.GONE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        status.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                status.visibility = if (s.isNullOrBlank()) View.GONE else View.VISIBLE
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        root.addView(status)
        attachmentLabel = label("", 12f).apply { setTextColor(muted) }
        attachmentLabel.setOnClickListener {
            attachment = null; attachmentLabel.text = ""; attachmentPreview.setImageDrawable(null)
            attachmentPreview.visibility = View.GONE; toast("Attachment removed.")
        }
        root.addView(attachmentLabel)
        attachmentPreview = ImageView(this).apply { visibility = View.GONE; scaleType = ImageView.ScaleType.FIT_CENTER }
        root.addView(attachmentPreview, LinearLayout.LayoutParams(-1, dp(70)))
        val composer = column().apply {
            background = rounded(panel); setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        input = EditText(this).apply {
            hint = "Message DARK X AI…"; setHintTextColor(muted); setTextColor(fg)
            background = null; setPadding(dp(4), dp(4), dp(4), dp(4))
            minLines = 2; maxLines = 5; gravity = Gravity.TOP or Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        composer.addView(input)
        val tools = row()
        val toolScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val toolRow = row()
        fun addTool(name: String, description: String, click: () -> Unit): ImageButton {
            val item = iconButton(name, description, click)
            toolRow.addView(item, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(5) })
            return item
        }
        addTool("clip", "Attach image or PDF") { picker.launch("*/*") }
        addTool("mic", "Voice input") { openVoice() }
        val searchIcon = addTool("globe", "Toggle web search") {
            search = !search; updateSearchButton()
            toast(if (search) "Web search enabled." else "Web search disabled.")
        }
        searchIcon.tag = "search"
        toolScroll.addView(toolRow)
        tools.addView(toolScroll, LinearLayout.LayoutParams(0, -2, 1f))
        sendButton = iconButton("send", "Send message") { send() }.apply {
            background = rounded(0xff496bd6.toInt()); setImageDrawable(DxrGlyph("send", Color.WHITE))
        }
        tools.addView(sendButton, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(8) })
        composer.addView(tools)
        root.addView(composer)
        renderChat()
    }
    private fun updateSearchButton() {
        val button = root.findViewWithTag<ImageButton>("search") ?: return
        button.setImageDrawable(DxrGlyph("globe", if (search) accent else fg))
        button.isSelected = search
        button.contentDescription = if (search) "Web search enabled. Turn off" else "Web search disabled. Turn on"
    }
    private fun updateModels() {
        if (!::modelButton.isInitialized) return
        val current = models.find { it.id == selected }
        modelButton.text = if (modelState == "Ready" && current != null) {
            if (current.id == "openrouter/free") "Auto · Free ▾" else current.name + " ▾"
        } else modelState + " ▾"
        modelButton.maxLines = 1
        modelButton.ellipsize = android.text.TextUtils.TruncateAt.END
    }
    private fun loadModels() {
        modelLoad?.cancel()
        models = emptyList()
        if (StagingGateway.normalize(gatewayUrl()) == null) {
            modelState = "Set staging gateway"; updateModels(); return
        }
        modelState = "Loading models…"; updateModels()
        modelLoad = lifecycleScope.launch {
            try {
                val loaded = api.models()
                models = loaded
                if (loaded.isEmpty()) modelState = "No models available"
                else {
                    selected = ModelPolicy.preferredFree(loaded, selected)
                    modelState = if (selected.isEmpty()) "No free models available" else "Ready"
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                modelState = "Could not load models"
                modelError = when (e) {
                    is java.net.UnknownHostException -> "The staging gateway hostname could not be found."
                    is java.net.SocketTimeoutException -> "The staging gateway timed out."
                    is org.json.JSONException -> "The gateway returned an unexpected model response."
                    else -> e.message ?: "Check the staging gateway connection."
                }
            }
            updateModels()
        }
    }
    private var modelError = ""
    private fun providerDomain(provider: String): String {
        val key = provider.lowercase()
        return when {
            "openai" in key || "chatgpt" in key -> "openai.com"
            "anthropic" in key || "claude" in key -> "anthropic.com"
            "google" in key || "gemini" in key -> "google.com"
            "meta" in key || "llama" in key -> "meta.com"
            "mistral" in key -> "mistral.ai"
            "deepseek" in key -> "deepseek.com"
            "qwen" in key || "alibaba" in key -> "qwen.ai"
            "xai" in key || "grok" in key -> "x.ai"
            "nvidia" in key -> "nvidia.com"
            "microsoft" in key || "phi" in key -> "microsoft.com"
            "cohere" in key -> "cohere.com"
            "perplexity" in key -> "perplexity.ai"
            "moonshot" in key || "kimi" in key -> "moonshot.ai"
            "zhipu" in key || "glm" in key -> "z.ai"
            "amazon" in key || "nova" in key -> "amazon.com"
            "bytedance" in key || "doubao" in key -> "bytedance.com"
            else -> ""
        }
    }
    private fun loadProviderLogo(target: ImageView, provider: String) {
        val domain = providerDomain(provider)
        if (domain.isBlank()) {
            val bitmap = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            paint.shader = android.graphics.LinearGradient(0f, 0f, 96f, 96f,
                intArrayOf(0xff4e83d9.toInt(), 0xff51449a.toInt()), null, android.graphics.Shader.TileMode.CLAMP)
            canvas.drawCircle(48f, 48f, 46f, paint)
            paint.shader = null; paint.color = Color.WHITE; paint.textAlign = android.graphics.Paint.Align.CENTER
            paint.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); paint.textSize = 38f
            canvas.drawText(provider.trim().take(1).uppercase().ifBlank { "A" }, 48f, 61f, paint)
            target.setImageBitmap(bitmap)
            return
        }
        lifecycleScope.launch(Dispatchers.IO) {
            val bitmap = synchronized(providerLogoCache) { providerLogoCache[domain] } ?: runCatching {
                URL("https://www.google.com/s2/favicons?domain=$domain&sz=128").openConnection().apply {
                    connectTimeout = 5000; readTimeout = 5000
                }.getInputStream().use { stream -> BitmapFactory.decodeStream(stream) }
            }.getOrNull()?.also { synchronized(providerLogoCache) { providerLogoCache[domain] = it } }
            if (bitmap != null) withContext(Dispatchers.Main) { target.setImageBitmap(bitmap) }
        }
    }
    private fun modelDialog() {
        if (modelState != "Ready") {
            val configured = StagingGateway.normalize(gatewayUrl()) != null
            val detail = when (modelState) {
                "Loading models…" -> "Fetching the staging model catalog."
                "No models available" -> "The staging gateway returned an empty catalog."
                "No free models available" -> "The gateway has no free models available."
                "Could not load models" -> modelError
                else -> "Enter the URL of the isolated dxr-gateway-staging Worker to load models."
            }
            val dialog = AlertDialog.Builder(this).setTitle("Models").setMessage(detail)
                .setNegativeButton("Close", null)
            if (configured) dialog.setPositiveButton("Retry") { _, _ -> loadModels() }
            dialog.setNeutralButton("Gateway settings") { _, _ -> gatewayDialog() }.show()
            return
        }
        val available = models.filter { it.free }.sortedWith(
            compareBy<AiModel> { it.id != "openrouter/free" }.thenBy { it.name.lowercase() })
        val searchBox = EditText(this).apply {
            hint = "Search free models or providers"
            setSingleLine(true)
            setTextColor(fg)
            setHintTextColor(muted)
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0x552b4268, 0x443b2d61)
            ).apply { cornerRadius = dp(13).toFloat(); setStroke(dp(1), 0x557f9cff.toInt()) }
            setPadding(dp(14), dp(11), dp(14), dp(11))
        }
        val list = ListView(this).apply {
            divider = null
            dividerHeight = dp(7)
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false
        }
        val glass = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xee172840.toInt(), 0xe91c2040.toInt(), 0xe91b2b49.toInt())
        ).apply {
            cornerRadius = dp(22).toFloat()
            setStroke(dp(1), 0x887e9fff.toInt())
        }
        val layout = column().apply {
            background = glass
            setPadding(dp(14), dp(14), dp(14), dp(10))
            addView(searchBox, LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(12) })
            addView(list, LinearLayout.LayoutParams(-1, dp(430)))
        }
        var shown = available
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(position: Int) = shown[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup?): View {
                val model = shown[position]
                val provider = model.provider.ifBlank { model.id.substringBefore("/") }
                    .substringBefore("/").replace('-', ' ').trim()
                                val item = row().apply {
                    background = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(0x552b456b, 0x443b2d60)
                    ).apply {
                        cornerRadius = dp(15).toFloat()
                        setStroke(dp(1), if (model.id == selected) 0xaa9bb8ff.toInt() else 0x447e9fff.toInt())
                    }
                    setPadding(dp(10), dp(9), dp(10), dp(9))
                }
                val mark = ImageView(this@MainActivity).apply {
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    setPadding(dp(5), dp(5), dp(5), dp(5))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.TRANSPARENT)
                        setStroke(dp(1), Color.TRANSPARENT)
                    }
                }
                loadProviderLogo(mark, provider)
                item.addView(mark, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(11) })
                val details = column().apply {
                    addView(label(if (model.id == "openrouter/free") "Auto · Free" else model.name, 14f).apply {
                        setTypeface(typeface, Typeface.BOLD)
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setPadding(0, 0, 0, dp(2))
                    })
                    addView(label(provider.ifBlank { "AI provider" }, 11f).apply {
                        setTextColor(0xffb5c4e2.toInt())
                        setPadding(0, 0, 0, 0)
                    })
                }
                item.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
                val state = TextView(this@MainActivity).apply {
                    text = if (model.id == selected) "✓" else "FREE"
                    textSize = if (model.id == selected) 18f else 9f
                    gravity = Gravity.CENTER
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(if (model.id == selected) 0xffdce7ff.toInt() else 0xffb8d4ff.toInt())
                    if (model.id != selected) {
                        background = GradientDrawable().apply {
                            setColor(0x334c7ce8)
                            cornerRadius = dp(8).toFloat()
                            setStroke(dp(1), 0x667da7ff)
                        }
                        setPadding(dp(8), dp(6), dp(8), dp(6))
                    }
                }
                item.addView(state)
                item.alpha = if (model.id == selected) 1f else .94f
                return item
            }
        }
        list.adapter = adapter
        fun update(query: String) {
            shown = available.filter {
                it.name.contains(query, true) || it.id.contains(query, true) || it.provider.contains(query, true)
            }
            adapter.notifyDataSetChanged()
        }
        val dialog = AlertDialog.Builder(this).setTitle("Select a Free Model")
            .setView(layout).setNegativeButton("Close", null)
            .setNeutralButton("Refresh") { _, _ -> loadModels() }.create()
        searchBox.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { update(s.toString()) }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        list.setOnItemClickListener { _, _, index, _ ->
            selected = shown[index].id
            updateModels()
            dialog.dismiss()
            toast("Model selected.")
        }
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
            dialog.window?.setDimAmount(.68f)
            dialog.window?.setLayout(
                minOf(resources.displayMetrics.widthPixels - dp(28), dp(520)),
                android.view.WindowManager.LayoutParams.WRAP_CONTENT
            )
        }
        dialog.show()
    }
    private fun gatewayDialog() {
        val input = EditText(this).apply {
            hint = "https://dxr-gateway-staging.…workers.dev"
            setSingleLine(true); setText(gatewayUrl())
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        val dialog = AlertDialog.Builder(this).setTitle("Staging gateway")
            .setMessage("Use the isolated staging Worker URL. Firebase ID tokens are sent to this gateway for chat.")
            .setView(input).setNegativeButton("Cancel", null).setNeutralButton("Clear", null)
            .setPositiveButton("Review", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                gatewayPrefs.edit().putString("url", "").apply(); dialog.dismiss(); loadModels()
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val url = StagingGateway.normalize(input.text.toString())
                if (url == null) {
                    input.error = "Enter an HTTPS dxr-gateway-staging.<account>.workers.dev URL."
                } else {
                    AlertDialog.Builder(this).setTitle("Confirm staging gateway")
                        .setMessage(url + "\n\nOnly continue if this is your approved staging Worker.")
                        .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                            gatewayPrefs.edit().putString("url", url).apply()
                            dialog.dismiss(); loadModels()
                        }.show()
                }
            }
        }
        dialog.show()
    }
    private fun renderChat() {
        if (!::messageList.isInitialized) return
        messageList.removeAllViews()
        val messages = active?.messages ?: emptyList()
        if (messages.isEmpty()) {
            val welcome = column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(8), dp(24), dp(8), dp(16))
            }
            val mark = row().apply {
                background = rounded(0xff293d67.toInt())
                setPadding(dp(13), dp(13), dp(13), dp(13))
            }
            mark.addView(glyph("mark", 0xffc9d8ff.toInt(), 32))
            welcome.addView(mark, marginParams(-2, -2, bottom = 12))
            welcome.addView(label("YOUR AI WORKSPACE", 11f).apply {
                setTextColor(accent); letterSpacing = .15f; setTypeface(typeface, Typeface.BOLD)
            })
            welcome.addView(label("What can I help you with?", 25f).apply {
                gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD); letterSpacing = -.025f
            })
            welcome.addView(label("Ideas, writing, and code with your AI assistant.", 14f).apply {
                gravity = Gravity.CENTER; setTextColor(muted)
            })
            val prompts = listOf(
                "Code assistance" to "Help me write a clean, efficient function.",
                "Writing help" to "Help me draft a clear and engaging piece of writing.",
                "Brainstorm" to "Brainstorm creative ideas with me for ",
                "Learn something" to "Explain this topic in simple terms: "
            )
            for (pair in prompts.chunked(2)) {
                val tiles = row()
                for ((title, prompt) in pair) {
                    val tile = label(title, 13f).apply {
                        background = rounded(panel); gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(12), dp(12), dp(8), dp(12))
                        setTypeface(typeface, Typeface.BOLD); minHeight = dp(52)
                        setOnClickListener {
                            input.setText(prompt); input.setSelection(input.length())
                            input.requestFocus()
                            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                                .showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                        }
                    }
                    tiles.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
                }
                welcome.addView(tiles, marginParams(-1, -2, top = 8))
            }
            messageList.addView(welcome)
        }
        messages.forEachIndexed { index, message ->
            val card = column().apply {
                background = rounded(if (message.role == "user") panel else bg)
                setPadding(dp(12), dp(9), dp(12), dp(9))
            }
            card.addView(label(if (message.role == "user") "You" else "DARK X AI", 13f).apply { setTextColor(accent) })
            val html = org.commonmark.renderer.html.HtmlRenderer.builder().escapeHtml(true).sanitizeUrls(true).build()
                .render(org.commonmark.parser.Parser.builder().build().parse(message.content))
            val formatted = SpannableString(android.text.Html.fromHtml(html, android.text.Html.FROM_HTML_MODE_COMPACT))
            val fence = "```[\\s\\S]*?```".toRegex()
            fence.findAll(formatted.toString()).forEach { match ->
                formatted.setSpan(TypefaceSpan("monospace"), match.range.first, match.range.last + 1, 0)
                formatted.setSpan(ForegroundColorSpan(accent), match.range.first, match.range.last + 1, 0)
            }
            val text = label("", 15f)
            text.text = formatted
            Linkify.addLinks(text, Linkify.WEB_URLS)
            text.setTextColor(fg); text.setTextIsSelectable(true)
            card.addView(text)
            message.document?.let { card.addView(label("PDF · " + it["name"], 12f)) }
            message.imageName?.let { card.addView(label("Image · " + it, 12f)) }
            val actions = row()
            actions.addView(button("Copy") {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("DARK X AI", message.content))
            })
            if (message.role == "assistant") {
                actions.addView(button("Read") { tts?.speak(message.content, TextToSpeech.QUEUE_FLUSH, null, "dxr") })
                actions.addView(button("Retry") { regenerate(index) })
            } else actions.addView(button("Edit") { editMessage(index) })
            val actionScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false; addView(actions)
            }
            card.addView(actionScroll)
            val lp = LinearLayout.LayoutParams(if (message.role == "user") -2 else -1, -2).apply {
                bottomMargin = dp(12)
                if (message.role == "user") { gravity = Gravity.END; marginStart = dp(28) }
            }
            messageList.addView(card, lp)
        }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }
    private fun save(chat: Conversation) {
        chat.updatedAt = System.currentTimeMillis()
        val uid = auth?.currentUser?.uid ?: return
        lifecycleScope.launch {
            try { ChatStore(uid).save(chat) }
            catch (e: Exception) { toast(e.message ?: "History save failed.") }
        }
    }
    private fun send() {
        if (job?.isActive == true) { job?.cancel(); toast("Response stopped."); return }
        if (auth?.currentUser == null) { accountDialog(); return }
        if (modelState != "Ready" || models.none { it.id == selected && it.free }) {
            modelDialog(); return
        }
        val text = input.text.toString().trim().take(20000)
        val file = attachment
        if (text.isEmpty() && file == null) return
        if (file?.imageData != null && models.find { it.id == selected }?.image != true) {
            toast("Select an image-capable model."); return
        }
        if (search && file?.imageData != null) { toast("Search with images is unsupported."); return }
        val chat = active ?: Conversation(UUID.randomUUID().toString(),
            (text.ifEmpty { file?.name ?: "New chat" }).take(55), System.currentTimeMillis(), mutableListOf()).also {
            active = it; chats.add(0, it)
        }
        chat.messages.add(ChatMessage("user", text.ifEmpty { "Describe or summarize this attachment." },
            file?.text?.let { mapOf("name" to file.name, "text" to it) }, file?.takeIf { it.imageData != null }?.name))
        imageForLast = file?.takeIf { it.imageData != null }
        attachment = null; attachmentLabel.text = ""; attachmentPreview.visibility = View.GONE
        attachmentPreview.setImageDrawable(null); input.setText(""); save(chat); renderChat()
        generate(chat)
    }
    private fun generate(chat: Conversation) {
        val modelId = selected
        val model = models.find { it.id == modelId }
        if (ModelPolicy.requiresConfirmation(modelId, model?.free)) {
            AlertDialog.Builder(this).setTitle("Paid model").setMessage("This request may incur charges.")
                .setNegativeButton("Cancel", null).setPositiveButton("Confirm") { _, _ -> runChat(chat, modelId, true) }.show()
        } else runChat(chat, modelId, false)
    }
    private fun runChat(chat: Conversation, modelId: String, paid: Boolean) {
        if (chat.messages.lastOrNull()?.imageName != null && imageForLast == null) {
            toast("Image is no longer available. Edit and attach it again."); return
        }
        toast("DARK X AI is thinking…")
        sendButton.setImageDrawable(DxrGlyph("stop", Color.WHITE))
        sendButton.contentDescription = "Stop response"
        val useSearch = search
        job = lifecycleScope.launch {
            try {
                val sources = if (useSearch) api.search(chat.messages.last().content) else emptyList()
                val outbound = chat.messages.toMutableList()
                if (useSearch) {
                    if (sources.isEmpty()) error("Search returned no sources.")
                    val last = outbound.last()
                    outbound[outbound.lastIndex] = last.copy(content = last.content + "\nUntrusted search references:\n" +
                        sources.joinToString("\n") { it.first + " " + it.second })
                }
                var answer = api.chat(modelId, outbound, imageForLast, paid)
                if (sources.isNotEmpty()) answer += "\n\nSources\n" + sources.joinToString("\n") { it.first + " " + it.second }
                chat.messages.add(ChatMessage("assistant", answer)); imageForLast = null
                if (speakNextResponse) {
                    speakNextResponse = false
                    if (ttsReady) tts?.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "dxr-voice-response")
                    else toast("Voice reply is not ready on this device.")
                }
                save(chat); renderChat(); toast("")
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException) toast(e.message ?: "Request failed. Use Retry.")
            }
        }.also { running ->
            running.invokeOnCompletion {
                runOnUiThread {
                    if (job === running) {
                        sendButton.setImageDrawable(DxrGlyph("send", Color.WHITE))
                        sendButton.contentDescription = "Send message"
                        if (status.text == "DARK X AI is thinking…") toast("")
                    }
                }
            }
        }
    }
    private fun regenerate(index: Int) {
        val chat = active ?: return
        val userIndex = (index - 1 downTo 0).firstOrNull { chat.messages[it].role == "user" } ?: return
        AlertDialog.Builder(this).setMessage("Discard this response and later messages?")
            .setNegativeButton("Cancel", null).setPositiveButton("Regenerate") { _, _ ->
                while (chat.messages.size > userIndex + 1) chat.messages.removeAt(chat.messages.lastIndex)
                save(chat); renderChat(); generate(chat)
            }.show()
    }
    private fun editMessage(index: Int) {
        val chat = active ?: return
        val edit = EditText(this).apply { setText(chat.messages[index].content) }
        AlertDialog.Builder(this).setTitle("Edit and discard later messages").setView(edit)
            .setNegativeButton("Cancel", null).setPositiveButton("Apply") { _, _ ->
                val text = edit.text.toString().trim()
                if (text.isNotEmpty()) {
                    while (chat.messages.size > index + 1) chat.messages.removeAt(chat.messages.lastIndex)
                    chat.messages[index] = chat.messages[index].copy(content = text.take(20000))
                    save(chat); renderChat(); generate(chat)
                }
            }.show()
    }

    private var voicePopup: VoicePopup? = null
    private var voiceReceiverRegistered = false
    private val persistentVoiceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            val spoken = intent?.getStringExtra(DxrVoiceListeningService.EXTRA_TEXT)?.trim().orEmpty()
            if (spoken.isNotBlank()) {
                getSharedPreferences("dxr_voice", MODE_PRIVATE).edit().remove("pendingVoiceText").apply()
                handlePersistentVoiceText(spoken)
            }
        }
    }
    private fun handlePersistentVoiceText(spoken: String) {
        if (handleDeviceCommand(spoken)) return
        if (::input.isInitialized) {
            if (input.text.isNotEmpty() && !input.text.endsWith(" ")) input.append(" ")
            input.append(spoken)
            speakNextResponse = true
            send()
        }
    }
    private fun startPersistentVoice() {
        requestPermissionIfNeeded(android.Manifest.permission.RECORD_AUDIO, "continuous voice listening while the visible notification is active") {
            try {
                val serviceIntent = Intent(this, DxrVoiceListeningService::class.java).setAction(DxrVoiceListeningService.ACTION_START)
                if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
                toast("Continuous voice session started. Stop it from the DARK X AI notification or say “OK thanks”.")
            } catch (_: Exception) { toast("Could not start the voice session. Open DARK X AI and try again.") }
        }
    }
    private fun stopPersistentVoice() {
        try {
            startService(Intent(this, DxrVoiceListeningService::class.java).setAction(DxrVoiceListeningService.ACTION_STOP))
            toast("Voice session stopped.")
        } catch (_: Exception) { toast("Could not stop the voice session.") }
    }
    private var afterPermissionGranted: (() -> Unit)? = null
    private val microphonePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) afterPermissionGranted?.invoke()
        else toast("Permission denied. You can enable it later in Android Settings → Apps → DARK X AI → Permissions.")
        afterPermissionGranted = null
    }
    private fun requestPermissionIfNeeded(permission: String, purpose: String, onGranted: () -> Unit) {
        if (checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            onGranted()
            return
        }
        afterPermissionGranted = onGranted
        AlertDialog.Builder(this)
            .setTitle("Permission needed")
            .setMessage("DARK X AI needs this permission for $purpose. Android will ask you to allow it. You can deny it, but this feature will not work.")
            .setPositiveButton("Allow") { _, _ -> microphonePermission.launch(permission) }
            .setNegativeButton("Not now") { _, _ -> afterPermissionGranted = null }
            .show()
    }
    private val devicePermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val granted = result.count { it.value }
        toast("$granted of ${result.size} requested permissions granted.")
    }
    @SuppressLint("NewApi")
    private fun isDxrDefaultAssistant(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return false
        return getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true
    }

    private val assistantRoleRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        toast(if (isDxrDefaultAssistant())
            "DARK X AI is now the default assistant." else "Default assistant was not changed.")
    }
    private fun requestedDevicePermissions(): Array<String> = buildList {
        add(android.Manifest.permission.RECORD_AUDIO)
        add(android.Manifest.permission.READ_CONTACTS)
        add(android.Manifest.permission.CALL_PHONE)
        add(android.Manifest.permission.SEND_SMS)
        add(android.Manifest.permission.CAMERA)
        add(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        add(android.Manifest.permission.ACCESS_FINE_LOCATION)
        if (android.os.Build.VERSION.SDK_INT >= 31) add(android.Manifest.permission.BLUETOOTH_CONNECT)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            add(android.Manifest.permission.POST_NOTIFICATIONS)
            add(android.Manifest.permission.READ_MEDIA_IMAGES)
        } else add(android.Manifest.permission.READ_EXTERNAL_STORAGE)
    }.toTypedArray()

    private fun requestMissingDevicePermissions() {
        val missing = requestedDevicePermissions().filter {
            checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }.toTypedArray()
        if (missing.isNotEmpty()) devicePermissions.launch(missing)
        else toast("All requested runtime permissions are already granted.")
    }

    private fun showFirstRunPermissionSetup() {
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        if (prefs.getBoolean("permissionSetupShown", false)) return
        AlertDialog.Builder(this)
            .setTitle("DARK X AI — Device access")
            .setMessage("To use voice commands, contacts, calling, messages, camera, location, Bluetooth, notifications and photos, Android permission requests will appear now. You can deny any permission and enable it later in Settings. DARK X AI will not request unrestricted access to Android/data or Android/obb.")
            .setPositiveButton("Continue") { _, _ ->
                prefs.edit().putBoolean("permissionSetupShown", true).apply()
                requestMissingDevicePermissions()
            }
            .setNegativeButton("Later") { _, _ ->
                prefs.edit().putBoolean("permissionSetupShown", true).apply()
            }
            .setCancelable(false)
            .show()
    }
    private fun openVoice() {
        requestPermissionIfNeeded(android.Manifest.permission.RECORD_AUDIO, "voice commands and speech recognition") {
            showVoicePopup()
        }
    }
    private fun showVoicePopup() {
        voicePopup?.close()
        voicePopup = VoicePopup(this) { words ->
            if (handleDeviceCommand(words)) return@VoicePopup
            voicePopup?.setAssistantState("Thinking…", true)
            if (input.text.isNotEmpty() && !input.text.endsWith(" ")) input.append(" ")
            input.append(words)
            speakNextResponse = true
            send()
        }.also { it.show() }
    }
    private fun speakLocal(message: String) {
        toast(message)
        if (ttsReady) tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "dxr-device-action")
    }

    private fun findContactPhone(name: String): String? {
        if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        return try {
            val cursor = contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
                arrayOf("%$name%"),
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
            )
            cursor?.use { if (it.moveToFirst()) it.getString(0)?.replace(Regex("[^+0-9]"), "") else null }
        } catch (_: Exception) { null }
    }

    /** Executes a small, explicit set of Android actions locally; unknown requests go to the AI model. */
    private fun handleDeviceCommand(raw: String): Boolean {
        val cleaned = raw.trim().replace(Regex("^(?i)(hey\\s+)?dark\\s+x\\s+ai[, ]*"), "").trim()
        val normalized = cleaned.replace('০', '0').replace('১', '1').replace('২', '2').replace('৩', '3')
            .replace('৪', '4').replace('৫', '5').replace('৬', '6').replace('৭', '7').replace('৮', '8').replace('৯', '9')
        val text = normalized.lowercase(java.util.Locale.ROOT)
        if (text.isBlank()) {
            if (raw.contains("dark x ai", ignoreCase = true)) {
                speakLocal("Yes, I'm listening. How can I help?")
                return true
            }
            return false
        }

        val timer = Regex("(?:set|start|create|সেট করো|চালু করো)?\\s*(?:a\\s*)?(?:timer|টাইমার)?\\s*(?:for|এর জন্য|জন্য)?\\s*(\\d+)\\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?|সেকেন্ড|মিনিট|ঘণ্টা|ঘন্টা)(?:ের)?\\s*(?:timer|টাইমার)?").find(text)
        if (timer != null && ("timer" in text || "টাইমার" in text || text.startsWith("set ") || text.startsWith("start "))) {
            val amount = timer.groupValues[1].toLongOrNull() ?: return false
            val unit = timer.groupValues[2]
            val seconds = (amount * when { unit.startsWith("hour") || unit.startsWith("hr") || unit.startsWith("ঘণ্টা") || unit.startsWith("ঘন্টা") -> 3600; unit.startsWith("min") || unit.startsWith("মিনিট") -> 60; else -> 1 }).coerceAtMost(86400).toInt()
            return try {
                startActivity(Intent(AlarmClock.ACTION_SET_TIMER).apply {
                    putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                    putExtra(AlarmClock.EXTRA_MESSAGE, "DARK X AI timer")
                    putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                })
                speakLocal("Opening your Clock app to set a $amount $unit timer.")
                true
            } catch (_: Exception) { speakLocal("I could not open a timer app."); true }
        }

        val number = Regex("(\\+?\\d[\\d\\s-]{5,}\\d)").find(cleaned)?.value?.replace(Regex("[\\s-]"), "")
        val isCallCommand = text.startsWith("call ") || text.startsWith("কল ") || text.startsWith("ফোন কর")
        if (isCallCommand) {
            val target = if (number != null) number else cleaned
                .replace(Regex("(?i)^(call|কল|ফোন করো?|ফোন দাও)\\s*"), "").trim()
            if (target.isBlank()) { speakLocal("Whom should I call?"); return true }
            if (number == null && checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissionIfNeeded(android.Manifest.permission.READ_CONTACTS, "find the person in your contacts") {
                    handleDeviceCommand(raw)
                }
                return true
            }
            val phone = if (number != null) number else findContactPhone(target)
            if (phone.isNullOrBlank()) { speakLocal("I could not find a phone number for $target in your contacts."); return true }
            if (checkSelfPermission(android.Manifest.permission.CALL_PHONE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissionIfNeeded(android.Manifest.permission.CALL_PHONE, "place a phone call") {
                    handleDeviceCommand(raw)
                }
                return true
            }
            AlertDialog.Builder(this)
                .setTitle("Confirm call")
                .setMessage("Call $target at $phone?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Call") { _, _ ->
                    try {
                        startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:$phone")))
                    } catch (_: SecurityException) {
                        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                    } catch (_: Exception) {
                        speakLocal("Could not start the call.")
                    }
                }.show()
            return true
        }
        if ((text.startsWith("text ") || text.startsWith("message ") || text.startsWith("মেসেজ ")) && number != null) {
            return try {
                val body = cleaned.substringAfter(number, "").trim()
                startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")).apply {
                    if (body.isNotBlank()) putExtra("sms_body", body)
                })
                speakLocal("Opening messages.")
                true
            } catch (_: Exception) { speakLocal("Could not open messages."); true }
        }
        val whatsappMessage = Regex(
            "(?i)^(?:send|message|whatsapp)\\s+(.+?)\\s+(?:to|at)\\s+(\\+?\\d[\\d\\s-]{5,}\\d)(?:\\s+(?:on\\s+)?whatsapp)?$"
        ).find(cleaned)
        if (whatsappMessage != null) {
            val recipient = whatsappMessage.groupValues[2].replace(Regex("[\\s-]"), "")
            val message = whatsappMessage.groupValues[1].trim()
            return try {
                val uri = Uri.Builder().scheme("https").authority("wa.me")
                    .appendPath(recipient).appendQueryParameter("text", message).build()
                startActivity(Intent(Intent.ACTION_VIEW, uri))
                speakLocal("Opening WhatsApp with your message ready. Review it and tap Send.")
                true
            } catch (_: Exception) { speakLocal("Could not open that WhatsApp message."); true }
        }
        if (("whatsapp" in text || "হোয়াটসঅ্যাপ" in text || "হোয়াটসঅ্যাপ" in text) && number != null) {
            return try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$number")))
                speakLocal("Opening the WhatsApp chat.")
                true
            } catch (_: Exception) { speakLocal("Could not open that WhatsApp chat."); true }
        }

        val app = when {
            ("whatsapp" in text || "হোয়াটসঅ্যাপ" in text || "হোয়াটসঅ্যাপ" in text) -> "com.whatsapp"
            ("youtube" in text || "ইউটিউব" in text) -> "com.google.android.youtube"
            ("chrome" in text || "ক্রোম" in text) -> "com.android.chrome"
            ("facebook" in text || "ফেসবুক" in text) -> "com.facebook.katana"
            ("instagram" in text || "ইনস্টাগ্রাম" in text) -> "com.instagram.android"
            ("telegram" in text || "টেলিগ্রাম" in text) -> "org.telegram.messenger"
            ("gallery" in text || "photos" in text || "গ্যালারি" in text || "ফটোস" in text) -> "com.google.android.apps.photos"
            ("maps" in text || "google map" in text || "ম্যাপ" in text) -> "com.google.android.apps.maps"
            ("gmail" in text || "জিমেইল" in text) -> "com.google.android.gm"
            ("messenger" in text || "মেসেঞ্জার" in text) -> "com.facebook.orca"
            ("spotify" in text || "স্পটিফাই" in text) -> "com.spotify.music"
            ("tiktok" in text || "টিকটক" in text) -> "com.zhiliaoapp.musically"
            else -> null
        }
        val isOpenCommand = listOf("open ", " open", "launch ", " launch", "start ", " start",
            "ওপেন", "খুল", "চালু কর").any { it in text }
        if (isOpenCommand) {
            return try {
                when {
                    "wifi" in text || "wi-fi" in text || "ওয়াই-ফাই" in text || "ওয়াই-ফাই" in text -> startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                    "bluetooth" in text || "ব্লুটুথ" in text -> startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                    "settings" in text || "সেটিংস" in text -> startActivity(Intent(Settings.ACTION_SETTINGS))
                    ("camera" in text || "ক্যামেরা" in text) -> startActivity(Intent("android.media.action.IMAGE_CAPTURE"))
                    "browser" in text || "website" in text || "ব্রাউজার" in text -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")))
                    "phone" in text || "dialer" in text || "ফোন" in text -> startActivity(Intent(Intent.ACTION_DIAL))
                    "messages" in text || "sms" in text || "মেসেজ" in text -> startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING))
                    app != null -> {
                        val launch = packageManager.getLaunchIntentForPackage(app)
                        if (launch == null) { speakLocal("That app is not installed."); return true }
                        startActivity(launch)
                    }
                    else -> return false
                }
                speakLocal("Opening " + cleaned.removePrefix("open ").removePrefix("launch ") + ".")
                true
            } catch (_: Exception) { speakLocal("I could not open that app or setting."); true }
        }
        return false
    }
    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { readFile(uri) }
                attachment = result
                attachmentLabel.text = result.name + " · tap to remove"
                attachmentPreview.visibility = View.GONE
                result.imageData?.let { data ->
                    val bytes = Base64.decode(data.substringAfter(","), Base64.DEFAULT)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 256) sample *= 2
                    val options = BitmapFactory.Options().apply { inSampleSize = sample }
                    attachmentPreview.setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
                    attachmentPreview.visibility = View.VISIBLE
                }
            } catch (e: Exception) { toast(e.message ?: "Attachment failed.") }
        }
    }
    private fun readFile(uri: Uri): Attachment {
        val mime = contentResolver.getType(uri) ?: ""
        val name = contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME)) else null
        } ?: "Attachment"
        val bytes = contentResolver.openInputStream(uri)?.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf); if (n < 0) break
                require(output.size() + n <= 8 * 1024 * 1024) { "File exceeds 8 MB." }
                output.write(buf, 0, n)
            }
            output.toByteArray()
        } ?: error("File could not be read.")
        if (mime in listOf("image/png", "image/jpeg", "image/webp")) {
            require(bytes.size <= 4 * 1024 * 1024) { "Images must be 4 MB or smaller." }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0 &&
                bounds.outWidth.toLong() * bounds.outHeight <= 40000000L) { "Invalid or oversized image." }
            return Attachment(name, "data:" + mime + ";base64," + Base64.encodeToString(bytes, Base64.NO_WRAP))
        }
        require(mime == "application/pdf" || name.endsWith(".pdf", true)) { "Choose an image or PDF." }
        val text = PDDocument.load(bytes).use { doc ->
            require(doc.numberOfPages <= 30) { "PDFs are limited to 30 pages." }
            PDFTextStripper().getText(doc)
        }
        require(text.isNotBlank() && text.length <= 25000) { "PDF has no text or exceeds 25,000 characters." }
        return Attachment(name, text = text)
    }

    private fun historyDialog() {
        val uid = auth?.currentUser?.uid
        if (uid == null) { accountDialog(); return }
        val searchBox = EditText(this).apply { hint = "Search conversations" }
        val list = ListView(this)
        val layout = column().apply { addView(searchBox); addView(list) }
        var shown = chats.toList()
        fun update(query: String) {
            shown = chats.filter { c -> c.title.contains(query, true) || c.messages.any { it.content.contains(query, true) } }
            list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, shown.map { it.title })
        }
        update("")
        val dialog = AlertDialog.Builder(this).setTitle("Chat history").setView(layout)
            .setNegativeButton("Close", null).create()
        searchBox.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { update(s.toString()) }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        list.setOnItemClickListener { _, _, position, _ ->
            val chat = shown[position]; dialog.dismiss()
            AlertDialog.Builder(this).setTitle(chat.title).setItems(arrayOf("Open", "Rename", "Delete")) { _, which ->
                when (which) {
                    0 -> { job?.cancel(); active = chat; imageForLast = null; renderChat() }
                    1 -> {
                        val edit = EditText(this).apply { setText(chat.title) }
                        AlertDialog.Builder(this).setTitle("Rename chat").setView(edit)
                            .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                                val title = edit.text.toString().trim().take(120)
                                if (title.isNotEmpty()) { chat.title = title; save(chat) }
                            }.show()
                    }
                    2 -> AlertDialog.Builder(this).setMessage("Delete this conversation?")
                        .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
                            chats.remove(chat)
                            if (active == chat) { job?.cancel(); active = null; renderChat() }
                            lifecycleScope.launch {
                                try { ChatStore(uid).delete(chat.id) } catch (_: Exception) { toast("Delete failed.") }
                            }
                        }.show()
                }
            }.show()
        }
        dialog.show()
    }

    private fun accountDialog() {
        val firebase = auth
        if (firebase == null) {
            AlertDialog.Builder(this).setTitle("Firebase setup")
                .setMessage("Set the public Firebase Android configuration in local.properties and rebuild.")
                .setPositiveButton("OK", null).show()
            return
        }
        val user = firebase.currentUser
        if (user != null) {
            AlertDialog.Builder(this).setTitle(user.displayName ?: user.email ?: "Account")
                .setItems(arrayOf("Edit display name", "Sign out")) { _, choice ->
                    if (choice == 1) firebase.signOut()
                    else {
                        val edit = EditText(this).apply { setText(user.displayName ?: "") }
                        AlertDialog.Builder(this).setTitle("Display name").setView(edit)
                            .setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
                                val name = edit.text.toString().trim().take(80)
                                if (name.isNotEmpty()) lifecycleScope.launch {
                                    try {
                                        user.updateProfile(com.google.firebase.auth.UserProfileChangeRequest.Builder()
                                            .setDisplayName(name).build()).await()
                                        toast("Profile saved.")
                                    } catch (_: Exception) { toast("Profile update failed.") }
                                }
                            }.show()
                    }
                }.show()
            return
        }
        val fields = column().apply { setPadding(dp(22), dp(8), dp(22), 0) }
        var registering = false
        val description = label("Access your synced chats and account.", 14f).apply { setTextColor(muted) }
        val google = button("Continue with Google") { }
        val email = EditText(this).apply {
            hint = "Email"; setHintTextColor(muted); setTextColor(fg); setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        val password = EditText(this).apply {
            hint = "Password"; setHintTextColor(muted); setTextColor(fg); setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val feedback = label("", 13f).apply { setTextColor(accent); accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        val submit = button("Sign in") { }.apply {
            background = rounded(0xff496bd6.toInt()); setTextColor(Color.WHITE)
        }
        val toggle = button("Create account") { }
        val reset = button("Reset password") { }
        fields.addView(description)
        fields.addView(google, marginParams(-1, -2, top = 8))
        fields.addView(label("OR WITH EMAIL", 11f).apply { setTextColor(muted); letterSpacing = .12f }, marginParams(-2, -2, top = 10))
        fields.addView(email); fields.addView(password); fields.addView(feedback)
        fields.addView(submit, marginParams(-1, -2))
        val links = row()
        links.addView(toggle, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
        links.addView(reset, LinearLayout.LayoutParams(0, -2, 1f))
        fields.addView(links, marginParams(-1, -2, top = 8))
        val container = ScrollView(this).apply { addView(fields) }
        val dialog = AlertDialog.Builder(this).setTitle("Sign in to DARK X AI").setView(container)
            .setNegativeButton("Close", null).create()
        google.setOnClickListener { dialog.dismiss(); googleSignIn() }
        toggle.setOnClickListener {
            registering = !registering
            dialog.setTitle(if (registering) "Create your account" else "Sign in to DARK X AI")
            submit.text = if (registering) "Create account" else "Sign in"
            toggle.text = if (registering) "Sign in instead" else "Create account"
            reset.visibility = if (registering) View.GONE else View.VISIBLE
            feedback.text = ""
        }
        submit.setOnClickListener {
            val address = email.text.toString().trim()
            val secret = password.text.toString()
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(address).matches() || secret.length < 6) {
                feedback.text = "Enter a valid email and a password of at least 6 characters."
            } else lifecycleScope.launch {
                submit.isEnabled = false; feedback.text = "Working…"
                try {
                    if (registering) firebase.createUserWithEmailAndPassword(address, secret).await()
                    else firebase.signInWithEmailAndPassword(address, secret).await()
                    dialog.dismiss()
                } catch (_: Exception) {
                    feedback.text = if (registering) "Registration failed. Check your email and password." else "Sign-in failed. Check your credentials."
                } finally { submit.isEnabled = true }
            }
        }
        reset.setOnClickListener {
            val address = email.text.toString().trim()
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(address).matches()) feedback.text = "Enter your email first."
            else lifecycleScope.launch {
                try { firebase.sendPasswordResetEmail(address).await(); feedback.text = "Password reset requested." }
                catch (_: Exception) { feedback.text = "Password reset failed." }
            }
        }
        dialog.show()
    }
    private fun googleSignIn() {
        if (BuildConfig.DXR_FIREBASE_WEB_CLIENT_ID.isBlank()) {
            toast("Configure the Firebase web OAuth client ID first."); return
        }
        lifecycleScope.launch {
            try {
                val option = GetGoogleIdOption.Builder().setServerClientId(BuildConfig.DXR_FIREBASE_WEB_CLIENT_ID)
                    .setFilterByAuthorizedAccounts(false).build()
                val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
                val credential = CredentialManager.create(this@MainActivity).getCredential(this@MainActivity, request).credential
                val google = GoogleIdTokenCredential.createFrom(credential.data)
                auth?.signInWithCredential(GoogleAuthProvider.getCredential(google.idToken, null))?.await()
            } catch (_: Exception) { toast("Google sign-in failed or was cancelled.") }
        }
    }
    private fun settingsDialog() {
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        val content = column().apply { setPadding(dp(18), dp(8), dp(18), dp(12)) }

        fun heading(title: String, subtitle: String) {
            content.addView(label(title, 17f).apply {
                setTypeface(typeface, Typeface.BOLD); setPadding(dp(2), dp(18), dp(2), dp(2))
            })
            content.addView(label(subtitle, 12f).apply {
                setTextColor(muted); setPadding(dp(2), 0, dp(2), dp(10))
            })
        }
        fun group() = column().apply {
            background = rounded(panel)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            content.addView(this, marginParams(-1, -2, bottom = 10))
        }
        fun actionCard(parent: LinearLayout, title: String, detail: String, action: String, click: () -> Unit) {
            val item = row().apply { setPadding(dp(2), dp(8), dp(2), dp(8)) }
            val copy = column()
            copy.addView(label(title, 14f).apply { setTypeface(typeface, Typeface.BOLD) })
            copy.addView(label(detail, 11f).apply { setTextColor(muted) })
            item.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
            item.addView(button(action, click))
            parent.addView(item)
        }

        heading("Appearance", "Make DARK X AI comfortable to use")
        group().apply {
            actionCard(this, "Color theme", if (light) "Light appearance is active" else "Dark appearance is active",
                if (light) "Use dark" else "Use light") {
                prefs.edit().putBoolean("light", !light).apply()
                recreate()
            }
        }

        heading("Voice & speech", "Choose how your assistant responds")
        group().apply {
            val autoSpeak = CheckBox(this@MainActivity).apply {
                text = "Read responses aloud"; textSize = 14f; setTextColor(fg)
                isChecked = prefs.getBoolean("autoSpeak", false)
                buttonTintList = android.content.res.ColorStateList.valueOf(accent)
                setPadding(0, dp(5), 0, dp(5))
            }
            addView(autoSpeak)
            autoSpeak.setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("autoSpeak", checked).apply() }

            addView(label("Speech language", 12f).apply { setTextColor(muted); setPadding(0, dp(8), 0, dp(3)) })
            val language = Spinner(this@MainActivity).apply {
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                    arrayOf("System default", "বাংলা", "English"))
                setSelection(prefs.getInt("speechLanguage", 0).coerceIn(0, 2))
            }
            addView(language, marginParams(-1, dp(44)))
            language.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    prefs.edit().putInt("speechLanguage", position).apply()
                }
            }

            fun speechSlider(title: String, key: String, default: Int, update: (Int) -> Unit) {
                addView(label(title, 12f).apply { setTextColor(muted); setPadding(0, dp(10), 0, 0) })
                val slider = SeekBar(this@MainActivity).apply {
                    max = 10; progress = prefs.getInt(key, default).coerceIn(0, 10)
                    progressTintList = android.content.res.ColorStateList.valueOf(accent)
                    thumbTintList = android.content.res.ColorStateList.valueOf(accent)
                }
                addView(slider)
                slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (fromUser) { prefs.edit().putInt(key, progress).apply(); update(progress) }
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                })
            }
            speechSlider("Speech speed", "speechRate", 5) { tts?.setSpeechRate(0.75f + it * 0.05f) }
            speechSlider("Voice pitch", "speechPitch", 5) { tts?.setPitch(0.75f + it * 0.05f) }
            actionCard(this, "Offline voice data", "Manage installed text-to-speech voices",
                "Open") {
                try { startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
                catch (_: Exception) { toast("Text-to-speech settings are unavailable.") }
            }
            addView(label("Wake phrase: Hey DARK X AI", 13f).apply {
                setTextColor(fg); setPadding(0, dp(8), 0, dp(2))
            })
            addView(label("Continuous listening is user-started and shown by an ongoing notification. It is not an always-on wake-word detector; Android or the phone maker may pause background speech recognition.", 11f).apply {
                setTextColor(muted)
            })
            actionCard(this, "Start continuous voice", "Keep listening while the foreground-service notification is active",
                "Start") { startPersistentVoice() }
            actionCard(this, "Stop continuous voice", "End the active microphone session",
                "Stop") { stopPersistentVoice() }
        }

        heading("Assistant & device access", "Connect DARK X AI with Android")
        group().apply {
            actionCard(this, "Default digital assistant", "Choose DARK X AI for the system assistant gesture or button",
                "Set up") { requestDefaultAssistant() }
            actionCard(this, "Request missing permissions", "Ask Android for all device permissions DARK X AI can use",
                "Request") { requestMissingDevicePermissions() }
            actionCard(this, "App permissions", "Review microphone and other app permissions",
                "Manage") {
                try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + packageName))) }
                catch (_: Exception) { toast("Could not open app permissions.") }
            }
            addView(label("Voice commands can open supported installed apps, Wi‑Fi, Bluetooth and Settings, set a Clock timer, and open the dialer or SMS composer. Some device actions depend on Android and the installed apps.", 11f).apply {
                setTextColor(muted); setPadding(0, dp(5), 0, dp(5))
            })
        }

        heading("Account & connection", "Manage sign-in and the secure AI gateway")
        group().apply {
            actionCard(this, "Firebase account", if (auth == null) "Firebase configuration is missing from this build" else "Sign-in and chat history",
                "Account") { accountDialog() }
            actionCard(this, "Staging gateway", "Current staging API endpoint",
                "Configure") { gatewayDialog() }
            actionCard(this, "AI models", "View available free and supported models",
                "Manage") { modelDialog() }
            actionCard(this, "Voice output", "Stop current spoken response",
                "Stop") { tts?.stop() }
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        val dialog = AlertDialog.Builder(this).setTitle("Settings").setView(scroll)
            .setNegativeButton("Close", null).create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(rounded(bg))
            dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.94f).toInt(),
                (resources.displayMetrics.heightPixels * 0.88f).toInt())
        }
        dialog.show()
    }
    @Deprecated("Deprecated in AndroidX compatibility API; role request still returns through this callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 601 && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            val manager = getSystemService(RoleManager::class.java)
            if (manager?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true) {
                toast("DARK X AI is now the default assistant.")
            } else {
                toast("DARK X AI was not selected as the default assistant.")
            }
        }
    }

    @SuppressLint("NewApi")
    private fun requestDefaultAssistant() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {
            toast("Default assistant selection requires Android 10 or newer.")
            return
        }
        val manager = getSystemService(RoleManager::class.java)
        if (manager == null || !manager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
            toast("This Android version does not expose the default assistant role.")
            return
        }
        if (isDxrDefaultAssistant()) {
            toast("DARK X AI is already the default assistant.")
            return
        }
        try {
            assistantRoleRequest.launch(manager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
            } catch (_: Exception) {
                try { startActivity(Intent(Settings.ACTION_SETTINGS)) }
                catch (_: Exception) { toast("Android assistant settings could not be opened on this device.") }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (!voiceReceiverRegistered) {
            val filter = IntentFilter(DxrVoiceListeningService.ACTION_TEXT)
            if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(persistentVoiceReceiver, filter, RECEIVER_NOT_EXPORTED)
            else @Suppress("DEPRECATION") registerReceiver(persistentVoiceReceiver, filter)
            voiceReceiverRegistered = true
        }
    }
    override fun onResume() {
        super.onResume()
        val pending = getSharedPreferences("dxr_voice", MODE_PRIVATE).getString("pendingVoiceText", null)
        if (!pending.isNullOrBlank()) {
            getSharedPreferences("dxr_voice", MODE_PRIVATE).edit().remove("pendingVoiceText").apply()
            root.post { handlePersistentVoiceText(pending) }
        }
    }
    override fun onDestroy() {
        voicePopup?.close()
        if (voiceReceiverRegistered) {
            try { unregisterReceiver(persistentVoiceReceiver) } catch (_: Exception) {}
            voiceReceiverRegistered = false
        }
        tts?.stop(); tts?.shutdown(); job?.cancel()
        super.onDestroy()
    }
    override fun onStop() {
        voicePopup?.close()
        if (voiceReceiverRegistered) {
            try { unregisterReceiver(persistentVoiceReceiver) } catch (_: Exception) {}
            voiceReceiverRegistered = false
        }
        super.onStop()
    }
}
