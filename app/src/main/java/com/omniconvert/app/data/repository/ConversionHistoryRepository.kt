package com.omniconvert.app.data.repository

import android.content.Context
import com.omniconvert.app.domain.model.ConversionHistoryItem
import com.omniconvert.app.domain.model.ConversionType
import com.omniconvert.app.domain.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local conversion history & app preferences repository backed by SharedPreferences + JSON.
 */
class ConversionHistoryRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _history = MutableStateFlow(loadHistoryFromPrefs())
    val history: StateFlow<List<ConversionHistoryItem>> = _history.asStateFlow()

    private val _themeMode = MutableStateFlow(loadThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun addRecord(item: ConversionHistoryItem) {
        val updated = (listOf(item) + _history.value).take(MAX_HISTORY_ITEMS)
        _history.value = updated
        persistHistory(updated)
    }

    fun updateRenamedRecord(
        id: String,
        newOutputFileName: String,
        newOutputUriString: String,
        newExtraOutputUris: List<String>,
        newOutputSizeBytes: Long
    ) {
        val current = _history.value
        val updated = current.map { item ->
            if (item.id == id) {
                item.copy(
                    outputFileName = newOutputFileName,
                    outputUriString = newOutputUriString,
                    extraOutputUris = newExtraOutputUris,
                    outputSizeBytes = newOutputSizeBytes
                )
            } else {
                item
            }
        }
        if (updated != current) {
            _history.value = updated
            persistHistory(updated)
        }
    }

    fun removeRecord(id: String) {
        val updated = _history.value.filterNot { it.id == id }
        _history.value = updated
        persistHistory(updated)
    }

    fun clearHistory() {
        _history.value = emptyList()
        prefs.edit().remove(KEY_HISTORY_JSON).apply()
    }

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    private fun loadThemeMode(): ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
        return runCatching { ThemeMode.valueOf(raw ?: ThemeMode.SYSTEM.name) }
            .getOrDefault(ThemeMode.SYSTEM)
    }

    private fun loadHistoryFromPrefs(): List<ConversionHistoryItem> {
        val raw = prefs.getString(KEY_HISTORY_JSON, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val type = runCatching {
                        ConversionType.valueOf(obj.getString("conversionType"))
                    }.getOrNull() ?: continue

                    val extraArray = obj.optJSONArray("extraOutputUris")
                    val extraUris = buildList {
                        if (extraArray != null) {
                            for (j in 0 until extraArray.length()) {
                                add(extraArray.getString(j))
                            }
                        }
                    }

                    add(
                        ConversionHistoryItem(
                            id = obj.getString("id"),
                            conversionType = type,
                            sourceFileName = obj.getString("sourceFileName"),
                            outputFileName = obj.getString("outputFileName"),
                            outputUriString = obj.getString("outputUriString"),
                            outputSizeBytes = obj.optLong("outputSizeBytes", 0L),
                            durationMs = obj.optLong("durationMs", 0L),
                            timestampMs = obj.optLong("timestampMs", 0L),
                            detailNote = obj.optString("detailNote", ""),
                            extraOutputUris = extraUris
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistHistory(items: List<ConversionHistoryItem>) {
        val array = JSONArray()
        for (item in items) {
            val obj = JSONObject().apply {
                put("id", item.id)
                put("conversionType", item.conversionType.name)
                put("sourceFileName", item.sourceFileName)
                put("outputFileName", item.outputFileName)
                put("outputUriString", item.outputUriString)
                put("outputSizeBytes", item.outputSizeBytes)
                put("durationMs", item.durationMs)
                put("timestampMs", item.timestampMs)
                put("detailNote", item.detailNote)
                if (item.extraOutputUris.isNotEmpty()) {
                    put("extraOutputUris", JSONArray(item.extraOutputUris))
                }
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY_HISTORY_JSON, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "omniconvert_prefs"
        private const val KEY_HISTORY_JSON = "conversion_history_json"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val MAX_HISTORY_ITEMS = 60
    }
}
