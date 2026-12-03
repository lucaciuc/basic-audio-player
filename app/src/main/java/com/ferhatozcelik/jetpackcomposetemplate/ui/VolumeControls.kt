package com.ferhatozcelik.jetpackcomposetemplate.ui

import android.media.AudioDeviceInfo
import android.view.View
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import com.ferhatozcelik.jetpackcomposetemplate.Features
import com.ferhatozcelik.jetpackcomposetemplate.R
import com.ferhatozcelik.jetpackcomposetemplate.playback.AudioText
import com.ferhatozcelik.jetpackcomposetemplate.playback.PlaybackService
import com.ferhatozcelik.jetpackcomposetemplate.volume.AbsoluteVolume
import com.ferhatozcelik.jetpackcomposetemplate.volume.SystemVolume
import com.ferhatozcelik.jetpackcomposetemplate.volume.VolumeMath
import java.util.concurrent.Executor

/**
 * The volume sliders at the bottom of the player card. The first is Android's media volume
 * for the device music plays on. The second, the app's own volume, appears by itself when
 * Android's volume is down to its lowest step (to go quieter than Android can), and goes away
 * once it is back at 0 dB. See [VolumeMath.showAppSlider].
 *
 * The rows above the Android slider grow upwards (the card is anchored at the bottom), so the
 * slider under the finger doesn't move when the second one appears.
 */
class VolumeControls(root: View, private val background: Executor) {

    private val context = root.context
    private val systemRow: View = root.findViewById(R.id.volume_row)
    private val icon: ImageView = root.findViewById(R.id.volume_icon)
    private val systemSlider: SeekBar = root.findViewById(R.id.volume_system)
    private val systemValue: TextView = root.findViewById(R.id.volume_system_value)
    private val appRow: View = root.findViewById(R.id.app_volume_row)
    private val appSlider: SeekBar = root.findViewById(R.id.volume_app)
    private val appValue: TextView = root.findViewById(R.id.volume_app_value)
    private val hint: TextView = root.findViewById(R.id.volume_hint)

    private val system = SystemVolume(context) { render() }
    private val refresh: () -> Unit = { render() }
    private var service: PlaybackService? = null
    private var draggingApp = false
    private var draggingSystem = false

    /** "Disable absolute volume" is on: Bluetooth headphones have a volume of their own. */
    private var separateHeadphoneVolume = false

    init {
        systemRow.visibility = if (Features.VOLUME) View.VISIBLE else View.GONE
        appRow.visibility = View.GONE
        hint.visibility = View.GONE

        systemSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) system.set(system.min + progress)
            }

            override fun onStartTrackingTouch(bar: SeekBar) {
                draggingSystem = true
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                draggingSystem = false
                render()
            }
        })

        appSlider.max = VolumeMath.STEPS
        appSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) service?.appVolume?.set(VolumeMath.dbForStep(progress), save = false)
            }

            override fun onStartTrackingTouch(bar: SeekBar) {
                draggingApp = true
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                draggingApp = false
                service?.appVolume?.set(VolumeMath.dbForStep(bar.progress), save = true)
                render()
            }
        })
    }

    fun attach(service: PlaybackService) {
        val appVolume = service.appVolume ?: return
        this.service = service
        appVolume.addListener(refresh)
        appVolume.refresh()
        system.start()
        render()
        background.execute {
            val separate = AbsoluteVolume.read().state == AbsoluteVolume.State.DISABLED
            systemRow.post {
                separateHeadphoneVolume = separate
                render()
            }
        }
    }

    fun detach() {
        system.stop()
        service?.appVolume?.removeListener(refresh)
        service = null
    }

    private fun render() {
        val app = service?.appVolume ?: return
        val min = system.min
        val max = system.max
        val index = system.index
        val output = app.output

        systemSlider.max = max - min
        if (!draggingSystem) systemSlider.progress = index - min
        systemSlider.isEnabled = !system.isFixed
        systemSlider.alpha = if (system.isFixed) 0.38f else 1f
        systemValue.text = index.toString()
        systemSlider.stateDescription = context.getString(R.string.volume_step, index, max)
        systemSlider.contentDescription = context.getString(
            R.string.volume_android_for,
            output?.let(AudioText::device) ?: context.getString(R.string.volume_unknown_output),
        )
        icon.setImageResource(
            when {
                index == 0 -> R.drawable.ic_volume_off
                isSpeaker(output) -> R.drawable.ic_volume_up
                else -> R.drawable.ic_headphones
            },
        )

        val showApp = draggingApp || VolumeMath.showAppSlider(index, min, app.db)
        appRow.visibility = if (showApp) View.VISIBLE else View.GONE
        if (!draggingApp) appSlider.progress = VolumeMath.stepForDb(app.db)
        appValue.text = VolumeMath.label(app.db)
        appSlider.stateDescription = appValue.text

        hint.visibility = if (separateHeadphoneVolume && isBluetooth(output)) View.VISIBLE else View.GONE
    }

    private fun isSpeaker(device: AudioDeviceInfo?) =
        device == null || device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE

    private fun isBluetooth(device: AudioDeviceInfo?) = device?.type in BLUETOOTH_TYPES

    private companion object {
        val BLUETOOTH_TYPES = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
        )
    }
}
