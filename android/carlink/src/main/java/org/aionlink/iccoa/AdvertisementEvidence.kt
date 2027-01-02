package org.aionlink.iccoa

/** How a CarLink head unit shows itself over Bluetooth. It is a hint, never a proof of who it is. */
object AdvertisementEvidence {
    const val ADVERTISED_SERVICE = "0000fcfb-0000-1000-8000-00805f9b34fb"
    const val GATT_SERVICE = "2abcc850-9935-4f8a-ba84-123456789100"
    const val CLIENT_INFO = "2abcc850-9935-4f8a-ba84-123456789101"
    const val SERVER_INFO = "2abcc850-9935-4f8a-ba84-123456789102"
    /** Sixteen bytes that stay the same for a head unit while its Bluetooth address changes. Found by FT in a Toyota. */
    const val TOKEN_DATA = "00000002-0000-1000-8000-00805f9b34fb"

    fun matches(name: String?, services: Collection<String>): Boolean =
        services.any { it.equals(ADVERTISED_SERVICE, true) || it.equals(GATT_SERVICE, true) } ||
            name != null && (name.contains("iccoa", true) || name.contains("carlink", true))

    /** The token as hexadecimal digits, or null when the head unit sends none. */
    fun token(data: ByteArray?): String? =
        data?.takeIf { it.size == 16 && it.any { byte -> byte != 0.toByte() } }?.joinToString("") { "%02x".format(it) }
}
