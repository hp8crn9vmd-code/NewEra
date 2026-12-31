package com.headswap.desk.dex

/** Classifies the phone’s checks so history and optional features never count as current blockers. */
internal object HealthCheckPolicy {
    enum class Group { CURRENT, SUGGESTION, HISTORY }

    enum class Item(val group: Group) {
        ACTIVATION(Group.CURRENT), ACTIVATION_WIFI(Group.CURRENT), DRIVE_TIME(Group.CURRENT),
        USB_DEBUGGING(Group.CURRENT), WIRELESS_SETUP(Group.CURRENT), WIRELESS_PERMISSION(Group.CURRENT),
        SOUND(Group.CURRENT), RETRY(Group.CURRENT),
        NOTIFICATIONS(Group.SUGGESTION), STAY_ACTIVATED(Group.SUGGESTION), SOUND_NEXT_TIME(Group.SUGGESTION),
        DIRECTIONS(Group.SUGGESTION), DARK_PHONE(Group.SUGGESTION), BATTERY(Group.SUGGESTION),
        BATTERY_SAVER(Group.SUGGESTION), UPDATE(Group.SUGGESTION),
        LAST_DRIVE(Group.HISTORY),
    }
    data class Finding(val item: Item, val title: String, val detail: String)

    data class Facts(
        val activated: Boolean = true,
        val activationNeedsWifi: Boolean = false,
        val connectionFailure: PhoneHomeStatusPolicy.Message? = null,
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
        if (!facts.activated) {
            if (facts.activationNeedsWifi) add(Finding(Item.ACTIVATION_WIFI, "Activation needs Wi-Fi",
                "Connect the phone to Wi-Fi, then open Activation to continue."))
            else add(Finding(Item.ACTIVATION, "NewEra isn't activated", "Activate NewEra to open apps on the car screen."))
        }
        if (facts.noDriveTime) add(Finding(Item.DRIVE_TIME, "The Drive Reserve is empty", "Recharge it on the home page before connecting."))
        if (facts.usbDebuggingMissing) add(Finding(Item.USB_DEBUGGING, "USB debugging is off", "The chosen way of activation needs it."))
        if (facts.wirelessNotSetUp) add(Finding(Item.WIRELESS_SETUP, "No wireless head unit yet", "Add a head unit to connect by Wi-Fi."))
        if (facts.wirelessPermissionMissing) add(Finding(Item.WIRELESS_PERMISSION, "A permission for Wi-Fi is missing", "The head unit can't be found without it."))
        if (facts.soundError != null) add(Finding(Item.SOUND, "No sound in the car", facts.soundError))
        facts.connectionFailure?.let {
            add(Finding(Item.RETRY, it.heading, it.detail.ifBlank { "Open Connection to review your settings." }))
        }
        if (!facts.notifications) add(Finding(Item.NOTIFICATIONS, "NewEra notifications are off",
            "Allow notifications to enter the pairing code there, or use the code field in NewEra."))
        if (facts.mayStayActivated) add(Finding(Item.STAY_ACTIVATED, "Stay activated", "Android ends the activation at every restart. NewEra can bring it back by itself"))
        if (facts.activated && facts.soundNextTime) add(Finding(Item.SOUND_NEXT_TIME, "Sound in the car", "Starts after the next activation"))
        if (facts.directionsWithoutAccess) add(Finding(Item.DIRECTIONS, "Directions on the instrument cluster", "They need notification access"))
        if (facts.darkWithoutOverlay) add(Finding(Item.DARK_PHONE, "Dark phone screen", "Works only while NewEra is open. Allow it over other apps"))
        if (!facts.unrestrictedBattery) add(Finding(Item.BATTERY, "Unrestricted battery", "Android may end the connection in the background"))
        if (facts.batterySaver) add(Finding(Item.BATTERY_SAVER, "The battery saver is on", "It can slow down the picture"))
        if (facts.update != null) add(Finding(Item.UPDATE, "Version ${facts.update} is available", "See what's new"))
        facts.lastDrive?.let { add(Finding(Item.LAST_DRIVE, it.title, it.evidence)) }
    }

    fun title(findings: List<Finding>): String = when (val current = findings.count { it.item.group == Group.CURRENT }) {
        0 -> "No current issues detected"
        1 -> "One issue to check"
        else -> "$current issues to check"
    }
}
