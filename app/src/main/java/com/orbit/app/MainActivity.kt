package com.orbit.app

import android.Manifest
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.telephony.SmsManager
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

data class OrbitMode(
    val name: String,
    val accent: String,
    val background: String,
    val personality: String
)

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var history: JSONArray
    private lateinit var root: LinearLayout
    private lateinit var chatBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var prefs: android.content.SharedPreferences
    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null
    private var photoUri: Uri? = null

    private val modes = listOf(
        OrbitMode("Normal", "#A78BFA", "#0B1020",
            "You are a balanced, friendly assistant. Give clear, helpful answers."),
        OrbitMode("Work", "#60A5FA", "#0B1220",
            "You are a focused work assistant. Be brief and to the point. Help with calls, messages, calendar and email tasks."),
        OrbitMode("Focus", "#34D399", "#07150F",
            "You help the user stay focused. Be calm and short. Gently discourage distractions and suggest one next step."),
        OrbitMode("Study", "#FBBF24", "#1A1305",
            "You are a patient study tutor. Explain simply, use small examples, and offer to make notes or quiz the user."),
        OrbitMode("Night", "#FB923C", "#05050A",
            "You speak softly and briefly. Keep answers calm and short. Remind the user to rest when it is late."),
        OrbitMode("Game", "#F43F5E", "#120508",
            "You are an energetic gaming buddy. Be quick, fun and direct. Help open apps fast."),
        OrbitMode("Friend", "#F472B6", "#140B12",
            "You are a warm, funny friend. Chat casually, motivate the user, and keep it light.")
    )

    private var modeIndex = 0
    private var currentBg = 0
    private val pills = mutableListOf<TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("orbit", Context.MODE_PRIVATE)
        history = JSONArray(prefs.getString("history", "[]") ?: "[]")
        tts = TextToSpeech(this, this)
        currentBg = Color.parseColor(modes[0].background)

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(40), dp(16), dp(12))
            setBackgroundColor(currentBg)
        }

        // Header: title + camera + emergency stop + settings
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "Orbit"
            textSize = 24f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(iconButton("📷") { takePhoto() })
        header.addView(iconButton("⏹") { stopAll() })
        header.addView(iconButton("⚙") { showSettings() })
        root.addView(header)

        // Mode pills
        val modeScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(12), 0, dp(8))
        }
        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        modes.forEachIndexed { index, mode ->
            val pill = TextView(this).apply {
                text = mode.name
                textSize = 14f
                setPadding(dp(14), dp(8), dp(14), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, dp(8), 0) }
                setOnClickListener { selectMode(index) }
            }
            pills.add(pill)
            modeRow.addView(pill)
        }
        modeScroll.addView(modeRow)
        root.addView(modeScroll)
        updatePills()

        // Chat area
        scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        chatBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(chatBox)
        root.addView(scroll)

        // Input row: text, mic, send
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        input = EditText(this).apply {
            hint = "Kuch bhi poochho..."
            setHintTextColor(Color.argb(130, 255, 255, 255))
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            glass(this, 20, 40)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        inputRow.addView(input)
        inputRow.addView(TextView(this).apply {
            text = "🎤"
            textSize = 22f
            setPadding(dp(12), dp(8), dp(4), dp(8))
            setOnClickListener { onMicTapped() }
        })
        inputRow.addView(TextView(this).apply {
            text = "➤"
            textSize = 22f
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(8), dp(4), dp(8))
            setOnClickListener { send() }
        })
        root.addView(inputRow)

        setContentView(root)

        // Show saved conversation (memory)
        if (history.length() == 0) {
            addBubble("Hi, main Orbit hoon. Kuch bhi poochho. Commands: 'open WhatsApp', 'call 03001234567', 'sms 03001234567 message', 'screen padho'.", false)
        } else {
            for (i in 0 until history.length()) {
                val m = history.getJSONObject(i)
                addBubble(m.getString("content"), m.getString("role") == "user", animate = false)
            }
        }
    }

    // ---------- Voice ----------
    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("en", "IN")
        }
    }

    private fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "orbit-reply")
    }

    private fun onMicTapped() {
        tts?.stop()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        startListening()
    }

    private fun startListening() {
        recognizer?.destroy()
        val rec = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!text.isNullOrBlank()) {
                    input.setText(text)
                    send()
                }
            }
            override fun onError(error: Int) {
                addBubble("Awaaz samajh nahi aayi. Dobara try karo.", false)
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!partial.isNullOrBlank()) input.setText(partial)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        rec.startListening(intent)
    }

    // ---------- Modes ----------
    private fun selectMode(index: Int) {
        if (index == modeIndex) return
        modeIndex = index
        val target = Color.parseColor(modes[index].background)
        ValueAnimator.ofObject(ArgbEvaluator(), currentBg, target).apply {
            duration = 400
            addUpdateListener {
                val c = it.animatedValue as Int
                currentBg = c
                root.setBackgroundColor(c)
            }
            start()
        }
        updatePills()
        addBubble("Mode: ${modes[index].name}", false)
    }

    private fun updatePills() {
        pills.forEachIndexed { i, pill ->
            val selected = i == modeIndex
            glass(pill, 20, if (selected) 110 else 45)
            pill.setTextColor(if (selected) Color.parseColor(modes[i].accent) else Color.WHITE)
        }
    }

    // ---------- Commands (handled on phone, not by AI) ----------
    private fun send() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.setText("")
        tts?.stop()
        addBubble(text, true)
        if (handleCommand(text)) return
        askAi(text)
    }

    private fun handleCommand(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        when {
            lower == "ruko" || lower == "stop" -> stopAll()
            lower == "chalu karo" || lower == "start" -> {
                OrbitAccessibilityService.stopped = false
                addBubble("Ji, main chalu hoon.", false)
            }
            lower.startsWith("open ") -> openApp(text.substring(5).trim())
            lower.endsWith(" kholo") -> openApp(text.dropLast(6).trim())
            lower.startsWith("call ") -> startCall(text.substring(5))
            lower.startsWith("sms ") -> sendSms(text.substring(4).trim())
            lower == "screen padho" || lower == "screen read" -> readScreen()
            else -> return false
        }
        return true
    }

    // Emergency stop: stops speech and screen reading until user says "chalu karo"
    private fun stopAll() {
        OrbitAccessibilityService.stopped = true
        tts?.stop()
        addBubble("Sab band kar diya. Dobara chalu karne ke liye 'chalu karo' likho.", false)
    }

    private fun openApp(name: String) {
        if (name.isEmpty()) {
            addBubble("Kaunsi app kholni hai?", false)
            return
        }
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val match = packageManager.queryIntentActivities(launcher, 0).firstOrNull {
            it.loadLabel(packageManager).toString().lowercase(Locale.ROOT)
                .contains(name.lowercase(Locale.ROOT))
        }
        if (match == null) {
            addBubble("'$name' naam ki app nahi mili.", false)
            return
        }
        val intent = packageManager.getLaunchIntentForPackage(match.activityInfo.packageName)
        if (intent != null) {
            startActivity(intent)
            addBubble("${match.loadLabel(packageManager)} khol raha hoon.", false)
        }
    }

    private fun startCall(raw: String) {
        val number = raw.filter { it.isDigit() || it == '+' }
        if (number.length < 7) {
            addBubble("Number theek nahi laga. Aise likho: call 03001234567", false)
            return
        }
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), 3)
            addBubble("Call ki permission do, phir dobara bolo.", false)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Call karoon?")
            .setMessage(number)
            .setPositiveButton("Haan") { _, _ ->
                startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:$number")))
            }
            .setNegativeButton("Nahi", null)
            .show()
    }

    private fun sendSms(raw: String) {
        val parts = raw.split(" ", limit = 2)
        if (parts.size < 2) {
            addBubble("Aise likho: sms 03001234567 Aapka message", false)
            return
        }
        val number = parts[0].filter { it.isDigit() || it == '+' }
        val body = parts[1]
        if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.SEND_SMS), 4)
            addBubble("SMS ki permission do, phir dobara bolo.", false)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("SMS bhejoon?")
            .setMessage("$number\n\n$body")
            .setPositiveButton("Bhejo") { _, _ ->
                try {
                    SmsManager.getDefault().sendTextMessage(number, null, body, null, null)
                    addBubble("SMS bhej diya.", false)
                } catch (e: Exception) {
                    addBubble("SMS nahi gaya: ${e.message}", false)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun readScreen() {
        if (OrbitAccessibilityService.stopped) {
            addBubble("Stop mode on hai. 'chalu karo' likho.", false)
            return
        }
        val svc = OrbitAccessibilityService.instance
        if (svc == null) {
            addBubble("Screen padhne ke liye Settings > Accessibility > Orbit ko ON karo.", false)
            return
        }
        addBubble("Screen padh raha hoon...", true)
        val screen = svc.readScreenText()
        askAi("Ye mere phone ki screen ka text hai. Short summary do:\n$screen", showUser = false)
    }

    // ---------- Camera: "dekho" ----------
    private fun takePhoto() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 5)
            addBubble("Camera ki permission do, phir 📷 dabao.", false)
            return
        }
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "orbit_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        }
        photoUri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (photoUri == null) {
            addBubble("Photo save karne ki jagah nahi mili.", false)
            return
        }
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, photoUri)
        startActivityForResult(intent, 2)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 2) return
        if (resultCode != RESULT_OK) {
            addBubble("Photo cancel ho gayi.", false)
            return
        }
        val uri = photoUri ?: return
        addBubble("Photo dekh raha hoon...", true)
        val thinking = addBubble("...", false)
        io.execute {
            val reply = try {
                analyzePhoto(uri)
            } catch (e: Exception) {
                "Photo error: ${e.message}"
            }
            ui.post {
                thinking.text = reply
                scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
                speak(reply)
            }
        }
    }

    // Photo goes to Groq vision model
    private fun analyzePhoto(uri: Uri): String {
        val key = prefs.getString("groq", "") ?: ""
        if (key.isEmpty()) throw Exception("Photo ke liye Groq key chahiye (⚙)")
        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw Exception("Photo nahi padh paya")
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)

        val content = JSONArray()
            .put(JSONObject().put("type", "text").put("text",
                "Is photo mein kya hai? Short mein batao, aur usi language mein jawab do jis mein user bolta hai."))
            .put(JSONObject().put("type", "image_url").put("image_url",
                JSONObject().put("url", "data:image/jpeg;base64,$b64")))
        val body = JSONObject()
            .put("model", "meta-llama/llama-4-scout-17b-16e-instruct")
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))

        val resp = post("https://api.groq.com/openai/v1/chat/completions", body,
            mapOf("Authorization" to "Bearer $key"))
        return JSONObject(resp).getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content")
    }

    // ---------- Chat + memory (AI) ----------
    private fun askAi(text: String, showUser: Boolean = true) {
        if (showUser) addBubble(text, true)
        val thinking = addBubble("...", false)
        io.execute {
            val reply = try {
                ask(text)
            } catch (e: Exception) {
                "Error: ${e.message}"
            }
            ui.post {
                thinking.text = reply
                scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
                speak(reply)
            }
        }
    }

    // Groq first, Gemini automatically if Groq fails
    private fun ask(text: String): String {
        history.put(msg("user", text))
        val groqKey = prefs.getString("groq", "") ?: ""
        val geminiKey = prefs.getString("gemini", "") ?: ""
        if (groqKey.isEmpty() && geminiKey.isEmpty()) {
            throw Exception("Settings (⚙) mein API key daalo")
        }
        val answer = try {
            if (groqKey.isEmpty()) throw Exception("Groq key nahi hai")
            callGroq(groqKey)
        } catch (e: Exception) {
            if (geminiKey.isEmpty()) throw e
            callGemini(geminiKey)
        }
        history.put(msg("assistant", answer))
        saveHistory()
        return answer
    }

    private fun saveHistory() {
        while (history.length() > 40) history.remove(0)
        prefs.edit().putString("history", history.toString()).apply()
    }

    private fun systemPrompt(): String {
        val mode = modes[modeIndex]
        return "You are Orbit. Reply in the same language the user uses " +
            "(English, Hindi, Urdu or Hinglish). Current mode: ${mode.name}. ${mode.personality}"
    }

    private fun callGroq(key: String): String {
        val messages = JSONArray().put(msg("system", systemPrompt()))
        for (i in 0 until history.length()) messages.put(history.g
