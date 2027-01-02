package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.bluetooth.BluetoothManager
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import com.headswap.desk.link.bt.CarBtState
import com.headswap.desk.link.bt.CarCallPolicy
import com.headswap.desk.dex.DelegatedDesktopInstrumentation
import com.headswap.desk.link.bt.CarCalls
import com.headswap.desk.link.bt.CarReach
import com.headswap.desk.link.bt.CarReachState
import com.headswap.desk.link.bt.CarlifeBtProbe

/**
 * The Bluetooth of the phone goes off and comes back while NewEra waits for a head unit. The listeners for it have to be there
 * again by themselves, and the page has to know it. Calls through a real car cannot be tried on an emulator.
 */
internal object BluetoothProbe {
    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        val context = test.targetContext
        var ui: UiAutomation? = null
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Disposable emulator required" }
            val automation = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            ui = automation
            shell(automation, "pm grant ${context.packageName} android.permission.BLUETOOTH_CONNECT")
            val adapter = checkNotNull(context.getSystemService(BluetoothManager::class.java)?.adapter) { "No Bluetooth on this system" }
            fun switch(on: Boolean) {
                shell(automation, "cmd bluetooth_manager ${if (on) "enable" else "disable"}")
                await("Bluetooth on=$on", 20_000) { adapter.isEnabled == on }
            }
            val told = java.util.Collections.synchronizedList(ArrayList<Boolean>())
            val probe = CarlifeBtProbe(context, onBluetooth = { told += it })
            fun listeners(): Set<String> = synchronized(field(probe, "lock")!!) { (field(probe, "servers") as Map<*, *>).keys.map { "$it" }.toSet() }
            val all = CarlifeBtProbe.UUIDS.map { it.first }.toSet()
            var changes = 0
            lateinit var calls: CarCalls
            onMain(test) { calls = CarCalls(context) { changes++ }; calls.start() }

            switch(true)
            onMain(test) { probe.start() }
            await("the listeners", 10_000, { "${listeners()}" }) { listeners() == all }
            await("no car", 10_000, { "${calls.status}" }) { calls.status.state == CarCallPolicy.State.ALONE }

            for (round in 1..2) {
                told.clear()
                switch(false)
                await("the word that Bluetooth is off", 10_000, { "$told" }) { false in told }
                check(listeners().isEmpty()) { "Listeners without Bluetooth: ${listeners()}" }
                await("the page to know it", 10_000, { "${calls.status}" }) { calls.status.state == CarCallPolicy.State.OFF }
                switch(true)
                val since = SystemClock.elapsedRealtime()
                await("the listeners again", 15_000, { "${listeners()} $told" }) { listeners() == all }
                result.putString("back $round", "after ${SystemClock.elapsedRealtime() - since} ms")
                // A listener that Android had ended may be back before the word that Bluetooth is on.
                await("the word that Bluetooth is on", 10_000, { "$told" }) { told.lastOrNull() == true }
                await("the page again", 10_000, { "${calls.status}" }) { calls.status.state == CarCallPolicy.State.ALONE }
            }

            // Android ends one listener by itself.
            val gone = checkNotNull((field(probe, "servers") as Map<*, *>)["carlife"]) as android.bluetooth.BluetoothServerSocket
            gone.close()
            await("the one that had ended", 15_000, { "${listeners()}" }) { listeners() == all && (field(probe, "servers") as Map<*, *>)["carlife"] !== gone }

            // A wait that begins without Bluetooth.
            onMain(test) { probe.stop("qa") }
            check(listeners().isEmpty())
            switch(false)
            told.clear()
            onMain(test) { probe.start() }
            await("the word at the beginning", 5_000) { told.toList() == listOf(false) }
            switch(true)
            await("the listeners of a wait that began without Bluetooth", 15_000, { "${listeners()}" }) { listeners() == all }
            onMain(test) { probe.stop("qa") }
            SystemClock.sleep(1_500)
            check(listeners().isEmpty()) { "Listeners after the end: ${listeners()}" }

            val near = arrayOfNulls<Boolean>(1)
            onMain(test) { CarBtState.check(context, null) { near[0] = it } }
            await("the answer about a car", 5_000) { near[0] != null }
            check(near[0] == false) { "A car without a car" }
            onMain(test) { calls.stop() }
            result.putString("the car is called", called(test, automation, adapter, ::switch))
            result.putString("bluetooth", "off and on twice, one listener ended, a wait that began without it; the page changed $changes times")
        } catch (error: Throwable) { result.putString("error", android.util.Log.getStackTraceString(error)) }
        finally { ui?.let { runCatching { shell(it, "cmd bluetooth_manager enable") } } }
        test.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    /**
     * With the rights of the activation NewEra switches Bluetooth on and calls a device. There is none to answer here, so this
     * shows that Android lets it do both, and that nobody is called who is not paired.
     */
    private fun called(test: Instrumentation, ui: UiAutomation, adapter: android.bluetooth.BluetoothAdapter, switch: (Boolean) -> Unit): String {
        val context = test.targetContext
        check(!CarReach.ready(context)) { "Ready without an activation" }
        DelegatedDesktopInstrumentation.grants(DelegatedDesktopInstrumentation.Grants(ui, listOf("android.permission.INJECT_EVENTS")))
        try {
            check(CarReach.ready(context)) { "Not ready with an activation" }
            switch(true)
            val answers = listOf("connect" to CarReach.connect(context, "02:11:22:33:44:55"), "again" to CarReach.connect(context, "02:11:22:33:44:56"))
            check(context.checkSelfPermission("android.permission.BLUETOOTH_PRIVILEGED") != android.content.pm.PackageManager.PERMISSION_GRANTED) { "The rights were not given back" }
            switch(false)
            val reach = CarReach(context)
            onMain(test) { reach.start() }
            await("Bluetooth that NewEra switches on", 20_000) { adapter.isEnabled }
            SystemClock.sleep(9_000) // The first round: nothing is paired.
            check(CarReachState.now == CarReachState.Now.IDLE) { "Called somebody: ${CarReachState.now}" }
            val pairing = asked(context, test, reach)
            val knows = told(context, test)
            switch(false) // By hand now.
            SystemClock.sleep(1_500)
            onMain(test) { reach.stop(); reach.start() }
            SystemClock.sleep(6_000)
            check(!adapter.isEnabled) { "Switched on again although it had been switched off by hand" }
            switch(true)
            onMain(test) { reach.stop() }
            return "$answers, $pairing, $knows, Bluetooth switched on by itself once, and left off when it was switched off by hand"
        } finally { DelegatedDesktopInstrumentation.grants(null); ui.dropShellPermissionIdentity() }
    }

    /**
     * The head unit says over the cable who it is, and this phone is not paired with it: NewEra begins to pair. Nobody is near
     * an emulator, so Android must report that, and NewEra must not take it for the answer of a person.
     */
    private fun asked(context: android.content.Context, test: Instrumentation, reach: CarReach): String {
        val stranger = "AA:BB:CC:00:11:22"
        val since = SystemClock.elapsedRealtime()
        onMain(test) { CarReachState.told(stranger) }
        check(CarReach.unpaired(context) == stranger) { "The head unit is taken for paired" }
        await("the pairing that begins by itself", 15_000, { "${CarReachState.now}" }) { CarReachState.now == CarReachState.Now.PAIRING }
        val begun = SystemClock.elapsedRealtime() - since
        await("the end of it", 95_000, { "${CarReachState.now}" }) { CarReachState.now != CarReachState.Now.PAIRING }
        val over = SystemClock.elapsedRealtime() - since
        val asked = context.getSharedPreferences("car_reach", 0).getStringSet("asked", null).orEmpty()
        check(stranger !in asked) { "Nobody was there, and it counts as answered" }
        onMain(test) { CarReachState.forget() }
        check(CarReach.unpaired(context) == null)
        return "pairing began after $begun ms and ended after $over ms"
    }

    /** What a head unit is told about this phone, the switch "Phone calls" of a device, and a pairing that is begun anew. */
    private fun told(context: android.content.Context, test: Instrumentation): String {
        val device = "AA:BB:CC:00:11:22"
        val phone = java.util.concurrent.LinkedBlockingQueue<Pair<String, String>>()
        CarReach.phone(context) { address, name -> phone += address to name }
        val (address, name) = checkNotNull(phone.poll(10, java.util.concurrent.TimeUnit.SECONDS)) { "No word about this phone" }
        check(Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}").matches(address)) { "The head unit would not know this phone: '$address'" }
        check(name.isNotBlank())
        fun calls(turnOn: Boolean): Boolean? {
            val answer = java.util.concurrent.LinkedBlockingQueue<String>()
            onMain(test) { CarReach.calls(context, device, turnOn) { answer += "$it" } }
            return checkNotNull(answer.poll(10, java.util.concurrent.TimeUnit.SECONDS)) { "No answer about the calls" }.toBooleanStrictOrNull()
        }
        val before = calls(turnOn = false)
        check(before != null) { "Android does not say whether a device may take the calls" }
        calls(turnOn = true)
        val begun = java.util.concurrent.LinkedBlockingQueue<Boolean>()
        onMain(test) { CarReach.pairAnew(context, device) { begun += it } }
        val anew = checkNotNull(begun.poll(20, java.util.concurrent.TimeUnit.SECONDS)) { "The pairing anew did not end" }
        check(CarReach.mine(context) == device) { "The car that is paired anew is no longer the chosen one" }
        onMain(test) { CarReach.choose(context, null) }
        return "the phone names itself, a device may take calls: $before, a pairing anew begun: $anew"
    }

    private fun field(owner: Any, name: String): Any? = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner)
    private fun shell(ui: UiAutomation, command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).use { it.readBytes().toString(Charsets.UTF_8) }
    private fun onMain(test: Instrumentation, action: () -> Unit) {
        var failure: Throwable? = null
        test.runOnMainSync { failure = runCatching(action).exceptionOrNull() }
        failure?.let { throw it }
    }
    private fun await(what: String, millis: Long, state: () -> String = { "" }, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + millis
        while (!condition()) { check(SystemClock.elapsedRealtime() < end) { "Timed out waiting for $what ${state()}" }; SystemClock.sleep(100) }
    }
}
