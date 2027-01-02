package com.headswap.desk.aa

/**
 * A CarLife head unit can be told that the phone rings, talks or has hung up. Most need it not, as they know it from their
 * own Bluetooth. Some open their microphone for a call only after it: on a VW Tharu (`20082122`) the other side did not hear
 * the driver before (HeadSwap ADR 0045). Which others do is known only in the car, so the driver can decide.
 */
enum class CallsToCar(val label: String) {
    AUTOMATIC("Automatic"), ALWAYS("Always"), NEVER("Never");

    /** [needs]: this head unit is known to need it. */
    fun tells(needs: Boolean) = this == ALWAYS || this == AUTOMATIC && needs
}
