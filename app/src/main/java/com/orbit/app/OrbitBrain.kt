package com.orbit.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object OrbitBrain {

    fun msg(role: String, content: String): JSONObject {
        val o = JSONObject()
        o.put("role", role)
        o.put("content", content)
        return o
    }

    // Groq first. If Groq fails, Gemini is used automatically.
    fun ask(history: JSONArray, system: String, groqKey: String, geminiKey: String): String {
        if (groqKey.isNotEmpty()) {
            try {
                return callGroq(history, system, groqKey)
            } catch (e: Exception) {
                // Groq failed, fall through to Gemini
            }
        }
        if (geminiKey.isEmpty()) throw Exception("Settings mein API key daalo")
        return callGemini(history, system, geminiKey)
    }

    private fun callGroq(history: JSONArray, system: String, key: String): String {
        val messages = JSONArray()
        messages.put(msg("system", system))
        for (i in 0 until history.length()) {
            messages.put(history.getJSONObject(i))
        }
        val body = JSONObject()
        body.put("model", "llama-3.3-70b-versatile")
        body.put("messages", messages)
        val headers = HashMap<String, String>()
        headers["Authorization"] = "Bearer " + key
        val resp = post("https://api.groq.com/openai/v1/chat/completions", body, headers)
        return JSONObject(resp).getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content")
    }

    private fun callGemini(history: JSONArray, system: String, key: String): String {
        val contents = JSONArray()
        for (i in 0 until history.length()) {
            val m = history.getJSONObject(i)
            val role = if (m.getString("role") == "assistant") "model" else "user"
            val part = JSONObject()
            part.put("text", m.getString("content"))
            val parts = JSONArray()
            parts.put(part)
            val item = JSONObject()
            item.put("role", role)
            item.put("parts", parts)
            contents.put(item)
        }
        val sysPart = JSONObject()
        sysPart.put("text", system)
        val sysParts = JSONArray()
        sysParts.put(sysPart)
        val sysObj = JSONObject()
        sysObj.put("parts", sysParts)

        val body = JSONObject()
        body.put("systemInstruction", sysObj)
        body.put("contents", contents)

        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-1.5-flash:generateContent?key=" + key
        val resp = post(url, body, HashMap<String, String>())
        return JSONObject(resp).getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
    }

    // Photo goes to the Groq vision model
    fun analyzePhoto(base64Jpeg: String, key: String): String {
        val askPart = JSONObject()
        askPart.put("type", "text")
        askPart.put("text", "Is photo mein kya hai? Short mein batao, aur usi language mein jawab do jis mein user bolta hai.")

        val urlObj = JSONObject()
        urlObj.put("url", "data:image/jpeg;base64," + base64Jpeg)
        val imagePart = JSONObject()
        imagePart.put("type", "image_url")
        imagePart.put("image_url", urlObj)

        val content = JSONArray()
        content.put(askPart)
        content.put(imagePart)

        val userMsg = JSONObject()
        userMsg.put("role", "user")
        userMsg.put("content", content)

        val messages = JSONArray()
        messages.put(userMsg)

        val body = JSONObject()
        body.put("model", "meta-llama/llama-4-scout-17b-16e-instruct")
        body.put("messages", messages)

        val headers = HashMap<String, String>()
        headers["Authorization"] = "Bearer " + key
        val resp = post("https://api.groq.com/openai/v1/chat/completions", body, headers)
        return JSONObject(resp).getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content")
    }

    private fun post(url: String, body: JSONObject, headers: Map<String, String>): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/json")
        for ((k, v) in headers) {
            conn.setRequestProperty(k, v)
        }
        conn.doOutput = true
        conn.connectTimeout = 15000
        conn.readTimeout = 60000
        val out = conn.outputStream
        out.write(body.toString().toByteArray())
        out.close()
        if (conn.responseCode < 200 || conn.responseCode > 299) {
            throw Exception("Server error " + conn.responseCode)
        }
        return conn.inputStream.bufferedReader().readText()
    }
}
