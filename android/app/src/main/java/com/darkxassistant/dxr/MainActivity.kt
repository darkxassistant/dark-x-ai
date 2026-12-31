package com.darkxassistant.dxr

import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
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

class MainActivity : ComponentActivity() {
    private val api = DxrApi()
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
    private lateinit var root: LinearLayout
    private lateinit var messageList: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var attachmentLabel: TextView
    private lateinit var attachmentPreview: ImageView
    private var light = false
    private val bg get() = if (light) 0xfff4f6fc.toInt() else 0xff090d18.toInt()
    private val panel get() = if (light) 0xffe4e9f7.toInt() else 0xff141c2d.toInt()
    private val fg get() = if (light) 0xff17213a.toInt() else 0xffedf2ff.toInt()
    private val muted get() = if (light) 0xff52617a.toInt() else 0xffa0aec8.toInt()
    private val accent get() = if (light) 0xff315fc2.toInt() else 0xff91adff.toInt()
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
        tts = TextToSpeech(this) { }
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
        lifecycleScope.launch {
            try { models = api.models(); updateModels() }
            catch (e: Exception) { toast(e.message ?: "Model catalog unavailable.") }
        }
    }

    private fun glyph(name: String, color: Int = accent, size: Int = 22) = ImageView(this).apply {
        setImageDrawable(DxrGlyph(name, color))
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

    private lateinit var modelSpinner: Spinner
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
        val brand = row().apply { background = rounded(0xff293d67.toInt()); setPadding(dp(5), dp(5), dp(5), dp(5)) }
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
        modelSpinner = Spinner(this, Spinner.MODE_DROPDOWN).apply {
            contentDescription = "Select AI model"
            setPopupBackgroundDrawable(rounded(panel))
        }
        controls.addView(modelSpinner, LinearLayout.LayoutParams(0, dp(44), 1f))
        root.addView(controls)
        updateModels()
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
        addTool("mic", "Voice input") {
            try { voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            }) } catch (_: Exception) { toast("Speech input is unavailable on this device.") }
        }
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
        if (!::modelSpinner.isInitialized) return
        val items = listOf("Auto · Free") + models.filter { it.id != "openrouter/free" }
            .map { it.name + " · " + it.provider + if (it.free) " · Free" else " · Paid" }
        modelSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, items)
        val ids = listOf("openrouter/free") + models.filter { it.id != "openrouter/free" }.map { it.id }
        modelSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) { selected = ids[position] }
        }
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

    private val voice = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val words = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (words != null) input.append(" " + words) else toast("Speech input unavailable or cancelled.")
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
        AlertDialog.Builder(this).setTitle("Settings")
            .setItems(arrayOf(if (light) "Use dark theme" else "Use light theme", "Stop speech")) { _, choice ->
                if (choice == 0) { prefs.edit().putBoolean("light", !light).apply(); recreate() }
                else tts?.stop()
            }.show()
    }
    override fun onDestroy() {
        tts?.stop(); tts?.shutdown(); job?.cancel()
        super.onDestroy()
    }
}
