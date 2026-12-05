package com.orbit.app

import android.Manifest
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.telephony.SmsManager
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private val io = Executors.newSingleThreadExecutor()
    private lateinit var prefs: SharedPreferences
    private lateinit var history: JSONArray
    private lateinit var root: LinearLayout
    private lateinit var chatBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null
    private var photoUri: Uri? = null
    private var modeIndex = 0
    private var currentBg = 0
    private val pills = ArrayList<TextView>()

    private val modeNames = arrayOf("Normal", "Work", "Focus", "Study", "Night", "Game", "Friend")
    private val modeAccents = arrayOf("#A78BFA", "#60A5FA", "#34D399", "#FBBF24", "#FB923C", "#F43F5E", "#F472B6")
    private val modeBackgrounds = arrayOf("#0B1020", "#0B1220", "#07150F", "#1A1305", "#05050A", "#120508", "#140B12")
    private val modePersonality = arrayOf(
        "You are a balanced, friendly assistant. Give clear, helpful answers.",
        "You are a focused work assistant. Be brief and to the point. Help with calls, messages, calendar and email tasks.",
        "You help the user stay focused. Be calm and short. Gently discourage distractions and suggest one next step.",
        "You are a patient study tutor. Explain simply, use small examples, and offer to make notes or quiz the user.",
        "You speak softly and briefly. Keep answers calm and short. Remind the user to rest when it is late.",
        "You are an energetic gaming buddy. Be quick, fun and direct. Help open apps fast.",
        "You are a warm, funny friend. Chat casually, motivate the user, and keep it light."
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("orbit", Context.MODE_PRIVATE)
        history = JSONArray(prefs.getString("history", "[]"))
        tts = TextToSpeech(this, this)
        currentBg = Color.parseColor(modeBackgrounds[0])

        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(16), dp(40), dp(16), dp(12))
        root.setBackgroundColor(currentBg)

        // Header
        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        val title = TextView(this)
        title.setText("Orbit")
        title.textSize = 24f
        title.setTextColor(Color.WHITE)
        title.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        header.addView(title)
        header.addView(iconButton("📷", 1))
        header.addView(iconButton("⏹", 2))
        header.addView(iconButton("⚙", 3))
        root.addView(header)

        // Mode pills
        val modeScroll = HorizontalScrollView(this)
        modeScroll.isHorizontalScrollBarEnabled = false
        modeScroll.setPadding(0, dp(12), 0, dp(8))
        val modeRow = LinearLayout(this)
        modeRow.orientation = LinearLayout.HORIZONTAL
        for (index in modeNames.indices) {
            val pill = TextView(this)
            pill.setText(modeNames[index])
            pill.textSize = 14f
            pill.setPadding(dp(14), dp(8), dp(14), dp(8))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.setMargins(0, 0, dp(8), 0)
            pill.layoutParams = lp
            pill.setOnClickListener { selectMode(index) }
            pills.add(pill)
            modeRow.addView(pill)
        }
        modeScroll.addView(modeRow)
        root.addView(modeScroll)
        updatePills()

        // Chat area
        scroll = ScrollView(this)
        scroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        chatBox = LinearLayout(this)
        chatBox.orientation = LinearLayout.VERTICAL
        scroll.addView(chatBox)
        root.addView(scroll)

        // Input row
        val inputRow = LinearLayout(this)
        inputRow.orientation = LinearLayout.HORIZONTAL
        inputRow.gravity = Gravity.CENTER_VERTICAL
        inputRow.setPadding(0, dp(8), 0, 0)

        input = EditText(this)
        input.hint = "Kuch bhi poochho..."
        input.setHintTextColor(Color.argb(130, 255, 255, 255))
        input.setTextColor(Color.WHITE)
        input.setPadding(dp(14), dp(10), dp(14), dp(10))
        glass(input, 20, 40)
        input.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        inputRow.addView(input)

        val micButton = TextView(this)
        micButton.setText("🎤")
        micButton.textSize = 22f
        micButton.setPadding(dp(12), dp(8), dp(4), dp(8))
        micButton.setOnClickListener { onMicTapped() }
        inputRow.addView(micButton)

        val sendButton = TextView(this)
        sendButton.setText("➤")
        sendButton.textSize = 22f
        sendButton.setTextColor(Color.WHITE)
        sendButton.setPadding(dp(10), dp(8), dp(4), dp(8))
        sendButton.setOnClickListener { send() }
        inputRow.addView(sendButton)
        root.addView(inputRow)

        setContentView(root)

        // Saved conversation (memory)
        if (history.length() == 0) {
            addBubble("Hi, main Orbit hoon. Commands: 'open WhatsApp', 'call 03001234567', 'sms 03001234567 message', 'screen padho'.", false, false)
        } else {
            for (i in 0 until history.length()) {
                val m = history.getJSONObject(i)
                addBubble(m.getString("content"), m.getString("role") == "user", false)
            }
        }
    }

    // ---------- Voice ----------
    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.setLanguage(Locale("en", "IN"))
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
                val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = if (list != null && list.isNotEmpty()) list[0] else ""
                if (text.isNotBlank()) {
                    input.setText(text)
                    send()
                }
            }
            override fun onError(error: Int) {
                addBubble("Awaaz samajh nahi aayi. Dobara try karo.", false, false)
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {
                val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (list != null && list.isNotEmpty()) input.setText(list[0])
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        rec.startListening(intent)
    }

    // ---------- Modes ----------
    private fun selectMode(index: Int) {
        if (index == modeIndex) return
        modeIndex = index
        val target = Color.parseColor(modeBackgrounds[index])
        val anim = ValueAnimator.ofObject(ArgbEvaluator(), currentBg, target)
        anim.duration = 400
        anim.addUpdateListener { animator ->
            val c = animator.animatedValue as Int
            currentBg = c
            root.setBackgroundColor(c)
        }
        anim.start()
        updatePills()
        addBubble("Mode: " + modeNames[index], false, false)
    }

    private fun updatePills() {
        for (i in pills.indices) {
            val pill = pills[i]
            val selected = i == modeIndex
            glass(pill, 20, if (selected) 110 else 45)
            if (selected) {
                pill.setTextColor(Color.parseColor(modeAccents[i]))
            } else {
                pill.setTextColor(Color.WHITE)
            }
        }
    }

    // ---------- Header buttons ----------
    private fun iconButton(label: String, action: Int): TextView {
        val tv = TextView(this)
        tv.setText(label)
        tv.textSize = 20f
        tv.setTextColor(Color.WHITE)
        tv.setPadding(dp(10), dp(4), dp(6), dp(4))
        tv.setOnClickListener {
            if (action == 1) takePhoto()
            if (action == 2) stopAll()
            if (action == 3) showSettings()
        }
        return tv
    }

    // ---------- Sending + commands ----------
    private fun send() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.setText("")
        tts?.stop()
        addBubble(text, true, false)
        if (!handleCommand(text)) {
            aiReply(text)
        }
    }

    private fun handleCommand(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        if (lower == "ruko" || lower == "stop") {
            stopAll()
            return true
        }
        if (lower == "chalu karo" || lower == "start") {
            OrbitAccessibilityService.stopped = false
            addBubble("Ji, main chalu hoon.", false, false)
            return true
        }
        if (lower.startsWith("open ")) {
            openApp(text.substring(5).trim())
            return true
        }
        if (lower.endsWith(" kholo")) {
            openApp(text.substring(0, text.length - 6).trim())
            return true
        }
        if (lower.startsWith("call ")) {
            startCall(text.substring(5))
            return true
        }
        if (lower.startsWith("sms ")) {
            sendSms(text.substring(4).trim())
            return true
        }
        if (lower == "screen padho" || lower == "screen read") {
            readScreen()
            return true
        }
        return false
    }

    private fun stopAll() {
        OrbitAccessibilityService.stopped = true
        tts?.stop()
        addBubble("Sab band kar diya. Dobara chalu karne ke liye 'chalu karo' likho.", false, false)
    }

    private fun openApp(name: String) {
        if (name.isEmpty()) {
            addBubble("Kaunsi app kholni hai?", false, false)
            return
        }
        val launcher = Intent(Intent.ACTION_MAIN)
        launcher.addCategory(Intent.CATEGORY_LAUNCHER)
        var foundPackage = ""
        var foundLabel = ""
        for (info in packageManager.queryIntentActivities(launcher, 0)) {
            val label = info.loadLabel(packageManager).toString()
            if (label.lowercase(Locale.ROOT).contains(name.lowercase(Locale.ROOT))) {
                foundPackage = info.activityInfo.packageName
                foundLabel = label
                break
            }
        }
        if (foundPackage.isEmpty()) {
            addBubble("'" + name + "' naam ki app nahi mili.", false, false)
            return
        }
        val intent = packageManager.getLaunchIntentForPackage(foundPackage)
        if (intent != null) {
            startActivity(intent)
            addBubble(foundLabel + " khol raha hoon.", false, false)
        }
    }

    private fun startCall(raw: String) {
        val number = raw.filter { it.isDigit() || it == '+' }
        if (number.length < 7) {
            addBubble("Number theek nahi laga. Aise likho: call 03001234567", false, false)
            return
        }
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), 3)
            addBubble("Call ki permission do, phir dobara bolo.", false, false)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Call karoon?")
            .setMessage(number)
            .setPositiveButton("Haan") { _, _ ->
                startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:" + number)))
            }
            .setNegativeButton("Nahi", null)
            .show()
    }

    private fun sendSms(raw: String) {
        val parts = raw.split(" ", limit = 2)
        if (parts.size < 2) {
            addBubble("Aise likho: sms 03001234567 Aapka message", false, false)
            return
        }
        val number = parts[0].filter { it.isDigit() || it == '+' }
        val body = parts[1]
        if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.SEND_SMS), 4)
            addBubble("SMS ki permission do, phir dobara bolo.", false, false)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("SMS bhejoon?")
            .setMessage(number + "\n\n" + body)
            .setPositiveButton("Bhejo") { _, _ ->
                try {
                    SmsManager.getDefault().sendTextMessage(number, null, body, null, null)
                    addBubble("SMS bhej diya.", false, false)
                } catch (e: Exception) {
                    addBubble("SMS nahi gaya: " + e.message, false, false)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun readScreen() {
        if (OrbitAccessibilityService.stopped) {
            addBubble("Stop mode on hai. 'chalu karo' likho.", false, false)
            return
        }
        val svc = OrbitAccessibilityService.instance
        if (svc == null) {
            addBubble("Screen padhne ke liye Settings > Accessibility > Orbit ko ON karo.", false, false)
            return
        }
        val screen = svc.readScreenText()
        aiReply("Ye mere phone ki screen ka text hai. Short summary do:\n" + screen)
    }

    // ---------- Camera ----------
    private fun takePhoto() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 5)
            addBubble("Camera ki permission do, phir 📷 dabao.", false, false)
            return
        }
        val values = ContentValues()
        values.put(MediaStore.Images.Media.DISPLAY_NAME, "orbit_" + System.currentTimeMillis() + ".jpg")
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        photoUri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (photoUri == null) {
            addBubble("Photo save karne ki jagah nahi mili.", false, false)
            return
        }
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        intent.putExtra(MediaStore.EXTRA_OUTPUT, photoUri)
        startActivityForResult(intent, 2)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 2) return
        if (resultCode != RESULT_OK) {
            addBubble("Photo cancel ho gayi.", false, false)
            return
        }
        val uri = photoUri ?: return
        addBubble("Photo dekh raha hoon...", true, false)
        val thinking = addBubble("...", false, true)
        fillReply(thinking) { analyzePhoto(uri) }
    }

    private fun analyzePhoto(uri: Uri): String {
        val key = prefs.getString("groq", "") ?: ""
        if (key.isEmpty()) throw Exception("Photo ke liye Groq key chahiye (settings)")
        val stream = contentResolver.openInputStream(uri) ?: throw Exception("Photo nahi padh paya")
        val bytes = stream.readBytes()
        stream.close()
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return OrbitBrain.analyzePhoto(b64, key)
    }

    // ---------- AI chat + memory ----------
    private fun aiReply(prompt: String) {
        val thinking = addBubble("...", false, true)
        fillReply(thinking) { askBrain(prompt) }
    }

    private fun askBrain(prompt: String): String {
        history.put(OrbitBrain.msg("user", prompt))
        val groqKey = prefs.getString("groq", "") ?: ""
        val geminiKey = prefs.getString("gemini", "") ?: ""
        var answer = ""
        try {
            answer = OrbitBrain.ask(history, systemPrompt(), groqKey, geminiKey)
        } catch (e: Exception) {
            history.remove(history.length() - 1)
            throw e
        }
        history.put(OrbitBrain.msg("assistant", answer))
        saveHistory()
        return answer
    }

    private fun saveHistory() {
        while (history.length() > 40) {
            history.remove(0)
        }
        prefs.edit().putString("history", history.toString()).apply()
    }

    private fun systemPrompt(): String {
        return "You are Orbit. Reply in the same language the user uses " +
            "(English, Hindi, Urdu or Hinglish). Current mode: " + modeNames[modeIndex] + ". " +
            modePersonality[modeIndex]
    }

    // Runs work in the background, then shows the result and speaks it
    private fun fillReply(thinking: TextView, work: () -> String) {
        io.execute {
            val result = try {
                work()
            } catch (e: Exception) {
                "Error: " + e.message
            }
            runOnUiThread {
                thinking.setText(result)
                scroll.post(Runnable { scroll.fullScroll(View.FOCUS_DOWN) })
                speak(result)
            }
        }
    }

    // ---------- Permissions ----------
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        if (requestCode == 1) {
            if (granted) {
                startListening()
            } else 
