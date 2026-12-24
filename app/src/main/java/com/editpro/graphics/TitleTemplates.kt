package com.editpro.graphics

import com.editpro.model.TimelineClip
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Styling metadata for text background pills/boxes, drop shadow, template identity,
 * and entrance animation. Kept pure Kotlin (no Android imports) so it can be shared
 * cleanly across live preview, GPU export, project sidecar persistence, and JVM tests.
 */
data class TextBgStyle(
    val bgHex: String? = null,
    val bgAlpha: Float = 0.72f,
    val bgRadiusDp: Float = 6f,
    val bgPadH: Float = 10f,
    val bgPadV: Float = 5f,
    val shadow: Boolean = true,
    val templateId: String? = null,
    val animIn: String? = null
)

/**
 * A reusable Essential Graphics / documentary title preset targeting [TimelineClip] fields
 * plus optional [TextBgStyle] sidecar styling.
 */
data class TitleTemplate(
    val id: String,
    val label: String,
    val category: String,
    val defaultText: String,
    val textColor: String = "#ffffff",
    val fontSize: Int = 36,
    val strokeColor: String = "#000000",
    val strokeWidth: Float = 0f,
    val textAlign: String = "center",
    val verticalPosition: String = "center",
    val fontWeight: Int = 700,
    val fontId: String = "default",
    val x: Double = 0.0,
    val y: Double = 0.0,
    val durationSec: Double = 5.0,
    val bgStyle: TextBgStyle = TextBgStyle()
)

/**
 * Built-in documentary & Premiere-style Essential Graphics templates and pure animation helpers
 * shared between live preview and [com.editpro.gpu.GpuVideoExporter].
 */
object TitleTemplates {

    val all: List<TitleTemplate> = listOf(
        TitleTemplate(
            id = "lower-third-clean",
            label = "Lower Third Clean",
            category = "Lower Thirds",
            defaultText = "ALEX MERCER\nLead Investigator · Berlin",
            textColor = "#ffffff",
            fontSize = 30,
            strokeColor = "#000000",
            strokeWidth = 0f,
            textAlign = "left",
            verticalPosition = "bottom",
            fontWeight = 700,
            fontId = "sans-medium",
            x = 0.0,
            y = -4.0,
            durationSec = 5.5,
            bgStyle = TextBgStyle(
                bgHex = "#0f141c",
                bgAlpha = 0.84f,
                bgRadiusDp = 8f,
                bgPadH = 18f,
                bgPadV = 10f,
                shadow = true,
                templateId = "lower-third-clean",
                animIn = "fade-up"
            )
        ),
        TitleTemplate(
            id = "lower-third-minimal",
            label = "Lower Third Minimal",
            category = "Lower Thirds",
            defaultText = "DR. ELENA VANCE\nArchival Historian",
            textColor = "#f5f7fa",
            fontSize = 28,
            strokeColor = "#000000",
            strokeWidth = 0f,
            textAlign = "left",
            verticalPosition = "bottom",
            fontWeight = 600,
            fontId = "default",
            x = 0.0,
            y = -4.0,
            durationSec = 5.0,
            bgStyle = TextBgStyle(
                bgHex = null,
                bgAlpha = 0f,
                bgRadiusDp = 0f,
                bgPadH = 0f,
                bgPadV = 0f,
                shadow = true,
                templateId = "lower-third-minimal",
                animIn = "fade-up"
            )
        ),
        TitleTemplate(
            id = "lower-third-right",
            label = "Lower Third Right",
            category = "Lower Thirds",
            defaultText = "MARCUS COLE\nSenior Correspondent",
            textColor = "#ffffff",
            fontSize = 30,
            strokeColor = "#000000",
            strokeWidth = 0f,
            textAlign = "right",
            verticalPosition = "bottom",
            fontWeight = 700,
            fontId = "sans-medium",
            x = 0.0,
            y = -4.0,
            durationSec = 5.5,
            bgStyle = TextBgStyle(
                bgHex = "#101622",
                bgAlpha = 0.82f,
                bgRadiusDp = 8f,
                bgPadH = 18f,
                bgPadV = 10f,
                shadow = true,
                templateId = "lower-third-right",
                animIn = "fade-up"
            )
        ),
        TitleTemplate(
            id = "chapter-card",
            label = "Chapter Card",
            category = "Chapters",
            defaultText = "PART I\nTHE TURNING POINT",
            textColor = "#ffffff",
            fontSize = 58,
            strokeColor = "#000000",
            strokeWidth = 0f,
            textAlign = "center",
            verticalPosition = "center",
            fontWeight = 900,
            fontId = "sans-black",
            x = 0.0,
            y = 0.0,
            durationSec = 4.0,
            bgStyle = TextBgStyle(
                bgHex = null,
                bgAlpha = 0f,
                bgRadiusDp = 0f,
                bgPadH = 0f,
                bgPadV = 0f,
                shadow = true,
                templateId = "chapter-card",
                animIn = "fade-up"
            )
        ),
        TitleTemplate(
            id = "chapter-banner",
            label = "Chapter Banner",
            category = "Chapters",
            defaultText = "CHAPTER 02 · THE EVIDENCE",
            textColor = "#f4f6f9",
            fontSize = 22,
            strokeColor = "#000000",
            strokeWidth = 0f,
            textAlign = "center",
            verticalPosition = "top",
            fontWeight = 700,
            fontId = "condensed",
            x = 0.0,
            y = 0.0,
            durationSec = 4.0,
            bgStyle = TextBgStyle(
                bgHex = "#11161f",
                bgAlpha = 0.72f,
                bgRadiusDp = 16f,
                bgPadH = 20f,
                bgPadV = 8f,
                shadow = false,
                templateId = "chapter-banner",
                animIn = "fade-up"
            )
        ),
        TitleTemplate(
            id = "quote-callout",
            label = "Quote Callout",
            category = "Callouts",
            defaultText = "\"History does not repeat itself,\nbut it often rhymes.\"\n— ARCHIVAL DISPATCH",
            textColor = "#f7f3ea",
            fontSize = 32,
            strokeColor = "#000000",
            strokeWidth = 0f,
            textAlign = "center",
            verticalPosition = "center",
            fontWeight = 600,
            fontId = "serif",
            x = 0.0,
            y = 0.0,
            durationSec = 6.0,
            bgStyle = TextBgStyle(
                bgHex = "#0c0f14",
                bgAlpha = 0.80f,
                bgRadiusDp = 10f,
                bgPadH = 26f,
                bgPadV = 18f,
                shadow = true,
                templateId = "quote-callout",
                animIn = "fade-up"
            )
        ),
        TitleTemplate(
            id = "date-stamp",
            label = "Date Stamp",
            category = "Stamps",
            defaultText = "OCT 1989 · BERLIN",
            textColor = "#f2efe9",
            fontSize = 24,
            strokeColor = "#000000",
            strokeWidth = 0f,
            textAlign = "left",
            verticalPosition = "top",
            fontWeight = 700,
            fontId = "mono",
            x = 0.0,
            y = 0.0,
            durationSec = 4.5,
            bgStyle = TextBgStyle(
                bgHex = "#0d1117",
                bgAlpha = 0.76f,
                bgRadiusDp = 4f,
                bgPadH = 14f,
                bgPadV = 7f,
                shadow = false,
                templateId = "date-stamp",
                animIn = "typewriter"
            )
        ),
        TitleTemplate(
            id = "location-tag",
            label = "Location Tag",
            category = "Stamps",
            defaultText = "ZURICH · 47.37° N",
            textColor = "#e8edf5",
            fontSize = 20,
            strokeColor = "#000000",
            strokeWidth = 0f,
            textAlign = "left",
            verticalPosition = "bottom",
            fontWeight = 600,
            fontId = "mono",
            x = 0.0,
            y = -3.0,
            durationSec = 4.0,
            bgStyle = TextBgStyle(
                bgHex = "#0b0f16",
                bgAlpha = 0.78f,
                bgRadiusDp = 5f,
                bgPadH = 12f,
                bgPadV = 6f,
                shadow = false,
                templateId = "location-tag",
                animIn = "typewriter"
            )
        ),
        TitleTemplate(
            id = "subtitle-caption",
            label = "Subtitle Caption",
            category = "Captions",
            defaultText = "When the signal returned, everything changed.",
            textColor = "#ffffff",
            fontSize = 28,
            strokeColor = "#000000",
            strokeWidth = 0f,
            textAlign = "center",
            verticalPosition = "bottom",
            fontWeight = 600,
            fontId = "default",
            x = 0.0,
            y = 0.0,
            durationSec = 4.0,
            bgStyle = TextBgStyle(
                bgHex = "#000000",
                bgAlpha = 0.72f,
                bgRadiusDp = 6f,
                bgPadH = 16f,
                bgPadV = 8f,
                shadow = false,
                templateId = "subtitle-caption",
                animIn = "none"
            )
        ),
        TitleTemplate(
            id = "big-stat",
            label = "Big Stat",
            category = "Callouts",
            defaultText = "74%\nOF GLOBAL TRAFFIC",
            textColor = "#ffffff",
            fontSize = 72,
            strokeColor = "#000000",
            strokeWidth = 2.5f,
            textAlign = "center",
            verticalPosition = "center",
            fontWeight = 900,
            fontId = "sans-black",
            x = 0.0,
            y = 0.0,
            durationSec = 3.5,
            bgStyle = TextBgStyle(
                bgHex = null,
                bgAlpha = 0f,
                bgRadiusDp = 0f,
                bgPadH = 0f,
                bgPadV = 0f,
                shadow = true,
                templateId = "big-stat",
                animIn = "pop"
            )
        ),
        TitleTemplate(
            id = "source-credit",
            label = "Source Credit",
            category = "Stamps",
            defaultText = "SOURCE: NATIONAL ARCHIVE · 1974",
            textColor = "#d9dfe8",
            fontSize = 18,
            strokeColor = "#000000",
            strokeWidth = 0f,
            textAlign = "right",
            verticalPosition = "top",
            fontWeight = 500,
            fontId = "mono",
            x = 0.0,
            y = 0.0,
            durationSec = 4.5,
            bgStyle = TextBgStyle(
                bgHex = "#0a0d12",
                bgAlpha = 0.58f,
                bgRadiusDp = 4f,
                bgPadH = 10f,
                bgPadV = 5f,
                shadow = false,
                templateId = "source-credit",
                animIn = "fade-up"
            )
        ),
        TitleTemplate(
            id = "breaking-badge",
            label = "Breaking Badge",
            category = "Callouts",
            defaultText = "DEVELOPING STORY",
            textColor = "#ffffff",
            fontSize = 26,
            strokeColor = "#000000",
            strokeWidth = 0f,
            textAlign = "left",
            verticalPosition = "top",
            fontWeight = 900,
            fontId = "sans-black",
            x = 0.0,
            y = 0.0,
            durationSec = 4.0,
            bgStyle = TextBgStyle(
                bgHex = "#c81e1e",
                bgAlpha = 0.94f,
                bgRadiusDp = 5f,
                bgPadH = 16f,
                bgPadV = 8f,
                shadow = true,
                templateId = "breaking-badge",
                animIn = "pop"
            )
        )
    )

    fun findById(id: String?): TitleTemplate? =
        if (id.isNullOrBlank()) null else all.firstOrNull { it.id == id }

    fun categories(): List<String> = all.map { it.category }.distinct()

    fun byCategory(category: String): List<TitleTemplate> =
        all.filter { it.category.equals(category, ignoreCase = true) }

    /**
     * Applies [template]'s typography, alignment, stroke, shadow, and position to [clip]
     * without mutating timing, id, track, or keyframes. Existing non-placeholder text is
     * preserved unless [replaceText] is `true`.
     */
    fun applyToClip(
        clip: TimelineClip,
        template: TitleTemplate,
        replaceText: Boolean = false
    ): TimelineClip = clip.copy(
        text = if (replaceText || clip.text.isBlank() || clip.text == "Text") template.defaultText else clip.text,
        textColor = template.textColor,
        fontSize = template.fontSize,
        strokeColor = template.strokeColor,
        strokeWidth = template.strokeWidth,
        textAlign = template.textAlign,
        verticalPosition = template.verticalPosition,
        fontWeight = template.fontWeight,
        shadow = template.bgStyle.shadow,
        x = template.x,
        y = template.y,
        label = template.label
    )

    /**
     * Returns the visible prefix of [text] for a typewriter reveal at normalized [progress] (`0..1`).
     * Surrogate-pair safe so emoji/astral glyphs are never split across frames.
     */
    fun typewriterSlice(text: String, progress: Double): String {
        if (text.isEmpty()) return ""
        val p = progress.coerceIn(0.0, 1.0)
        if (p <= 0.0) return ""
        if (p >= 1.0) return text
        var end = ceil(text.length * p).toInt().coerceIn(0, text.length)
        if (end in 1 until text.length && Character.isHighSurrogate(text[end - 1])) {
            end += 1
        }
        return text.substring(0, end.coerceAtMost(text.length))
    }

    /**
     * Computes `(alpha, yOffsetFraction)` for a documentary fade-up title/caption entrance and
     * clean fade-out exit. Positive `yOffsetFraction` shifts text slightly below its rest position
     * so it settles smoothly upward using `easeOutQuart`.
     */
    fun captionFadeUpOffset(progress: Double, durationSec: Double): Pair<Float, Float> {
        val dur = max(0.1, durationSec)
        val p = progress.coerceIn(0.0, 1.0)
        val elapsed = p * dur
        val fadeInSec = min(0.38, dur * 0.30)
        val fadeOutSec = min(0.28, dur * 0.22)
        return when {
            elapsed < fadeInSec -> {
                val u = (elapsed / fadeInSec).coerceIn(0.0, 1.0)
                val eased = 1.0 - (1.0 - u).pow(4.0)
                eased.toFloat().coerceIn(0f, 1f) to ((1.0 - eased) * 0.045).toFloat()
            }
            dur - elapsed < fadeOutSec -> {
                val u = ((dur - elapsed) / fadeOutSec).coerceIn(0.0, 1.0)
                (u * u).toFloat().coerceIn(0f, 1f) to 0f
            }
            else -> 1f to 0f
        }
    }

    /**
     * Computes `(alpha, scale)` for a snappy callout pop entrance using `easeOutBack`.
     */
    fun captionPopTransform(progress: Double, durationSec: Double): Pair<Float, Float> {
        val dur = max(0.1, durationSec)
        val p = progress.coerceIn(0.0, 1.0)
        val elapsed = p * dur
        val popInSec = min(0.28, dur * 0.25)
        val fadeOutSec = min(0.22, dur * 0.18)
        return when {
            elapsed < popInSec -> {
                val u = (elapsed / popInSec).coerceIn(0.0, 1.0)
                val c1 = 1.70158
                val c3 = c1 + 1.0
                val eased = 1.0 + c3 * (u - 1.0).pow(3.0) + c1 * (u - 1.0).pow(2.0)
                val alpha = (u * 1.6).coerceIn(0.0, 1.0).toFloat()
                val scale = (0.82 + 0.18 * eased).toFloat().coerceIn(0.5f, 1.25f)
                alpha to scale
            }
            dur - elapsed < fadeOutSec -> {
                val u = ((dur - elapsed) / fadeOutSec).coerceIn(0.0, 1.0)
                (u * u).toFloat().coerceIn(0f, 1f) to 1f
            }
            else -> 1f to 1f
        }
    }
}
