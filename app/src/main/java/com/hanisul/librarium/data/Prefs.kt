package com.hanisul.librarium.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class Sort { RECENT, ADDED, NAME }

data class Settings(
    val fontScale: Float = 1f,
    val sounds: Boolean = true,
    val night: Boolean = false,
    val sort: Sort = Sort.ADDED,
    val hinted: Boolean = false,
    /** The library's name, engraved on the brass plaque. */
    val plaque: String = "",
)

private val Context.store by preferencesDataStore("settings")

class Prefs(private val context: Context) {
    private val font = floatPreferencesKey("font")
    private val sounds = booleanPreferencesKey("sounds")
    private val night = booleanPreferencesKey("night")
    private val sort = stringPreferencesKey("sort")
    private val hinted = booleanPreferencesKey("hinted")
    private val plaque = stringPreferencesKey("plaque")

    val settings = context.store.data.map { p ->
        Settings(
            fontScale = p[font] ?: 1f,
            sounds = p[sounds] ?: true,
            night = p[night] ?: false,
            sort = Sort.entries.find { it.name == p[sort] } ?: Sort.ADDED,
            hinted = p[hinted] ?: false,
            plaque = p[plaque].orEmpty(),
        )
    }

    private val updateDay = longPreferencesKey("updateDay")

    /** The day whose look for a new version is done with. */
    suspend fun updateDay(): Long = context.store.data.first()[updateDay] ?: 0
    suspend fun setUpdateDay(day: Long) { context.store.edit { it[updateDay] = day } }

    suspend fun save(s: Settings) {
        context.store.edit {
            it[font] = s.fontScale
            it[sounds] = s.sounds
            it[night] = s.night
            it[sort] = s.sort.name
            it[hinted] = s.hinted
            it[plaque] = s.plaque
        }
    }
}
