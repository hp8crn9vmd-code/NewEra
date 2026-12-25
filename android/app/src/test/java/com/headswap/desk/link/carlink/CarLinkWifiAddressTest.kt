package com.headswap.desk.link.carlink

import org.aionlink.iccoa.ClientInfo
import org.aionlink.iccoa.PlatformP2pAddress
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class CarLinkWifiAddressTest {
    /** What Android 10 and later return to an app without system privileges. */
    private val hidden = PlatformP2pAddress.fromPlatform("02:00:00:00:00:00")

    @Test fun anOrdinaryPhoneCanStartTheWifiConnection() {
        val message = JSONObject(String(ClientInfo(CarLinkPairing.CLIENT_ID, "Phone", "123456", hidden, true,
            CarLinkLauncher.SEND_HIDDEN_ADDRESS).encode()))
        assertEquals("02:00:00:00:00:00", message.getString("mac"))
        assertEquals("newera", message.getString("id"))
    }
}
