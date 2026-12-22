package com.gobshite.satnav.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.gobshite.satnav.comedy.ComedyLevel
import com.gobshite.satnav.comedy.JokeFrequency
import com.gobshite.satnav.voice.Personality
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class NightMode(val label: String) { NIGHT("Dark (recommended)"), DAY("Light"), AUTO("Auto — light 7am to 7pm") }

data class AppSettings(
    val personality: Personality = Personality.MOUTHY,
    val voiceEnabled: Boolean = true,
    val comedyLevel: ComedyLevel = ComedyLevel.UNFILTERED,
    val darkness: Int = 3,
    val jokeFrequency: JokeFrequency = JokeFrequency.OFTEN,
    /** % added to GPS speed so the app matches the car's (legally over-reading) speedo. */
    val speedoBoost: Int = 0,
    /** Which of Mouthy's three blended voices: 0 gruff, 1 smooth, 2 rough. */
    val mouthyVoice: Int = 0,
    /** Listen for "Mouthy" while the app is open. */
    val wakeWord: Boolean = true,
    val speedWarnings: Boolean = true,
    val toleranceMph: Int = 2,
    val limitChangeAlerts: Boolean = true,
    val cameraAlerts: Boolean = true,
    val nightMode: NightMode = NightMode.NIGHT,
    val avoidMotorways: Boolean = false,
    val avoidTolls: Boolean = false,
    /** Empty = automatic (most natural UK voice). */
    val voiceName: String = "",
    /** Give each character its own voice from the quick voices pack. */
    val matchVoice: Boolean = true,
    val voiceStyle: com.gobshite.satnav.voice.VoiceStyle = com.gobshite.satnav.voice.VoiceStyle.NATURAL,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val personality = stringPreferencesKey("personality")
        val voiceEnabled = booleanPreferencesKey("voice_enabled")
        val comedyLevel = stringPreferencesKey("comedy_level")
        val darkness = intPreferencesKey("darkness")
        val jokeFrequency = stringPreferencesKey("joke_frequency")
        val speedWarnings = booleanPreferencesKey("speed_warnings")
        val tolerance = intPreferencesKey("tolerance_mph")
        val limitChange = booleanPreferencesKey("limit_change_alerts")
        val cameraAlerts = booleanPreferencesKey("camera_alerts")
        val nightMode = stringPreferencesKey("night_mode")
        val avoidMotorways = booleanPreferencesKey("avoid_motorways")
        val avoidTolls = booleanPreferencesKey("avoid_tolls")
        val voiceName = stringPreferencesKey("voice_name")
        val matchVoice = booleanPreferencesKey("match_voice")
        val voiceStyle = stringPreferencesKey("voice_style")
        val speedoBoost = intPreferencesKey("speedo_boost")
        val mouthyVoice = intPreferencesKey("mouthy_voice")
        val wakeWord = androidx.datastore.preferences.core.booleanPreferencesKey("wake_word")
        // v2 keys so everyone gets the livelier comedy defaults once.
        val comedyV2 = intPreferencesKey("comedy_v2")
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        name?.let { n -> enumValues<T>().firstOrNull { it.name == n } } ?: default

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        val d = AppSettings()
        AppSettings(
            personality = enumOr(p[Keys.personality], d.personality),
            voiceEnabled = p[Keys.voiceEnabled] ?: d.voiceEnabled,
            comedyLevel = enumOr(p[Keys.comedyLevel], d.comedyLevel),
            darkness = (p[Keys.darkness] ?: d.darkness).coerceIn(0, 3),
            jokeFrequency = enumOr(p[Keys.jokeFrequency], d.jokeFrequency),
            speedWarnings = p[Keys.speedWarnings] ?: d.speedWarnings,
            toleranceMph = (p[Keys.tolerance] ?: d.toleranceMph).coerceIn(0, 10),
            limitChangeAlerts = p[Keys.limitChange] ?: d.limitChangeAlerts,
            cameraAlerts = p[Keys.cameraAlerts] ?: d.cameraAlerts,
            nightMode = enumOr(p[Keys.nightMode], d.nightMode),
            avoidMotorways = p[Keys.avoidMotorways] ?: d.avoidMotorways,
            avoidTolls = p[Keys.avoidTolls] ?: d.avoidTolls,
            voiceName = p[Keys.voiceName] ?: d.voiceName,
            matchVoice = p[Keys.matchVoice] ?: d.matchVoice,
            voiceStyle = enumOr(p[Keys.voiceStyle], d.voiceStyle),
            speedoBoost = (p[Keys.speedoBoost] ?: 0).coerceIn(0, 10),
            mouthyVoice = (p[Keys.mouthyVoice] ?: 0).coerceIn(0, 2),
            wakeWord = p[Keys.wakeWord] ?: true,
        ).let { if (p[Keys.comedyV2] == null || p[Keys.comedyV2]!! < 3) it.copy(darkness = d.darkness, comedyLevel = d.comedyLevel, jokeFrequency = d.jokeFrequency) else it }
            // There's only Mouthy now.
            .copy(personality = Personality.MOUTHY)
    }

    suspend fun update(newSettings: AppSettings) {
        context.dataStore.edit { p ->
            p[Keys.personality] = newSettings.personality.name
            p[Keys.voiceEnabled] = newSettings.voiceEnabled
            p[Keys.comedyLevel] = newSettings.comedyLevel.name
            p[Keys.darkness] = newSettings.darkness
            p[Keys.jokeFrequency] = newSettings.jokeFrequency.name
            p[Keys.speedWarnings] = newSettings.speedWarnings
            p[Keys.tolerance] = newSettings.toleranceMph
            p[Keys.limitChange] = newSettings.limitChangeAlerts
            p[Keys.cameraAlerts] = newSettings.cameraAlerts
            p[Keys.nightMode] = newSettings.nightMode.name
            p[Keys.avoidMotorways] = newSettings.avoidMotorways
            p[Keys.avoidTolls] = newSettings.avoidTolls
            p[Keys.voiceName] = newSettings.voiceName
            p[Keys.matchVoice] = newSettings.matchVoice
            p[Keys.voiceStyle] = newSettings.voiceStyle.name
            p[Keys.speedoBoost] = newSettings.speedoBoost
            p[Keys.mouthyVoice] = newSettings.mouthyVoice
            p[Keys.wakeWord] = newSettings.wakeWord
            p[Keys.comedyV2] = 3
        }
    }
}
