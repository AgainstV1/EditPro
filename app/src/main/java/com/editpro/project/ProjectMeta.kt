package com.editpro.project

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToLong

data class MarkerMeta(
    val colorIndex: Int = 0,
    val note: String = "",
    val isChapter: Boolean = true
)

data class TextStyleMeta(
    val bgHex: String? = null,
    val bgAlpha: Float = 0.72f,
    val bgRadiusDp: Float = 6f,
    val bgPadH: Float = 10f,
    val bgPadV: Float = 5f,
    val shadow: Boolean = true,
    val templateId: String? = null,
    val animIn: String? = null
)

data class AudioMixMeta(
    val trackGainByKey: Map<String, Float> = emptyMap(),
    val trackPanByKey: Map<String, Float> = emptyMap(),
    val duckingEnabled: Boolean = false,
    val duckAmountDb: Float = -9f,
    val duckSensitivity: Float = 0.5f,
    val duckFadeMs: Int = 600,
    val normalizeTargetLufs: Float = -14f
)

data class ProjectMeta(
    val version: Int = SCHEMA_VERSION,
    val fontIdByClipId: Map<String, String> = emptyMap(),
    val textLaneByClipId: Map<String, Int> = emptyMap(),
    val markerMetaByTimeKey: Map<String, MarkerMeta> = emptyMap(),
    val textStyleByClipId: Map<String, TextStyleMeta> = emptyMap(),
    val audioMix: AudioMixMeta = AudioMixMeta(),
    val adjustmentClipIds: Set<String> = emptySet(),
    val activeLookId: String? = null,
    val activeTransitionId: String? = null,
    val activeSimpleTransitionId: String? = null,
    val markInSec: Double? = null,
    val markOutSec: Double? = null,
    val useGpuExport: Boolean = true,
    val exportAspect: String? = null,
    val exportResolution: String? = null,
    val exportFps: Int? = null,
    val trackHiddenKeys: Set<String> = emptySet(),
    val trackMutedKeys: Set<String> = emptySet(),
    val trackLockedKeys: Set<String> = emptySet(),
    val trackSoloKeys: Set<String> = emptySet(),
    val waveformPeaksByAssetId: Map<String, List<Float>> = emptyMap()
) {
    fun toJson(): String = toJsonObject().toString(2)

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("version", version)
        put("fontIdByClipId", stringMapToJson(fontIdByClipId))
        put("textLaneByClipId", intMapToJson(textLaneByClipId))
        put("markerMetaByTimeKey", JSONObject().apply {
            markerMetaByTimeKey.forEach { (k, v) ->
                put(k, JSONObject().apply {
                    put("colorIndex", v.colorIndex)
                    put("note", v.note)
                    put("isChapter", v.isChapter)
                })
            }
        })
        put("textStyleByClipId", JSONObject().apply {
            textStyleByClipId.forEach { (k, v) ->
                put(k, JSONObject().apply {
                    putNullableString("bgHex", v.bgHex)
                    put("bgAlpha", finiteDouble(v.bgAlpha, 0.72))
                    put("bgRadiusDp", finiteDouble(v.bgRadiusDp, 6.0))
                    put("bgPadH", finiteDouble(v.bgPadH, 10.0))
                    put("bgPadV", finiteDouble(v.bgPadV, 5.0))
                    put("shadow", v.shadow)
                    putNullableString("templateId", v.templateId)
                    putNullableString("animIn", v.animIn)
                })
            }
        })
        put("audioMix", JSONObject().apply {
            put("trackGainByKey", floatMapToJson(audioMix.trackGainByKey))
            put("trackPanByKey", floatMapToJson(audioMix.trackPanByKey))
            put("duckingEnabled", audioMix.duckingEnabled)
            put("duckAmountDb", finiteDouble(audioMix.duckAmountDb, -9.0))
            put("duckSensitivity", finiteDouble(audioMix.duckSensitivity, 0.5))
            put("duckFadeMs", audioMix.duckFadeMs)
            put("normalizeTargetLufs", finiteDouble(audioMix.normalizeTargetLufs, -14.0))
        })
        put("adjustmentClipIds", JSONArray(adjustmentClipIds.sorted()))
        putNullableString("activeLookId", activeLookId)
        putNullableString("activeTransitionId", activeTransitionId)
        putNullableString("activeSimpleTransitionId", activeSimpleTransitionId)
        putNullableDouble("markInSec", markInSec)
        putNullableDouble("markOutSec", markOutSec)
        put("useGpuExport", useGpuExport)
        putNullableString("exportAspect", exportAspect)
        putNullableString("exportResolution", exportResolution)
        if (exportFps != null) put("exportFps", exportFps) else put("exportFps", JSONObject.NULL)
        put("trackHiddenKeys", JSONArray(trackHiddenKeys.sorted()))
        put("trackMutedKeys", JSONArray(trackMutedKeys.sorted()))
        put("trackLockedKeys", JSONArray(trackLockedKeys.sorted()))
        put("trackSoloKeys", JSONArray(trackSoloKeys.sorted()))
        put("waveformPeaksByAssetId", JSONObject().apply {
            waveformPeaksByAssetId.forEach { (assetId, peaks) ->
                put(assetId, JSONArray().apply {
                    peaks.forEach { p ->
                        val v = if (p.isFinite()) p.toDouble() else 0.0
                        put(v)
                    }
                })
            }
        })
    }

    companion object {
        const val SCHEMA_VERSION = 1

        fun markerTimeKey(timeSec: Double): Long =
            if (timeSec.isFinite()) (timeSec * 1000.0).roundToLong() else 0L

        fun markerTimeKeyString(timeSec: Double): String = markerTimeKey(timeSec).toString()

        fun fromJson(raw: String): ProjectMeta {
            if (raw.isBlank()) return ProjectMeta()
            return runCatching {
                fromJsonObject(JSONObject(raw))
            }.getOrElse {
                ProjectMeta()
            }
        }

        fun fromJsonObject(obj: JSONObject): ProjectMeta {
            val markerMeta = buildMap {
                val mObj = obj.optJSONObject("markerMetaByTimeKey") ?: return@buildMap
                val keys = mObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val entry = mObj.optJSONObject(key) ?: continue
                    put(
                        key,
                        MarkerMeta(
                            colorIndex = entry.optInt("colorIndex", 0),
                            note = entry.optString("note", ""),
                            isChapter = entry.optBoolean("isChapter", true)
                        )
                    )
                }
            }

            val textStyles = buildMap {
                val tObj = obj.optJSONObject("textStyleByClipId") ?: return@buildMap
                val keys = tObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val entry = tObj.optJSONObject(key) ?: continue
                    put(
                        key,
                        TextStyleMeta(
                            bgHex = entry.optNullableString("bgHex"),
                            bgAlpha = entry.optFiniteFloat("bgAlpha", 0.72f),
                            bgRadiusDp = entry.optFiniteFloat("bgRadiusDp", 6f),
                            bgPadH = entry.optFiniteFloat("bgPadH", 10f),
                            bgPadV = entry.optFiniteFloat("bgPadV", 5f),
                            shadow = entry.optBoolean("shadow", true),
                            templateId = entry.optNullableString("templateId"),
                            animIn = entry.optNullableString("animIn")
                        )
                    )
                }
            }

            val audioObj = obj.optJSONObject("audioMix")
            val audioMix = if (audioObj != null) {
                AudioMixMeta(
                    trackGainByKey = readFloatMap(audioObj.optJSONObject("trackGainByKey")),
                    trackPanByKey = readFloatMap(audioObj.optJSONObject("trackPanByKey")),
                    duckingEnabled = audioObj.optBoolean("duckingEnabled", false),
                    duckAmountDb = audioObj.optFiniteFloat("duckAmountDb", -9f),
                    duckSensitivity = audioObj.optFiniteFloat("duckSensitivity", 0.5f),
                    duckFadeMs = audioObj.optInt("duckFadeMs", 600),
                    normalizeTargetLufs = audioObj.optFiniteFloat("normalizeTargetLufs", -14f)
                )
            } else {
                AudioMixMeta()
            }

            val peaks = buildMap {
                val pObj = obj.optJSONObject("waveformPeaksByAssetId") ?: return@buildMap
                val keys = pObj.keys()
                while (keys.hasNext()) {
                    val assetId = keys.next()
                    val arr = pObj.optJSONArray(assetId) ?: continue
                    val list = ArrayList<Float>(arr.length())
                    for (i in 0 until arr.length()) {
                        val d = arr.optDouble(i, Double.NaN)
                        list.add(if (d.isFinite()) d.toFloat() else 0f)
                    }
                    put(assetId, list)
                }
            }

            val exportFps = if (obj.has("exportFps") && !obj.isNull("exportFps")) {
                val rawFps = obj.optInt("exportFps", -1)
                if (rawFps > 0) rawFps else null
            } else null

            return ProjectMeta(
                version = obj.optInt("version", SCHEMA_VERSION),
                fontIdByClipId = readStringMap(obj.optJSONObject("fontIdByClipId")),
                textLaneByClipId = readIntMap(obj.optJSONObject("textLaneByClipId")),
                markerMetaByTimeKey = markerMeta,
                textStyleByClipId = textStyles,
                audioMix = audioMix,
                adjustmentClipIds = readStringSet(obj.optJSONArray("adjustmentClipIds")),
                activeLookId = obj.optNullableString("activeLookId"),
                activeTransitionId = obj.optNullableString("activeTransitionId"),
                activeSimpleTransitionId = obj.optNullableString("activeSimpleTransitionId"),
                markInSec = obj.optNullableDouble("markInSec"),
                markOutSec = obj.optNullableDouble("markOutSec"),
                useGpuExport = obj.optBoolean("useGpuExport", true),
                exportAspect = obj.optNullableString("exportAspect"),
                exportResolution = obj.optNullableString("exportResolution"),
                exportFps = exportFps,
                trackHiddenKeys = readStringSet(obj.optJSONArray("trackHiddenKeys")),
                trackMutedKeys = readStringSet(obj.optJSONArray("trackMutedKeys")),
                trackLockedKeys = readStringSet(obj.optJSONArray("trackLockedKeys")),
                trackSoloKeys = readStringSet(obj.optJSONArray("trackSoloKeys")),
                waveformPeaksByAssetId = peaks
            )
        }

        private fun finiteDouble(value: Float, fallback: Double): Double =
            if (value.isFinite()) value.toDouble() else fallback

        private fun JSONObject.putNullableString(key: String, value: String?) {
            if (value == null) put(key, JSONObject.NULL) else put(key, value)
        }

        private fun JSONObject.putNullableDouble(key: String, value: Double?) {
            if (value == null || !value.isFinite()) put(key, JSONObject.NULL) else put(key, value)
        }

        private fun JSONObject.optNullableString(key: String): String? {
            if (!has(key) || isNull(key)) return null
            val v = opt(key)
            if (v !is String) return null
            return v.takeIf { it.isNotEmpty() }
        }

        private fun JSONObject.optNullableDouble(key: String): Double? {
            if (!has(key) || isNull(key)) return null
            val d = optDouble(key, Double.NaN)
            return d.takeIf { it.isFinite() }
        }

        private fun JSONObject.optFiniteFloat(key: String, fallback: Float): Float {
            if (!has(key) || isNull(key)) return fallback
            val d = optDouble(key, Double.NaN)
            return if (d.isFinite()) d.toFloat() else fallback
        }

        private fun stringMapToJson(map: Map<String, String>): JSONObject = JSONObject().apply {
            map.forEach { (k, v) -> put(k, v) }
        }

        private fun intMapToJson(map: Map<String, Int>): JSONObject = JSONObject().apply {
            map.forEach { (k, v) -> put(k, v) }
        }

        private fun floatMapToJson(map: Map<String, Float>): JSONObject = JSONObject().apply {
            map.forEach { (k, v) ->
                if (v.isFinite()) put(k, v.toDouble())
            }
        }

        private fun readStringMap(obj: JSONObject?): Map<String, String> {
            if (obj == null) return emptyMap()
            val out = LinkedHashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val v = obj.opt(key)
                if (v is String) out[key] = v
            }
            return out
        }

        private fun readIntMap(obj: JSONObject?): Map<String, Int> {
            if (obj == null) return emptyMap()
            val out = LinkedHashMap<String, Int>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val v = obj.opt(key)
                if (v is Number) {
                    val d = v.toDouble()
                    if (d.isFinite()) out[key] = d.toInt()
                }
            }
            return out
        }

        private fun readFloatMap(obj: JSONObject?): Map<String, Float> {
            if (obj == null) return emptyMap()
            val out = LinkedHashMap<String, Float>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val d = obj.optDouble(key, Double.NaN)
                if (d.isFinite()) out[key] = d.toFloat()
            }
            return out
        }

        private fun readStringSet(arr: JSONArray?): Set<String> {
            if (arr == null) return emptySet()
            val out = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val v = arr.opt(i)
                if (v is String && v.isNotEmpty()) out.add(v)
            }
            return out
        }
    }
}
