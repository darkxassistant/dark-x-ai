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
    private val bg get() = if (light) 0xfff4f6fc.toInt() else 0xff090b14.toInt()
    private val panel get() = if (light) 0xffe4e9f7.toInt() else 0xff171b2b.toInt()
    private val fg get() = if (light) 0xff17213a.toInt() else 0xffeef1ff.toInt()
    private val muted get() = if (light) 0xff52617a.toInt() else 0xffa2abc4.toInt()
    private val accent = 0xff7285ff.toInt()
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(12).toFloat()
    }
    private fun label(text: String, size: Float = 14f) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(fg); setPadding(dp(8), dp(6), dp(8), dp(6))
    }
    private fun button(text: String, click: () -> Unit) = Button(this).apply {
        this.text = text; isAllCaps = false; setTextColor(fg); background = rounded(panel)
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

    private lateinit var modelSpinner: Spinner
    private fun createUi() {
        root = column().apply { setBackgroundColor(bg); setPadding(dp(12), dp(8), dp(12), dp(8)) }
        setContentView(root)
        val header = row()
        header.addView(label("DARK X AI", 20f).apply { setTypeface(typeface, Typeface.BOLD); setTextColor(accent) },
            LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(button("History") { historyDialog() })
        header.addView(button("Account") { accountDialog() })
        root.addView(header)
        val controls = row()
        modelSpinner = Spinner(this)
        controls.addView(modelSpinner, LinearLayout.LayoutParams(0, dp(48), 1f))
        controls.addView(button("New") { job?.cancel(); active = null; attachment = null; imageForLast = null; renderChat() })
        controls.addView(button("Settings") { settingsDialog() })
        root.addView(controls)
        updateModels()
        scroll = ScrollView(this)
        messageList = column()
        scroll.addView(messageList)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        status = label("", 12f).apply { setTextColor(muted) }
        root.addView(status)
        attachmentLabel = label("", 12f)
        attachmentLabel.setOnClickListener {
            attachment = null; attachmentLabel.text = ""; attachmentPreview.setImageDrawable(null)
            attachmentPreview.visibility = View.GONE; toast("Attachment removed.")
        }
        root.addView(attachmentLabel)
        attachmentPreview = ImageView(this).apply { visibility = View.GONE; scaleType = ImageView.ScaleType.FIT_CENTER }
        root.addView(attachmentPreview, LinearLayout.LayoutParams(-1, dp(80)))
        input = EditText(this).apply {
            hint = "Message DARK X AI…"; setHintTextColor(muted); setTextColor(fg)
            background = rounded(panel); setPadding(dp(12), dp(10), dp(12), dp(10))
            minLines = 2; maxLines = 5
        }
        root.addView(input)
        val tools = row()
        tools.addView(button("Attach") { picker.launch("*/*") })
        tools.addView(button("Voice") {
            try { voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            }) } catch (_: Exception) { toast("Speech input is unavailable on this device.") }
        })
        tools.addView(button("Search") { search = !search; toast(if (search) "Web search enabled." else "Web search disabled.") })
        tools.addView(button("Send") { send() }.apply { setTextColor(Color.WHITE); background = rounded(0xff5269da.toInt()) })
        root.addView(tools)
        renderChat()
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
        if (messages.isEmpty()) messageList.addView(label("What can I help you with?", 26f).apply {
            gravity = Gravity.CENTER; setTextColor(accent); setPadding(dp(12), dp(55), dp(12), dp(20))
        })
        messages.forEachIndexed { index, message ->
            val card = column().apply { background = rounded(panel); setPadding(dp(10), dp(8), dp(10), dp(8)) }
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
            card.addView(actions)
            val lp = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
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
        val fields = column()
        val email = EditText(this).apply { hint = "Email"; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
        val password = EditText(this).apply { hint = "Password"; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD }
        fields.addView(email); fields.addView(password)
        val dialog = AlertDialog.Builder(this).setTitle("Sign in to DARK X AI").setView(fields)
            .setPositiveButton("Sign in", null).setNegativeButton("Cancel", null)
            .setNeutralButton("More", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                lifecycleScope.launch {
                    try { firebase.signInWithEmailAndPassword(email.text.toString().trim(), password.text.toString()).await(); dialog.dismiss() }
                    catch (_: Exception) { toast("Sign-in failed. Check your credentials.") }
                }
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                AlertDialog.Builder(this).setItems(arrayOf("Google sign-in", "Create account", "Reset password")) { _, choice ->
                    when (choice) {
                        0 -> { dialog.dismiss(); googleSignIn() }
                        1 -> lifecycleScope.launch {
                            try { firebase.createUserWithEmailAndPassword(email.text.toString().trim(), password.text.toString()).await(); dialog.dismiss() }
                            catch (_: Exception) { toast("Registration failed. Check email and password.") }
                        }
                        2 -> lifecycleScope.launch {
                            try { firebase.sendPasswordResetEmail(email.text.toString().trim()).await(); toast("Reset request sent.") }
                            catch (_: Exception) { toast("Password reset failed.") }
                        }
                    }
                }.show()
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
