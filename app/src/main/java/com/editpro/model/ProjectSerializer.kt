package com.editpro.model

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

data class ProjectDocument(
    val format: String = "filmcraft-project",
    val version: Int = 2,
    val name: String,
    val createdAt: String = Instant.now().toString(),
    val settings: ProjectSettings,
    val clips: List<TimelineClip>,
    val markers: List<TimelineMarker>,
    val assets: List<MediaAsset>
)

object ProjectSerializer {

    fun serializeProject(
        name: String,
        settings: ProjectSettings,
        clips: List<TimelineClip>,
        markers: List<TimelineMarker>,
        assets: List<MediaAsset>
    ): String {
        val root = JSONObject()
        root.put("format", "filmcraft-project")
        root.put("version", 2)
        root.put("name", name)
        root.put("createdAt", Instant.now().toString())
        root.put("settings", JSONObject().apply {
            put("width", settings.width)
            put("height", settings.height)
            put("fps", settings.fps)
        })
        root.put("clips", JSONArray().apply {
            clips.forEach { put(clipToJson(it)) }
        })
        root.put("markers", JSONArray().apply {
            markers.forEach { m ->
                put(JSONObject().apply {
                    put("time", m.time)
                    put("label", m.label)
                })
            }
        })
        root.put("assets", JSONArray().apply {
            assets.forEach { a ->
                put(JSONObject().apply {
                    put("id", a.id)
                    put("name", a.name)
                    put("type", a.mimeType)
                    put("kind", a.kind.id)
                    put("size", a.sizeBytes)
                    put("duration", a.durationSec)
                    put("durationGuess", a.durationGuess)
                    put("bin", a.bin)
                    put("favorite", a.favorite)
                    if (a.colorHex != null) put("color", a.colorHex)
                    if (a.uriString != null) put("uriString", a.uriString)
                    if (a.localPath != null) put("localPath", a.localPath)
                })
            }
        })
        root.put("note", "Portable EditPro / Filmcraft edit decision list.")
        return root.toString(2)
    }

    private fun JSONObject.finiteDouble(key: String, fallback: Double): Double {
        val v = optDouble(key, fallback)
        return if (v.isFinite()) v else fallback
    }

    fun deserializeProject(rawJson: String): ProjectDocument {
        val obj = JSONObject(rawJson)
        val fmt = obj.optString("format", "")
        require(fmt == "filmcraft-project") { "Not a valid Filmcraft / EditPro project file" }
        val name = obj.optString("name", "Imported Project")
        val createdAt = obj.optString("createdAt", "").ifBlank { Instant.now().toString() }
        val settingsObj = obj.optJSONObject("settings")
        val settings = ProjectSettings(
            width = settingsObj?.optInt("width", 1280) ?: 1280,
            height = settingsObj?.optInt("height", 720) ?: 720,
            fps = settingsObj?.optInt("fps", 30) ?: 30
        )
        val clipsArr = obj.optJSONArray("clips") ?: JSONArray()
        val clips = (0 until clipsArr.length()).mapNotNull { i ->
            clipsArr.optJSONObject(i)?.let { jsonToClip(it) }
        }
        val markersArr = obj.optJSONArray("markers") ?: JSONArray()
        val markers = (0 until markersArr.length()).mapNotNull { i ->
            markersArr.optJSONObject(i)?.let {
                TimelineMarker(
                    time = it.finiteDouble("time", 0.0).coerceAtLeast(0.0),
                    label = it.optString("label", "Marker")
                )
            }
        }
        val assetsArr = obj.optJSONArray("assets") ?: JSONArray()
        val assets = (0 until assetsArr.length()).mapNotNull { i ->
            assetsArr.optJSONObject(i)?.let {
                MediaAsset(
                    id = it.optString("id", generateUid()),
                    name = it.optString("name", "Asset"),
                    mimeType = it.optString("type", ""),
                    kind = AssetKind.fromId(it.optString("kind", "video")),
                    sizeBytes = it.optLong("size", 0L),
                    durationSec = it.finiteDouble("duration", 5.0).coerceAtLeast(0.0),
                    durationGuess = it.optBoolean("durationGuess", false),
                    bin = it.optString("bin", "Imported"),
                    favorite = it.optBoolean("favorite", false),
                    colorHex = it.optString("color").takeIf { c -> c.isNotEmpty() },
                    uriString = it.optString("uriString").takeIf { u -> u.isNotEmpty() },
                    localPath = it.optString("localPath").takeIf { p -> p.isNotEmpty() }
                )
            }
        }
        return ProjectDocument(
            name = name,
            createdAt = createdAt,
            settings = settings,
            clips = clips,
            markers = markers,
            assets = assets
        )
    }

    fun clipToJson(c: TimelineClip): JSONObject = JSONObject().apply {
        put("id", c.id)
        if (c.assetId != null) put("assetId", c.assetId) else put("assetId", JSONObject.NULL)
        put("track", c.track.key)
        put("startAt", c.startAt)
        put("trimIn", c.trimIn)
        put("trimOut", c.trimOut)
        put("filters", filtersToJson(c.filters))
        put("rig", rigToJson(c.rig))
        put("volume", c.volume)
        put("text", c.text)
        put("fontSize", c.fontSize)
        put("fontFamily", c.fontFamily)
        put("fontWeight", c.fontWeight)
        put("textColor", c.textColor)
        put("textAlign", c.textAlign)
        put("verticalPosition", c.verticalPosition)
        put("strokeColor", c.strokeColor)
        put("strokeWidth", c.strokeWidth.toDouble())
        put("textGlowColor", c.textGlowColor)
        put("textGlowStrength", c.textGlowStrength.toDouble())
        put("shadow", c.shadow)
        put("opacity", c.opacity)
        put("scale", c.scale)
        put("rotation", c.rotation)
        put("x", c.x)
        put("y", c.y)
        put("flipH", c.flipH)
        put("flipV", c.flipV)
        put("cropLeft", c.cropLeft)
        put("cropTop", c.cropTop)
        put("cropRight", c.cropRight)
        put("cropBottom", c.cropBottom)
        put("fadeOut", c.fadeOut)
        put("fadeInAudio", c.fadeInAudio)
        put("fadeOutAudio", c.fadeOutAudio)
        put("transition", c.transition)
        put("transitionOut", c.transitionOut)
        put("transitionDuration", c.transitionDuration)
        put("speed", c.speed)
        put("ease", c.ease)
        put("bezier", JSONArray(c.bezier))
        put("curveName", c.curveName)
        put("equipmentName", c.equipmentName)
        put("audioPresetName", c.audioPresetName)
        put("blendMode", c.blendMode)
        put("cornerRadius", c.cornerRadius)
        put("audioEq", JSONArray(c.audioEq))
        put("audioPan", c.audioPan)
        put("audioComp", c.audioComp)
        put("audioDeess", c.audioDeess)
        put("audioReverb", c.audioReverb)
        put("label", c.label)
        put("keyframes", JSONArray().apply {
            c.keyframes.forEach { k ->
                put(JSONObject().apply {
                    put("time", k.time)
                    put("scale", k.scale)
                    put("opacity", k.opacity)
                    put("rotation", k.rotation)
                    put("x", k.x)
                    put("y", k.y)
                    put("filters", filtersToJson(k.filters))
                    k.curve?.let { put("curve", JSONArray(it)) }
                })
            }
        })
        put("volumeKeyframes", JSONArray().apply {
            c.volumeKeyframes.forEach { vp ->
                put(JSONObject().apply {
                    put("time", vp.time)
                    put("value", vp.value)
                })
            }
        })
    }

    fun jsonToClip(o: JSONObject): TimelineClip {
        val assetIdRaw = if (o.isNull("assetId")) null else o.optString("assetId").takeIf { it.isNotEmpty() }
        val filtersObj = o.optJSONObject("filters")
        val rigObj = o.optJSONObject("rig")
        val bezArr = o.optJSONArray("bezier")
        val bezier = if (bezArr != null && bezArr.length() == 4) {
            listOf(bezArr.optDouble(0, 0.42), bezArr.optDouble(1, 0.0), bezArr.optDouble(2, 0.58), bezArr.optDouble(3, 1.0))
        } else listOf(0.42, 0.0, 0.58, 1.0)
        val eqArr = o.optJSONArray("audioEq")
        val audioEq = if (eqArr != null && eqArr.length() == 5) {
            (0 until 5).map { eqArr.optDouble(it, 0.0) }
        } else listOf(0.0, 0.0, 0.0, 0.0, 0.0)

        val kfArr = o.optJSONArray("keyframes") ?: JSONArray()
        val keyframes = (0 until kfArr.length()).mapNotNull { i ->
            kfArr.optJSONObject(i)?.let { k ->
                Keyframe(
                    time = k.optDouble("time", 0.0),
                    scale = k.optDouble("scale", 100.0),
                    opacity = k.optDouble("opacity", 100.0),
                    rotation = k.optDouble("rotation", 0.0),
                    x = k.optDouble("x", 0.0),
                    y = k.optDouble("y", 0.0),
                    filters = jsonToFilters(k.optJSONObject("filters")),
                    curve = k.optJSONArray("curve")?.takeIf { it.length() == 4 }?.let { a -> (0 until 4).map { a.optDouble(it, 0.0) } }
                )
            }
        }
        val vkArr = o.optJSONArray("volumeKeyframes") ?: JSONArray()
        val volumeKeyframes = (0 until vkArr.length()).mapNotNull { i ->
            vkArr.optJSONObject(i)?.let { vp ->
                VolumePoint(
                    time = vp.optDouble("time", 0.0),
                    value = vp.optDouble("value", 100.0)
                )
            }
        }

        return TimelineClip(
            id = o.optString("id", generateUid()),
            assetId = assetIdRaw,
            track = TimelineTrack.fromKey(o.optString("track", "video")),
            startAt = o.finiteDouble("startAt", 0.0).coerceAtLeast(0.0),
            trimIn = o.finiteDouble("trimIn", 0.0).coerceAtLeast(0.0),
            trimOut = o.finiteDouble("trimOut", 5.0).coerceAtLeast(0.0),
            filters = jsonToFilters(filtersObj),
            rig = jsonToRig(rigObj),
            volume = o.finiteDouble("volume", 100.0).coerceIn(0.0, 200.0),
            text = o.optString("text", ""),
            fontSize = o.optInt("fontSize", 42),
            fontFamily = o.optString("fontFamily", "system-ui"),
            fontWeight = o.optInt("fontWeight", 800),
            textColor = o.optString("textColor", "#ffffff"),
            textAlign = o.optString("textAlign", "center"),
            verticalPosition = o.optString("verticalPosition", "center"),
            strokeColor = o.optString("strokeColor", "#000000"),
            strokeWidth = o.finiteDouble("strokeWidth", 0.0).toFloat(),
            textGlowColor = o.optString("textGlowColor", "#000000"),
            textGlowStrength = o.finiteDouble("textGlowStrength", 0.0).toFloat(),
            shadow = o.optBoolean("shadow", true),
            opacity = o.finiteDouble("opacity", 100.0).coerceIn(0.0, 100.0),
            scale = o.finiteDouble("scale", 100.0).coerceAtLeast(1.0),
            rotation = o.finiteDouble("rotation", 0.0),
            x = o.finiteDouble("x", 0.0),
            y = o.finiteDouble("y", 0.0),
            flipH = o.optBoolean("flipH", false),
            flipV = o.optBoolean("flipV", false),
            cropLeft = o.finiteDouble("cropLeft", 0.0).coerceIn(0.0, 49.0),
            cropTop = o.finiteDouble("cropTop", 0.0).coerceIn(0.0, 49.0),
            cropRight = o.finiteDouble("cropRight", 0.0).coerceIn(0.0, 49.0),
            cropBottom = o.finiteDouble("cropBottom", 0.0).coerceIn(0.0, 49.0),
            fadeOut = o.finiteDouble("fadeOut", 0.0).coerceAtLeast(0.0),
            fadeInAudio = o.finiteDouble("fadeInAudio", 0.0).coerceAtLeast(0.0),
            fadeOutAudio = o.finiteDouble("fadeOutAudio", 0.0).coerceAtLeast(0.0),
            transition = o.optString("transition", "none"),
            transitionOut = o.optString("transitionOut", "none"),
            transitionDuration = o.finiteDouble("transitionDuration", 0.45).coerceAtLeast(0.05),
            speed = o.finiteDouble("speed", 1.0).coerceIn(0.25, 4.0),
            ease = o.optString("ease", "ease"),
            bezier = bezier,
            curveName = o.optString("curveName", "Cubic Smooth"),
            equipmentName = o.optString("equipmentName", ""),
            audioPresetName = o.optString("audioPresetName", ""),
            blendMode = o.optString("blendMode", "normal"),
            cornerRadius = o.optInt("cornerRadius", 0),
            audioEq = audioEq,
            audioPan = o.finiteDouble("audioPan", 0.0).coerceIn(-100.0, 100.0),
            audioComp = o.finiteDouble("audioComp", 0.0),
            audioDeess = o.finiteDouble("audioDeess", 0.0),
            audioReverb = o.finiteDouble("audioReverb", 0.0),
            keyframes = keyframes,
            volumeKeyframes = volumeKeyframes,
            label = o.optString("label", "Clip")
        )
    }

    fun filtersToJson(f: ClipFilters): JSONObject = JSONObject().apply {
        put("brightness", f.brightness)
        put("contrast", f.contrast)
        put("saturation", f.saturation)
        put("blur", f.blur)
        put("temperature", f.temperature)
        put("tint", f.tint)
        put("sharpen", f.sharpen)
        put("vignette", f.vignette)
        put("hue", f.hue)
        put("sepia", f.sepia)
        put("invert", f.invert)
        put("grain", f.grain)
        put("liftR", f.liftR); put("liftG", f.liftG); put("liftB", f.liftB); put("liftY", f.liftY)
        put("gammaR", f.gammaR); put("gammaG", f.gammaG); put("gammaB", f.gammaB); put("gammaY", f.gammaY)
        put("gainR", f.gainR); put("gainG", f.gainG); put("gainB", f.gainB); put("gainY", f.gainY)
    }

    fun jsonToFilters(o: JSONObject?): ClipFilters {
        if (o == null) return ClipFilters()
        return ClipFilters(
            brightness = o.optDouble("brightness", 100.0),
            contrast = o.optDouble("contrast", 100.0),
            saturation = o.optDouble("saturation", 100.0),
            blur = o.optDouble("blur", 0.0),
            temperature = o.optDouble("temperature", 0.0),
            tint = o.optDouble("tint", 0.0),
            sharpen = o.optDouble("sharpen", 0.0),
            vignette = o.optDouble("vignette", 0.0),
            hue = o.optDouble("hue", 0.0),
            sepia = o.optDouble("sepia", 0.0),
            invert = o.optDouble("invert", 0.0),
            grain = o.optDouble("grain", 0.0),
            liftR = o.optDouble("liftR", 0.0),
            liftG = o.optDouble("liftG", 0.0),
            liftB = o.optDouble("liftB", 0.0),
            liftY = o.optDouble("liftY", 0.0),
            gammaR = o.optDouble("gammaR", 0.0),
            gammaG = o.optDouble("gammaG", 0.0),
            gammaB = o.optDouble("gammaB", 0.0),
            gammaY = o.optDouble("gammaY", 0.0),
            gainR = o.optDouble("gainR", 0.0),
            gainG = o.optDouble("gainG", 0.0),
            gainB = o.optDouble("gainB", 0.0),
            gainY = o.optDouble("gainY", 0.0)
        )
    }

    fun rigToJson(r: CameraRig): JSONObject = JSONObject().apply {
        put("tiltX", r.tiltX)
        put("swivelY", r.swivelY)
        put("shutter", r.shutter)
        put("aberration", r.aberration)
        put("anamorphic", r.anamorphic)
    }

    fun jsonToRig(o: JSONObject?): CameraRig {
        if (o == null) return CameraRig()
        return CameraRig(
            tiltX = o.optDouble("tiltX", 0.0),
            swivelY = o.optDouble("swivelY", 0.0),
            shutter = o.optDouble("shutter", 180.0),
            aberration = o.optDouble("aberration", 0.0),
            anamorphic = o.optDouble("anamorphic", 0.0)
        )
    }

}
