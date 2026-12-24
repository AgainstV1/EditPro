package com.editpro.fonts

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.text.font.FontFamily
import java.io.File

/** Built-in system font or user-imported `.ttf`/`.otf` font stored in `filesDir/fonts/`. */
data class EditorFont(
    val id: String,
    val label: String,
    val filePath: String? = null
) {
    val isCustom: Boolean get() = filePath != null
}

/**
 * Manages EditPro's built-in Android typeface collection plus imported `.ttf`/`.otf` fonts.
 * Works identically for live Compose preview (`composeFontFamily`) and GPU export (`androidTypeface`).
 */
object EditorFontLibrary {

    private val typefaceCache = mutableMapOf<String, Typeface>()

    val builtIn: List<EditorFont> = listOf(
        EditorFont("default", "Sans"),
        EditorFont("sans-light", "Light"),
        EditorFont("sans-medium", "Medium"),
        EditorFont("sans-black", "Heavy"),
        EditorFont("condensed", "Cond"),
        EditorFont("serif", "Serif"),
        EditorFont("mono", "Mono"),
        EditorFont("casual", "Casual"),
        EditorFont("cursive", "Script")
    )

    private fun fontsDir(context: Context): File =
        File(context.filesDir, "fonts").apply { mkdirs() }

    fun loadCustom(context: Context): List<EditorFont> {
        val dir = fontsDir(context)
        return dir.listFiles { f ->
            val n = f.name.lowercase()
            f.isFile && (n.endsWith(".ttf") || n.endsWith(".otf"))
        }?.sortedBy { it.name.lowercase() }?.map { f ->
            val base = f.nameWithoutExtension
                .replace(Regex("[_-]+"), " ")
                .trim()
                .take(18)
                .ifEmpty { "Font" }
            EditorFont(
                id = "custom:${f.name}",
                label = base,
                filePath = f.absolutePath
            )
        } ?: emptyList()
    }

    private const val MAX_FONT_BYTES = 16L * 1024L * 1024L

    /** Copies a user-picked `.ttf`/`.otf` URI into `filesDir/fonts/` and returns the created [EditorFont]. */
    fun importFont(context: Context, uri: Uri): Result<EditorFont> = runCatching {
        val scheme = uri.scheme?.lowercase()
        require(scheme == "content" || scheme == "file") { "Unsupported font URI" }
        val rawName = queryDisplayName(context, uri) ?: "custom_${System.currentTimeMillis()}.ttf"
        val lower = rawName.lowercase()
        val ext = when {
            lower.endsWith(".otf") -> ".otf"
            else -> ".ttf"
        }
        val baseStem = rawName.substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9_-]+"), "_")
            .trim('_')
            .take(32)
            .ifEmpty { "font_${System.currentTimeMillis()}" }
        val dir = fontsDir(context)
        var stem = baseStem
        var target = File(dir, "$stem$ext")
        var suffix = 2
        while (target.exists() && suffix < 1000) {
            stem = "${baseStem}_$suffix"
            target = File(dir, "$stem$ext")
            suffix++
        }
        var total = 0L
        val buf = ByteArray(16 * 1024)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_FONT_BYTES) {
                            throw IllegalStateException("Font exceeds 16 MB limit")
                        }
                        output.write(buf, 0, read)
                    }
                }
            } ?: error("Cannot read font file")
        } catch (t: Throwable) {
            target.delete()
            throw t
        }

        // Verify Android can actually parse the typeface before keeping it
        val tf = runCatching { Typeface.createFromFile(target) }.getOrNull()
        if (tf == null || target.length() < 64L) {
            target.delete()
            error("Invalid font file")
        }
        val id = "custom:${target.name}"
        synchronized(typefaceCache) { typefaceCache[id] = tf }
        EditorFont(
            id = id,
            label = stem.replace(Regex("[_-]+"), " ").take(18).ifEmpty { "Font" },
            filePath = target.absolutePath
        )
    }

    fun deleteCustom(context: Context, fontId: String): Boolean {
        if (!fontId.startsWith("custom:")) return false
        val name = fontId.removePrefix("custom:")
        if (name.isBlank() || name.contains('/') || name.contains('\\') || name.contains("..")) return false
        val dir = fontsDir(context)
        val file = File(dir, name)
        val canonicalParent = runCatching { dir.canonicalPath }.getOrNull() ?: return false
        val canonicalFile = runCatching { file.canonicalPath }.getOrNull() ?: return false
        if (!canonicalFile.startsWith("$canonicalParent${File.separator}")) return false
        synchronized(typefaceCache) { typefaceCache.remove(fontId) }
        return file.delete()
    }

    fun androidTypeface(fontId: String?, customFonts: List<EditorFont>, bold: Boolean = true): Typeface {
        val id = fontId ?: "default"
        val style = if (bold) Typeface.BOLD else Typeface.NORMAL
        if (id.startsWith("custom:")) {
            val cached = synchronized(typefaceCache) { typefaceCache[id] }
            if (cached != null) return if (bold && !cached.isBold) Typeface.create(cached, style) else cached
            val path = customFonts.firstOrNull { it.id == id }?.filePath
            if (path != null && File(path).exists()) {
                val loaded = runCatching { Typeface.createFromFile(path) }.getOrNull()
                if (loaded != null) {
                    synchronized(typefaceCache) { typefaceCache[id] = loaded }
                    return if (bold && !loaded.isBold) Typeface.create(loaded, style) else loaded
                }
            }
        }
        return when (id) {
            "sans-light" -> Typeface.create("sans-serif-light", style)
            "sans-medium" -> Typeface.create("sans-serif-medium", style)
            "sans-black" -> Typeface.create("sans-serif-black", style)
            "condensed" -> Typeface.create("sans-serif-condensed", style)
            "serif" -> Typeface.create(Typeface.SERIF, style)
            "mono" -> Typeface.create(Typeface.MONOSPACE, style)
            "casual" -> Typeface.create("casual", style)
            "cursive" -> Typeface.create("cursive", style)
            else -> Typeface.create(Typeface.DEFAULT, style)
        }
    }

    fun composeFontFamily(fontId: String?, customFonts: List<EditorFont>): FontFamily {
        val id = fontId ?: "default"
        if (id.startsWith("custom:")) {
            return FontFamily(androidTypeface(id, customFonts, bold = false))
        }
        return when (id) {
            "serif" -> FontFamily.Serif
            "mono" -> FontFamily.Monospace
            "cursive" -> FontFamily.Cursive
            "sans-light", "sans-medium", "sans-black", "condensed", "casual" ->
                FontFamily(androidTypeface(id, customFonts, bold = false))
            else -> FontFamily.SansSerif
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
