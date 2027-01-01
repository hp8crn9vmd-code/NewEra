package com.headswap.desk.dex

/** What the quick check of the help page finds. Faults stop something the user has turned on; the rest are suggestions. */
internal object HealthCheckPolicy {
    enum class Item(val fault: Boolean) {
        ACTIVATION(true), DRIVE_TIME(true), NOTIFICATIONS(true), USB_DEBUGGING(true), WIRELESS_SETUP(true), WIRELESS_PERMISSION(true), SOUND(true), LAST_DRIVE(true),
        STAY_ACTIVATED(false), SOUND_NEXT_TIME(false), DIRECTIONS(false), DARK_PHONE(false), BATTERY(false), BATTERY_SAVER(false), UPDATE(false),
    }
    data class Finding(val item: Item, val title: String, val detail: String)

    data class Facts(
        val activated: Boolean = true,
        /** The activation is there, and the part of it that draws the car screen on Android 17 is not. */
        val screenLost: Boolean = false,
        val withoutWifiRefused: Boolean = false,
        val noDriveTime: Boolean = false,
        val notifications: Boolean = true,
        val usbDebuggingMissing: Boolean = false,
        /** The user chose Wi-Fi, and no head unit is set up. */
        val wirelessNotSetUp: Boolean = false,
        val wirelessPermissionMissing: Boolean = false,
        val soundError: String? = null,
        val lastDrive: com.headswap.desk.diag.ConnectionDiagnosis.Result? = null,
        val soundNextTime: Boolean = false,
        val mayStayActivated: Boolean = false,
        val directionsWithoutAccess: Boolean = false,
        val darkWithoutOverlay: Boolean = false,
        val unrestrictedBattery: Boolean = true,
        val batterySaver: Boolean = false,
        val update: String? = null,
    )

    fun check(facts: Facts): List<Finding> = buildList {
        if (!facts.activated && facts.screenLost) add(Finding(Item.ACTIVATION, PhoneHomeStatusPolicy.SCREEN_LOST, if (facts.withoutWifiRefused) "Connect to Wi-Fi and activate once more" else "Activate once more, and allow “${DriveWithoutWifi.TITLE}”"))
        else if (!facts.activated) add(Finding(Item.ACTIVATION, "NewEra isn't activated", "Without it no app opens on the car screen"))
        if (facts.noDriveTime) add(Finding(Item.DRIVE_TIME, "The Drive Reserve is empty", "No connection starts until you recharge it on the home page"))
        if (!facts.notifications) add(Finding(Item.NOTIFICATIONS, "NewEra notifications are off", "They show the activation and take the code"))
        if (facts.usbDebuggingMissing) add(Finding(Item.USB_DEBUGGING, "USB debugging is off", "The chosen way of activation needs it"))
        if (facts.wirelessNotSetUp) add(Finding(Item.WIRELESS_SETUP, "No wireless head unit yet", "You chose Wi-Fi, but no car is set up"))
        if (facts.wirelessPermissionMissing) add(Finding(Item.WIRELESS_PERMISSION, "A permission for Wi-Fi is missing", "The head unit can't be found without it"))
        if (facts.soundError != null) add(Finding(Item.SOUND, "No sound in the car", facts.soundError))
        if (facts.lastDrive != null) add(Finding(Item.LAST_DRIVE, facts.lastDrive.title, facts.lastDrive.evidence))
        if (facts.mayStayActivated) add(Finding(Item.STAY_ACTIVATED, "Automatic activation", "Android ends the activation at every restart, and does not let NewEra bring it back yet"))
        if (facts.activated && facts.soundNextTime) add(Finding(Item.SOUND_NEXT_TIME, "Sound in the car", "Starts after the next activation"))
        if (facts.directionsWithoutAccess) add(Finding(Item.DIRECTIONS, "Directions on the instrument cluster", "They need notification access"))
        if (facts.darkWithoutOverlay) add(Finding(Item.DARK_PHONE, "Dark phone screen", "Works only while NewEra is open. Allow it over other apps"))
        if (!facts.unrestrictedBattery) add(Finding(Item.BATTERY, "Unrestricted battery", "Android may end the connection in the background"))
        if (facts.batterySaver) add(Finding(Item.BATTERY_SAVER, "The battery saver is on", "It can slow down the picture"))
        if (facts.update != null) add(Finding(Item.UPDATE, "Version ${facts.update} is available", "See what's new"))
    }

    fun title(findings: List<Finding>): String = when (val faults = findings.count { it.item.fault }) {
        0 -> "No faults found"
        1 -> "One thing to fix"
        else -> "$faults things to fix"
    }

    fun detail(findings: List<Finding>): String {
        val tips = findings.count { !it.item.fault }
        return when {
            findings.any { it.item.fault } -> "Tap it to go straight to the fix."
            tips == 0 -> "Activation, permissions, connection and sound are ready."
            tips == 1 -> "One suggestion below."
            else -> "$tips suggestions below."
        }
    }
}
