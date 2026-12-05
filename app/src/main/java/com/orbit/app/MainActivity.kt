package com.orbit.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private val history = JSONArray()
    private lateinit var root: LinearLayout
    private lateinit var chatBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var prefs: android.content.SharedPreferences
    private var modeName = "Normal"

    // name, accent colour, background colour
    private val modes = listOf(
        Triple("Normal", "#A78BFA", "#0B1020"),
        Triple("Work", "#60A5FA", "#0B1220"),
        Triple("Focus", "#34D399", "#07150F"),
        Triple("Study", "#FBBF24", "#1A1305"),
        Triple("Night", "#FB923C", "#05050A"),
        Triple("Game", "#F43F5E", "#120508"),
        Triple("Friend", "#F472B6", "#140B12")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("orbit", Context.MODE_PRIVATE)

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(40), dp(16), dp(12))
            setBackgroundColor(Color.parseColor(modes[0].third))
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
            modeRow.addView(TextView(this).apply {
                text = mode.first
                setTextColor(Color.WHITE)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                glass(this, 20, 45)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, dp(8), 0) }
                setOnClickListener { selectMode(index) }
            })
        }
        modeScroll.addView(modeRow)
        root.addView(modeScroll)

        // Chat area
        scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        chatBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(chatBox)
        root.addView(scroll)

        addBubble("Hi, main Orbit hoon. Kuch bhi poochho, Hindi, Urdu, English ya Hinglish mein.", false)

        // Input row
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
            text = "➤"
            textSize = 22f
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(8), dp(4), dp(8))
            setOnClickListener { send() }
        })
        root.addView(inputRow)

        setContentView(root)
    }

    private fun selectMode(index: Int) {
        val mode = modes[index]
        modeName = mode.first
        root.setBackgroundColor(Color.parseColor(mode.third))
        addBubble("Mode: ${mode.first}", false)
    }

    private fun send() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.setText("")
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
        return answer
    }

    private fun systemPrompt(): String =
        "You are Orbit, a friendly personal assistant. Reply in the same language the user uses " +
        "(English, Hindi, Urdu or Hinglish). Current mode: $modeName. Keep answers short and clear."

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
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun addBubble(text: String, fromUser: Boolean): TextView {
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
            alpha = 0f
            translationY = dp(12).toFloat()
        }
        chatBox.addView(tv)
        tv.animate().alpha(1f).translationY(0f).setDuration(250).start()
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        return tv
    }

    private fun glass(view: View, radiusDp: Int, alpha: Int) {
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.argb(alpha, 255, 255, 255))
            setStroke(dp(1), Color.argb(90, 255, 255, 255))
        }
    }

    private fun msg(role: String, content: String): JSONObject =
        JSONObject().put("role", role).put("content", content)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
