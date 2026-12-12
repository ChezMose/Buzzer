package io.github.chezmose.buzzer.sound

import android.content.Context
import androidx.core.content.edit

/** Son choisi, mémorisé sur le téléphone : chacun garde le sien d'une partie à l'autre. */
class SoundSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var sound: Sound
        get() = Sound.fromName(prefs.getString(KEY_SOUND, null))
        set(value) = prefs.edit { putString(KEY_SOUND, value.name) }

    private companion object {
        const val KEY_SOUND = "sound"
    }
}
