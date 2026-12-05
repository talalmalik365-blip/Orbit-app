package com.orbit.app

import android.Manifest
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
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
    val accent: String,      // glow colour for text and selected pill
    val background: String,  // screen background colour
    val personality: String  // how Orbit talks in this mode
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

        // Header: title + settings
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
        header.addView(TextView(this).apply {
            text = "⚙"
            textSize = 22f
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(4), dp(4), dp(4))
            setOnClickListener { showSettings() }
        })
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
            addBubble("Hi, main Orbit hoon. Kuch bhi poochho, Hindi, Urdu, English ya Hinglish mein.", false)
        } else {
            for (i in 0 until history.length()) {
                val m = history.getJSONObject(i)
                addBubble(m.getString("content"), m.getString("role") == "user", animate = false)
            }
        }
    }

    // ---------- Voice: speak replies ----------
    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("en", "IN")
        }
    }

    private fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "orbit-reply")
    }

    // Tap mic: stops Orbit if it is talking, then listens to you (interrupt)
    private fun onMicTapped() {
        tts?.stop()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        startListening()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startListening()
        } else if (requestCode == 1) {
            addBubble("Mic ki permission zaroori hai.", false)
        }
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

    // ---------- Modes: smooth colour change + highlighted pill ----------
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

    // ---------- Chat + memory ----------
    private fun send() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.setText("")
        tts?.stop()
        addBubble(text, true)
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

    // Keep the last 40 messages so the phone stays fast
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
        for (i in 0 until history.length()) messages.put(history.getJSONObject(i))

        val body = JSONObject()
            .put("model", "llama-3.3-70b-versatile")
            .put("messages", messages)

        val conn = URL("https://api.groq.com/openai/v1/chat/completions").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Authorization", "Bearer $key")
        conn.doOutput = true
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.outputStream.use { it.write(body.toString().toByteArray()) }

        if (conn.responseCode !in 200..299) throw Exception("Groq error ${conn.responseCode}")
        val resp = conn.inputStream.bufferedReader().readText()
        return JSONObject(resp).getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content")
    }

    private fun callGemini(key: String): String {
        val contents = JSONArray()
        for (i in 0 until history.length()) {
            val m = history.getJSONObject(i)
            val role = if (m.getString("role") == "assistant") "model" else "user"
            contents.put(
                JSONObject()
                    .put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", m.getString("content"))))
            )
        }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt()))))
            .put("contents", contents)

        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-1.5-flash:generateContent?key=$key"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/json")
        conn.doOutput = true
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.outputStream.use { it.write(body.toString().toByteArray()) }

        if (conn.responseCode !in 200..299) throw Exception("Gemini error ${conn.responseCode}")
        val resp = conn.inputStream.bufferedReader().readText()
        return JSONObject(resp).getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
    }

    // ---------- Settings: keys + clear memory ----------
    private fun showSettings() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(10))
        }
        val groqField = EditText(this).apply {
            hint = "Groq API key"
            setText(prefs.getString("groq", ""))
        }
        val geminiField = EditText(this).apply {
            hint = "Gemini API key (backup)"
            setText(prefs.getString("gemini", ""))
        }
        layout.addView(groqField)
        layout.addView(geminiField)

        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setView(layout)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit()
                    .putString("groq", groqField.text.toString().trim())
                    .putString("gemini", geminiField.text.toString().trim())
                    .apply()
                addBubble("Keys save ho gayi hain.", false)
            }
            .setNeutralButton("Clear memory") { _, _ ->
                history = JSONArray()
                prefs.edit().remove("history").apply()
                chatBox.removeAllViews()
                addBubble("Memory clear ho gayi hai.", false)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- UI helpers ----------
    private fun addBubble(text: String, fromUser: Boolean, animate: Boolean = true): TextView {
        val tv = TextView(this).apply {
            this.text = text
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            glass(this, 20, if (fromUser) 60 else 35)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = if (fromUser) Gravity.END else Gravity.START
                setMargins(if (fromUser) dp(48) else 0, dp(6), if (fromUser) 0 else dp(48), dp(6))
            }
            if (animate) {
                alpha = 0f
                translationY = dp(12).toFloat()
            }
        }
        chatBox.addView(tv)
        if (animate) tv.animate().alpha(1f).translationY(0f).setDuration(250).start()
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        return tv
    }

    // Liquid glass look: soft top-to-bottom shine, rounded, thin light border
    private fun glass(view: View, radiusDp: Int, alpha: Int) {
        view.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(minOf(alpha + 30, 255), 255, 255, 255),
                Color.argb(alpha, 255, 255, 255)
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.argb(90, 255, 255, 255))
        }
    }

    private fun msg(role: String, content: String): JSONObject =
        JSONObject().put("role", role).put("content", content)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        tts?.shutdown()
        recognizer?.destroy()
        io.shutdown()
        super.onDestroy()
    }
}
