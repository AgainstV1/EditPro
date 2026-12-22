package com.editpro.effects

/** What a JSON effect describes. */
enum class EffectKind { TRANSITION, LOOK, ANIMATION }

/**
 * The shapes the renderer knows how to build. A JSON file picks one; it cannot invent a new one,
 * because that would mean executing arbitrary geometry from a file.
 */
enum class Primitive { PLANE, CUBE, FOLD, PAGE, SHARDS }

/** Which side of a transition a layer comes from. */
enum class LayerSource { OUTGOING, INCOMING }

data class CameraKey(
    val distance: Double,
    val yawDeg: Double,
    val pitchDeg: Double
)

data class Grade(
    val brightness: Double = 100.0,
    val contrast: Double = 100.0,
    val saturation: Double = 100.0,
    val temperature: Double = 0.0,
    val vignette: Double = 0.0
)

data class LayerBinding(val source: LayerSource, val face: String)

/**
 * A fully validated effect. Anything that reaches this type has passed [EffectParser], so the
 * renderer can trust every field and never re-check.
 */
data class EffectDefinition(
    val id: String,
    val name: String,
    val kind: EffectKind,
    val durationSec: Double = 0.8,
    val primitive: Primitive? = null,
    val easing: String = "easeInOut",
    val cameraStart: CameraKey? = null,
    val cameraEnd: CameraKey? = null,
    val layers: List<LayerBinding> = emptyList(),
    val params: Map<String, Double> = emptyMap(),
    val grade: Grade? = null
)
