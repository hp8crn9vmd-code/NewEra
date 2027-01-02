// SPDX-License-Identifier: GPL-3.0-or-later
package carlinkpro.sdk

import android.content.Context
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import carlinkpro.*
import carlinkpro.Phase as EnginePhase
import carlinkpro.wireless.WirelessTarget
import org.aionlink.iccoa.UsbAccessoryIdentity
import org.aionlink.projection.UibcEvent

internal fun accepts(accessory: UsbAccessory) = UsbAccessoryIdentity.isObservedIccoa(
    accessory.manufacturer, accessory.model, accessory.version)

class Routes(private val authorize: (Route) -> Grant?, private val options: SessionOptions = SessionOptions()) {
    fun usb(manager: UsbManager, accessory: UsbAccessory): Endpoint {
        require(accepts(accessory))
        return connection(Mode.USB_ONLY) { openAccessory(manager, accessory) }
    }

    /** The head unit is met over Bluetooth, which names its Wi-Fi. [grant] may wait for the driver and the PIN. */
    fun wireless(context: Context, target: WirelessTarget, wireless: WirelessOptions, grant: () -> Grant?) =
        connection(Mode.WIRELESS) { attempt ->
            val link = WirelessLink(context.applicationContext, target, wireless, grant, attempt::step, attempt::note)
            attempt.own { link.close() }
            link.route()
        }

    /** For a connection whose bytes the caller moves itself. */
    fun endpoint(mode: Mode, open: () -> Route): Endpoint = connection(mode) { open() }

    private fun connection(mode: Mode, open: (Attempt) -> Route) = Endpoint(mode) { run ->
        val engine = PhoneEngine({ open(run) }, authorize, retries = 0, onPhase = {
            when (it) {
                EnginePhase.CONFIRMED_SENT -> run.phase(Phase.NEGOTIATING)
                EnginePhase.CONTROL -> run.phase(Phase.CONNECTED)
                else -> Unit
            }
        }, onTouch = { input ->
            run.signal {
                when (input) {
                    is UibcEvent.Key -> onKey(input.keyCode, input.action, input.metaState)
                    is UibcEvent.Touch -> {
                        val format = run.output?.format
                        onTouch(Touch(input.action, input.width.takeIf { it > 0 } ?: format?.width ?: 0,
                            input.height.takeIf { it > 0 } ?: format?.height ?: 0,
                            input.pointers.map { Point(it.id, it.x, it.y) }))
                    }
                }
            }
        }, onIdr = { run.signal { onKeyFrameRequest() } }, options = options,
            onMicrophone = { run.signal { onMicrophone(it) } }, onStep = run::step, onNote = run::note) { stream ->
            val m = stream.picture
            val audio = when {
                stream.aac -> Audio.AAC_ADTS
                stream.lpcm -> Audio.PCM16_LE
                else -> Audio.NONE
            }
            val format = Format(m.width, m.height, m.fps, m.bitrate,
                if (stream.mode.profile == 1) Avc.CONSTRAINED_BASELINE else Avc.CONSTRAINED_HIGH,
                audio, if (audio == Audio.NONE) 0 else 48000)
            val headers = java.util.concurrent.atomic.AtomicReference(ByteArray(0))
            run.publish(Output(format, run, headers::set, { data, time, key ->
                val csd = headers.get()
                stream.isActive && stream.video(if (key && csd.isNotEmpty()) csd + data else data, time, key)
            }, { packet, time ->
                if (stream.isActive) {
                    if (stream.aac) stream.audio(packet, time) else stream.pcm16Le(packet, time)
                    true
                } else false
            }))
        }
        run.own { engine.close() }
        run.microphone = engine::microphone
        engine.run().reason
    }
}

internal val End.reason: Reason get() = when (this) {
    End.CANCELLED -> Reason.CANCELLED
    End.DENIED -> Reason.DENIED
    End.REJECTED -> Reason.REJECTED
    End.PAIR_AGAIN_REQUIRED -> Reason.PAIR_AGAIN
    End.APPROVAL_REQUIRED -> Reason.APPROVAL_REQUIRED
    End.INVALID -> Reason.INVALID
    End.DISCONNECTED -> Reason.DISCONNECTED
    End.LOST -> Reason.LOST
    End.TIMEOUT -> Reason.TIMEOUT
    End.LOCAL_ERROR -> Reason.ERROR
}
