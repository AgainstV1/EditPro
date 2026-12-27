package com.editpro.ai

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Talks to the local AI gateway (ai-gateway on 127.0.0.1:8787, started from Termux).
 *
 * The gateway wakes its Python backend on the first call and lets it go idle again, so every
 * call here may take a few seconds just to start. Nothing leaves the device.
 *
 * Files are sent as raw bytes: the app's own storage is not readable by the gateway process.
 */
object LocalAi {

    const val BASE = "http://127.0.0.1:8787"

    data class GatewayStatus(val gatewayUp: Boolean, val backendRunning: Boolean)

    data class Transcript(val text: String, val srt: String)

    private const val CONNECT_TIMEOUT_MS = 2_500
    private const val READ_TIMEOUT_MS = 180_000

    /** True when the gateway answers at all. Never wakes the backend. */
    fun status(): GatewayStatus? {
        val body = get("/gateway/status") ?: return null
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        return GatewayStatus(
            gatewayUp = true,
            backendRunning = json.optBoolean("backend_running", false)
        )
    }

    /** Speech to subtitles. Accepts audio or video; the gateway converts with ffmpeg. */
    fun transcribe(file: File): Transcript? {
        val body = post("/transcribe", file.readBytes()) ?: return null
        val json = runCatching { JSONObject(String(body)) }.getOrNull() ?: return null
        val srt = json.optString("srt", "")
        val text = json.optString("text", "")
        if (srt.isBlank() && text.isBlank()) return null
        return Transcript(text = text, srt = srt)
    }

    /** Denoised audio, as returned by the gateway (wav/m4a). */
    fun denoise(file: File, mix: Float = 0.85f): ByteArray? =
        post("/denoise?mix=$mix", file.readBytes())

    /** RGBA PNG cutout of the subject. */
    fun removeBackground(file: File): ByteArray? =
        post("/remove-background", file.readBytes())

    /** Face boxes in the image, as fractions of width/height. */
    fun faceDetect(file: File): List<FloatArray>? {
        val body = post("/face-detect", file.readBytes()) ?: return null
        val json = runCatching { JSONObject(String(body)) }.getOrNull() ?: return null
        val faces = json.optJSONArray("faces") ?: return emptyList()
        val out = ArrayList<FloatArray>()
        for (i in 0 until faces.length()) {
            val f = faces.optJSONObject(i) ?: continue
            val x = f.optDouble("x", Double.NaN)
            val y = f.optDouble("y", Double.NaN)
            val w = f.optDouble("w", f.optDouble("width", Double.NaN))
            val h = f.optDouble("h", f.optDouble("height", Double.NaN))
            if (x.isFinite() && y.isFinite() && w.isFinite() && h.isFinite()) {
                out.add(floatArrayOf(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat()))
            }
        }
        return out
    }

    /** Unload the models and stop the backend; the next call wakes it again. */
    fun stopBackend(): Boolean = post("/stop", ByteArray(0)) != null

    // ------------------------------------------------------------------ http

    private fun get(path: String): String? = try {
        val conn = URL(BASE + path).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = CONNECT_TIMEOUT_MS
        conn.readTimeout = CONNECT_TIMEOUT_MS
        if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().use { it.readText() } else null
    } catch (e: Exception) {
        null
    }

    private fun post(path: String, body: ByteArray): ByteArray? = try {
        val conn = URL(BASE + path).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = CONNECT_TIMEOUT_MS
        conn.readTimeout = READ_TIMEOUT_MS
        conn.setRequestProperty("Content-Type", "application/octet-stream")
        conn.setFixedLengthStreamingMode(body.size)
        conn.outputStream.use { it.write(body) }
        if (conn.responseCode in 200..299) conn.inputStream.use { it.readBytes() } else null
    } catch (e: Exception) {
        null
    }
}
