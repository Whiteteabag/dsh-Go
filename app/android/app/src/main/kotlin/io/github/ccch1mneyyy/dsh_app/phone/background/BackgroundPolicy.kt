package io.github.ccch1mneyyy.dsh_app.phone.background

// Pure decision logic for 不打扰模式: display sizing, the hard-gate on which
// screens/windows must be handed back, and the sensitive-action test. No Android types,
// so it is unit-tested on the JVM and shared by the engine and the driver.

object BackgroundPolicy {
    /**
     * User-selected viewport, fixed for one BackgroundDisplay instance, not a logical task.
     * "main" mirrors the default display and is resolved when the display is created; "custom"
     * carries its own pixel size and density. Sizes stay inside a memory budget: one RGBA
     * ImageReader pair of [MAX_PIXELS] is about 40 MB, so wider screens are not accepted.
     */
    data class Viewport(val preset: String, val width: Int, val height: Int, val dpi: Int) {
        companion object {
            const val PRESET_PORTRAIT = "portrait"
            const val PRESET_LANDSCAPE = "landscape"
            const val PRESET_MAIN = "main"
            const val PRESET_CUSTOM = "custom"

            const val MIN_SIDE = 360
            const val MAX_SIDE = 3200
            const val MIN_DPI = 120
            const val MAX_DPI = 640
            const val DEFAULT_DPI = 320
            const val MAX_PIXELS = 5_000_000L

            val PORTRAIT = Viewport(PRESET_PORTRAIT, 720, 1600, DEFAULT_DPI)
            val LANDSCAPE = Viewport(PRESET_LANDSCAPE, 1600, 720, DEFAULT_DPI)
            val MAIN = Viewport(PRESET_MAIN, 0, 0, 0)
            val CUSTOM = Viewport(PRESET_CUSTOM, 1080, 2400, 440)

            fun parse(value: Any?): Viewport? = when (value) {
                PRESET_PORTRAIT -> PORTRAIT
                PRESET_LANDSCAPE -> LANDSCAPE
                PRESET_MAIN -> MAIN
                PRESET_CUSTOM -> CUSTOM
                else -> null
            }

            /** A custom viewport from the channel; null when any value is out of range. */
            fun custom(width: Any?, height: Any?, dpi: Any?): Viewport? {
                val w = (width as? Number)?.toInt() ?: return null
                val h = (height as? Number)?.toInt() ?: return null
                val d = (dpi as? Number)?.toInt() ?: return null
                return custom(w, h, d)
            }

            fun custom(width: Int, height: Int, dpi: Int): Viewport? {
                if (width !in MIN_SIDE..MAX_SIDE || height !in MIN_SIDE..MAX_SIDE) return null
                if (dpi !in MIN_DPI..MAX_DPI) return null
                if (width.toLong() * height > MAX_PIXELS) return null
                return Viewport(PRESET_CUSTOM, width, height, dpi)
            }
        }
    }

    /** Lowest Android the trusted, own-focus virtual display needs (OWN_FOCUS is 14+). */
    const val MIN_SDK = 34

    enum class Unready { OFF, ANDROID, SWITCHING, CHANNEL, UNKNOWN_MODE }

    /**
     * Why the selected mode is not ready, or null. The whole admission model: a mode other than
     * off, Android 14+, no channel switch in progress, and the channel's own reason (not installed,
     * not running, not authorized, not connected). Self-check results are not an input.
     */
    fun unready(mode: String, androidOk: Boolean, switching: Boolean, channelReason: String?): Unready? = when {
        mode == "off" -> Unready.OFF
        mode !in setOf("shizuku", "sui", "root", "adb") -> Unready.UNKNOWN_MODE
        !androidOk -> Unready.ANDROID
        switching -> Unready.SWITCHING
        channelReason != null -> Unready.CHANNEL
        else -> null
    }

    data class Capacity(val effective: Int, val reason: String?)

    /**
     * Background slots a new task may take now. [busy] is real momentary occupancy only (a channel
     * switch, a self-check run, a screen-off interruption, a keep restore). [peerLimit] is what the
     * live link carries, 0 when there is none.
     */
    fun capacity(mode: String, androidOk: Boolean, busy: Boolean, peerLimit: Int, configured: Int): Capacity = when {
        mode == "off" -> Capacity(0, "off")
        !androidOk -> Capacity(0, "unsupported")
        busy -> Capacity(0, "busy")
        peerLimit <= 0 -> Capacity(0, "connectionRequired")
        peerLimit < configured -> Capacity(peerLimit, "transportSerial")
        else -> Capacity(configured, null)
    }

    /**
     * Legacy request sizing, retaining its portrait-normalized aspect semantics.
     * Fixed viewport presets use Viewport instead; reversing these aspect arguments is not landscape.
     */
    fun displaySize(shortSide: Int, aspectW: Int, aspectH: Int): IntArray {
        val short = (shortSide / 2 * 2).coerceIn(360, 1080)
        val w = minOf(aspectW, aspectH).coerceAtLeast(1)
        val h = maxOf(aspectW, aspectH).coerceAtLeast(1)
        var long = (short.toLong() * h / w).toInt()
        long = (long / 2 * 2).coerceIn(short, short * 3)
        return intArrayOf(short, long)
    }

    /** True when this window must be handed back to the user rather than driven. */
    fun mustHandBack(secure: Boolean, locked: Boolean): Boolean = secure || locked

    /** Whether an action on an element needs confirmation, from its flags + label. */
    fun needsConfirm(flags: Int, label: String, submit: Boolean, firstInApp: Boolean): Boolean {
        if (firstInApp) return true
        if (submit) return true
        if (flags and Proto.FLAG_SENSITIVE != 0) return true
        return BackgroundTree.isSensitiveLabel(label)
    }
}
