package com.headswap.desk.link.car

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import com.headswap.desk.BuildConfig
import com.headswap.desk.AppLog
import com.headswap.desk.link.bt.BtDevice
import com.headswap.desk.link.bt.BtKind
import com.headswap.desk.link.diag.WLog
import com.newera.launcher.ui.Sheet

/**
 * Choosing the car via CompanionDeviceManager: a system dialog with a list of Bluetooth devices. The association gives
 * the app exemptions for starting a foreground service from the background, and the MAC and name are the filter for the
 * ACL receiver ([CarAclReceiver]).
 *
 * The result comes in a callback (onAssociationCreated) and is duplicated in onActivityResult (EXTRA_ASSOCIATION). The
 * write is idempotent: [store] does not write twice.
 */
object CarPairing {
    /** The startIntentSenderForResult code of the CDM dialog; WirelessSetupActivity.onActivityResult catches the result. */
    const val REQ_CAR_PAIR = 38

    fun available(ctx: Context): Boolean =
        BuildConfig.WIRELESS_BETA && ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP) &&
            ctx.getSystemService(CompanionDeviceManager::class.java) != null

    /** The name chosen in our list: CDM on 33+ gives displayName, but on some firmware that is the MAC. */
    @Volatile private var pickedName: String? = null

    /**
     * First our own list of paired devices with names (the CDM system dialog shows everything around, often as bare
     * MACs), then CDM confirms the one chosen device (filter by address, singleDevice).
     */
    @SuppressLint("MissingPermission")
    fun start(activity: Activity) {
        if (!available(activity)) {
            WLog.ev(WLog.TRIGGER, "pair-fail", "err" to "unavailable")
            return
        }
        val bonded = try {
            activity.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
                // No head unit speaks Bluetooth LE alone: that is a watch, a tag or a lamp.
                .filter { it.type != BluetoothDevice.DEVICE_TYPE_LE }
                .map { BtDevice(it.address, it.alias ?: it.name ?: it.address, it.bluetoothClass?.deviceClass ?: 0) }
                .sortedWith(compareBy({ BtKind.isPersonal(it.deviceClass) }, { !BtKind.isCar(it.deviceClass) }, { it.name.lowercase() }))
        } catch (e: SecurityException) {
            emptyList()
        }
        if (bonded.isEmpty()) {
            WLog.ev(WLog.TRIGGER, "pair-list", "bonded" to 0)
            associate(activity, null, null)      // no permission or no paired devices: the system dialog as is
            return
        }
        Sheet.Builder(activity)
            .setTitle(com.headswap.desk.R.string.wl_car_pick)
            .setItems(bonded.map { Sheet.Item(it.name, if (BtKind.isCar(it.deviceClass)) "Car or hands-free" else if (BtKind.isPersonal(it.deviceClass)) "Headphones, speaker or watch" else "") }) { _, i ->
                associate(activity, bonded[i].address, bonded[i].name)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun associate(activity: Activity, mac: String?, name: String?) {
        val cdm = activity.getSystemService(CompanionDeviceManager::class.java) ?: return
        pickedName = name
        val filter = BluetoothDeviceFilter.Builder().apply { if (mac != null) setAddress(mac) }.build()
        val request = AssociationRequest.Builder()
            .addDeviceFilter(filter)
            .setSingleDevice(mac != null)
            .build()
        try {
            cdm.associate(request, activity.mainExecutor, DialogCallback(activity))
            WLog.ev(WLog.TRIGGER, "pair-start", "api" to Build.VERSION.SDK_INT)
        } catch (e: Exception) {
            AppLog.e("CDM associate", e)
            WLog.ev(WLog.TRIGGER, "pair-fail", "err" to e.javaClass.simpleName)
            notFound(activity)
        }
    }

    private fun notFound(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        Sheet.Builder(activity).setTitle("The head unit was not found")
            .setMessage("Turn on the head unit, pair it with this phone in Android's Bluetooth settings, and choose it here again.")
            .setPositiveButton("OK", null).show()
    }

    /** The CDM dialog result from WirelessSetupActivity.onActivityResult(REQ_CAR_PAIR). */
    fun onResult(ctx: Context, resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            WLog.ev(WLog.TRIGGER, "pair-cancel", "code" to resultCode)
            return
        }
        val info = data.getParcelableExtra(CompanionDeviceManager.EXTRA_ASSOCIATION, AssociationInfo::class.java)
        if (info != null) {
            saveFromInfo(ctx, info)
            return
        }
        val dev = device(data)
        if (dev == null) {
            WLog.ev(WLog.TRIGGER, "pair-fail", "err" to "no-device")
            return
        }
        // the name is read with BLUETOOTH_CONNECT; without it SecurityException, the name is then not shown
        val name = try { dev.name } catch (_: SecurityException) { null }
        store(ctx, dev.address, name, -1)
    }

    /** Forget the car: remove the CDM association, clear the profile, turn the trigger off. */
    @SuppressLint("MissingPermission")      // stopObservingDevicePresence: see observe
    fun forget(ctx: Context) {
        val profile = CarProfile(ctx)
        val mac = profile.btMac
        val id = profile.cdmAssociationId
        val cdm = ctx.getSystemService(CompanionDeviceManager::class.java)
        if (cdm != null) {
            @Suppress("DEPRECATION")
            try {
                if (mac != null) {
                    try { cdm.stopObservingDevicePresence(mac.uppercase()) } catch (_: Exception) {}
                }
                if (id >= 0) cdm.disassociate(id)
                else if (mac != null) cdm.disassociate(mac.uppercase())
            } catch (e: Exception) {
                WLog.ev(WLog.TRIGGER, "forget-fail", "err" to e.javaClass.simpleName)
            }
        }
        profile.clear()
        CarProfile.enableTrigger(ctx, false)
        WLog.ev(WLog.TRIGGER, "forgot", "dev" to WLog.maskMac(mac), "cdm" to id)
    }

    private fun saveFromInfo(ctx: Context, info: AssociationInfo) {
        val mac = info.deviceMacAddress?.toString()
        if (mac == null) {
            WLog.ev(WLog.TRIGGER, "pair-fail", "err" to "no-mac")
            return
        }
        store(ctx, mac, info.displayName?.toString(), info.id)
    }

    /** Store the car and enable the trigger. A repeat (callback and onActivityResult) is silently skipped. */
    private fun store(ctx: Context, mac: String, name: String?, id: Int) {
        val profile = CarProfile(ctx)
        val sameMac = CarMac.same(profile.btMac, mac)
        // the same MAC and either the same id or a new one without an id (the onActivityResult path after the
        // callback): already stored
        if (sameMac && (id == -1 || id == profile.cdmAssociationId)) return
        val keepId = if (sameMac && id == -1) profile.cdmAssociationId else id
        // another car was chosen: remove the old association, otherwise orphaned associations pile up
        val oldId = profile.cdmAssociationId
        if (oldId >= 0 && oldId != keepId) {
            try {
                ctx.getSystemService(CompanionDeviceManager::class.java)?.disassociate(oldId)
            } catch (e: Exception) {
                WLog.ev(WLog.TRIGGER, "forget-fail", "err" to e.javaClass.simpleName)
            }
        }
        // the name from our list is more reliable than CDM's displayName (some firmware puts the MAC there)
        profile.save(mac, pickedName ?: name ?: if (sameMac) profile.btName else null, keepId)
        CarProfile.enableTrigger(ctx, true)
        WLog.ev(WLog.TRIGGER, "paired", "dev" to WLog.maskMac(mac), "cdm" to id)
        observe(ctx, mac)
    }

    /**
     * Device presence: a fallback path, the main trigger is ACL. The needed permission may be missing: log only.
     */
    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")      // REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE is deliberately not declared: without it a SecurityException, log only
    private fun observe(ctx: Context, mac: String) {
        val cdm = ctx.getSystemService(CompanionDeviceManager::class.java) ?: return
        try {
            cdm.startObservingDevicePresence(mac.uppercase())
            WLog.ev(WLog.TRIGGER, "presence", "ok" to true)
        } catch (e: Exception) {
            WLog.ev(WLog.TRIGGER, "presence", "ok" to false, "err" to e.javaClass.simpleName)
        }
    }

    @Suppress("DEPRECATION") // the answer of firmware that sends no AssociationInfo
    private fun device(data: Intent): BluetoothDevice? =
        data.getParcelableExtra(CompanionDeviceManager.EXTRA_DEVICE, BluetoothDevice::class.java)

    private fun launch(activity: Activity, sender: IntentSender) {
        try {
            activity.startIntentSenderForResult(sender, REQ_CAR_PAIR, null, 0, 0, 0)
        } catch (e: IntentSender.SendIntentException) {
            WLog.ev(WLog.TRIGGER, "pair-fail", "err" to e.javaClass.simpleName)
        }
    }

    /** The dialog arrives through onAssociationPending, the finished association through onAssociationCreated. */
    private class DialogCallback(private val activity: Activity) : CompanionDeviceManager.Callback() {
        override fun onAssociationPending(intentSender: IntentSender) = launch(activity, intentSender)

        override fun onAssociationCreated(associationInfo: AssociationInfo) = saveFromInfo(activity, associationInfo)

        override fun onFailure(error: CharSequence?) {
            WLog.ev(WLog.TRIGGER, "pair-fail", "err" to "callback", "why" to error)
            // Who has closed the question of Android needs no explanation.
            if (error?.toString().orEmpty().let { "reject" !in it && "cancel" !in it }) notFound(activity)
        }
    }
}
