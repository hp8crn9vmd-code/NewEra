package com.headswap.desk.dex

import android.content.Context
import com.headswap.desk.aa.AaPrefs
import com.headswap.desk.link.ReceiverAudioCalibration
import com.headswap.desk.update.UpdatePrefs

/**
 * Back to the settings that NewEra recommends: picture, sound, phone screen, instrument cluster and updates. They fit
 * themselves to the car and the phone, so they are the best start in every car.
 *
 * What the person did stays: the activation and its permissions, the way the car connects and its pairing, the car they
 * chose, the car screen with its apps, the answers about ads and the hours of the Drive Reserve.
 */
internal object DefaultSettings {
    const val CHANGES = "Picture, sound, phone screen, instrument cluster and app scaling go back to the settings that NewEra recommends. They fit themselves to your car and your phone."
    const val STAYS = "Everything else stays: the activation, the permissions, the connection, your car, your apps on the car screen and the Drive Reserve."

    fun restore(context: Context) {
        DexPrefs(context).restoreDefaults()
        AaPrefs(context).restoreDefaults()
        ReceiverAudioCalibration.restoreAutomatic(context)
        UpdatePrefs(context).enabled = true
    }
}
