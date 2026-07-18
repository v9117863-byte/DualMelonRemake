package me.magnum.melonds.ui.emulator.input

import me.magnum.melonds.MelonEmulator
import me.magnum.melonds.domain.model.DualDeviceMode
import me.magnum.melonds.domain.model.Input
import me.magnum.melonds.domain.model.Point
import me.magnum.melonds.network.DualDeviceManager

class MelonTouchHandler : IInputListener {
    private var isLidClosed = false
    private var dualDeviceManager: DualDeviceManager? = null
    private var dualDeviceMode: DualDeviceMode = DualDeviceMode.OFF

    fun setDualDeviceManager(manager: DualDeviceManager?, mode: DualDeviceMode) {
        this.dualDeviceManager = manager
        this.dualDeviceMode = mode
    }

    override fun onKeyPress(key: Input) {
        if (dualDeviceMode == DualDeviceMode.SECONDARY) {
            // Secondary device usually only handles touch, but we could relay other buttons too if needed.
            // For now, only handle TOUCHSCREEN and HINGE if they are used.
            if (key == Input.HINGE) {
                handleHingePress()
            }
            return
        }

        if (key == Input.HINGE) {
            handleHingePress()
        } else {
            MelonEmulator.onInputDown(key)
        }
    }

    override fun onKeyReleased(key: Input) {
        if (dualDeviceMode == DualDeviceMode.SECONDARY) {
            if (key == Input.TOUCHSCREEN) {
                dualDeviceManager?.sendRelease()
            }
            return
        }

        if (key != Input.HINGE) {
            MelonEmulator.onInputUp(key)
        }
    }

    override fun onTouch(point: Point) {
        if (dualDeviceMode == DualDeviceMode.SECONDARY) {
            dualDeviceManager?.sendTouch(point.x, point.y)
        } else {
            MelonEmulator.onScreenTouch(point.x, point.y)
        }
    }

    private fun handleHingePress() {
// ...
        isLidClosed = !isLidClosed
        if (isLidClosed) {
            MelonEmulator.onInputDown(Input.HINGE)
        } else {
            MelonEmulator.onInputUp(Input.HINGE)
        }
    }
}