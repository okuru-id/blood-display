package com.kurob.blooddisplay

import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/** Yang diterima laptop di luar protokol dasar. Laptop menyebutnya di `welcome`, dan app hanya mengirim yang disebut. */
data class LaptopFeatures(
    var multitouch: Boolean = false,
    var rightClick: Boolean = false,
    var keys: Boolean = false,
) {
    constructor(names: List<String>) : this(
        multitouch = names.contains("multitouch"),
        rightClick = names.contains("rightClick"),
        keys = names.contains("keys"),
    )
}

/**
 * Mengirim sentuhan dan keyboard dari layar Android ke laptop.
 * Pasangan `InputSender` di iOS — di sini tidak ada Pencil, jadi bagian itu tidak ada;
 * pressure dari stylus Android dikirim sebagai `pencil` bila ada.
 */
class InputSender {
    var send: ((JSONObject) -> Unit)? = null

    /** Ganti hanya sesudah `reset`, supaya yang masih menempel dilepas dengan cara lama. */
    var features = LaptopFeatures()

    var pictureWidth = 1.0
        set(value) {
            field = value
            translator.pictureWidth = value
        }
    var pictureHeight = 1.0
        set(value) {
            field = value
            translator.pictureHeight = value
        }

    private val translator = TouchTranslator()
    private val numbers = HashMap<Int, Int>()
    private val stylusPointers = HashSet<Int>()
    private val pressedKeys = HashSet<Int>()
    private val main = Handler(Looper.getMainLooper())
    private var decision: Runnable? = null

    // MARK: Jari dan stylus

    fun began(pointerId: Int, position: TouchTranslator.Position, timeSeconds: Double) {
        if (numbers.containsKey(pointerId) || stylusPointers.contains(pointerId)) return
        var number = 0
        while (numbers.values.contains(number)) number += 1
        numbers[pointerId] = number
        if (features.multitouch) {
            sendTouches(listOf(Triple(number, "down", position)))
        } else {
            put(translator.began(number, position, timeSeconds))
        }
        waitForSecondFinger()
    }

    fun stylusBegan(pointerId: Int, position: TouchTranslator.Position) {
        cancelFingers()
        stylusPointers.add(pointerId)
        sendPencil("down", position, 0.0)
    }

    fun moved(changes: List<Pair<Int, TouchTranslator.Position>>, stylusPressure: Map<Int, Double>) {
        val fingerChanges = ArrayList<Pair<Int, TouchTranslator.Position>>()
        for ((pointerId, position) in changes) {
            if (stylusPointers.contains(pointerId)) {
                val pressure = stylusPressure[pointerId] ?: 0.0
                sendPencil("move", position, pressure)
            } else {
                numbers[pointerId]?.let { fingerChanges.add(it to position) }
            }
        }
        if (fingerChanges.isEmpty()) return
        if (features.multitouch) {
            sendTouches(fingerChanges.map { Triple(it.first, "move", it.second) })
        } else {
            put(translator.moved(fingerChanges))
        }
    }

    fun ended(pointerId: Int, position: TouchTranslator.Position, timeSeconds: Double) {
        if (stylusPointers.remove(pointerId)) {
            sendPencil("up", position, 0.0)
            return
        }
        val number = numbers.remove(pointerId) ?: return
        if (features.multitouch) {
            sendTouches(listOf(Triple(number, "up", position)))
        } else {
            put(translator.ended(number, position, timeSeconds))
        }
    }

    fun cancelled() {
        for (pointerId in stylusPointers) {
            // Letak terakhir tidak diketahui di sini; laptop melepas pada posisi 0,
            // yang aman karena tombolnya naik.
            sendPencil("up", TouchTranslator.Position(0.0, 0.0, 0.0, 0.0), 0.0)
        }
        stylusPointers.clear()
        if (numbers.isNotEmpty()) cancelFingers()
    }

    /** Stylus melayang di atas layar (hover). */
    fun hovered(position: TouchTranslator.Position) {
        if (numbers.isNotEmpty() || stylusPointers.isNotEmpty()) return
        put(listOf(TouchTranslator.Output.Pointer("moved", position.x, position.y)))
    }

    // MARK: Keyboard

    /** Mengirim kode tombol USB HID, jadi susunan hurufnya ditentukan laptop. Hasilnya: apakah tombolnya diambil. */
    fun key(usage: Int, down: Boolean): Boolean {
        if (!features.keys) return false
        val changed = if (down) pressedKeys.add(usage) else pressedKeys.remove(usage)
        if (!changed) return true
        send?.invoke(JSONObject().apply {
            put("type", "key")
            put("usage", usage)
            put("down", down)
        })
        return true
    }

    /** Melepas semuanya, supaya tidak ada tombol yang tertinggal ditekan di laptop. */
    fun reset() {
        cancelFingers()
        for (pointerId in stylusPointers) {
            sendPencil("up", TouchTranslator.Position(0.0, 0.0, 0.0, 0.0), 0.0)
        }
        stylusPointers.clear()
        for (usage in pressedKeys) {
            send?.invoke(JSONObject().apply {
                put("type", "key")
                put("usage", usage)
                put("down", false)
            })
        }
        pressedKeys.clear()
    }

    // MARK: Isi

    private fun cancelFingers() {
        decision?.let { main.removeCallbacks(it) }
        decision = null
        if (features.multitouch) {
            if (numbers.isNotEmpty()) {
                send?.invoke(JSONObject().apply {
                    put("type", "touches")
                    put("cancel", true)
                })
            }
        } else {
            put(translator.cancelled())
        }
        numbers.clear()
    }

    private fun waitForSecondFinger() {
        if (!translator.isDeciding) return
        decision?.let { main.removeCallbacks(it) }
        val runnable = Runnable { put(translator.waited()) }
        decision = runnable
        main.postDelayed(runnable, (TouchTranslator.PATIENCE * 1000).toLong())
    }

    private fun put(outputs: List<TouchTranslator.Output>) {
        for (output in outputs) {
            when (output) {
                is TouchTranslator.Output.Pointer -> send?.invoke(JSONObject().apply {
                    put("type", "touch")
                    put("phase", output.phase)
                    put("x", fine(output.x))
                    put("y", fine(output.y))
                })
                is TouchTranslator.Output.Scroll -> send?.invoke(JSONObject().apply {
                    put("type", "scroll")
                    put("dx", fine(output.dx))
                    put("dy", fine(output.dy))
                })
                is TouchTranslator.Output.ScrollEnded -> send?.invoke(JSONObject().apply {
                    put("type", "scroll")
                    put("dx", 0)
                    put("dy", 0)
                    put("phase", "ended")
                })
                is TouchTranslator.Output.SecondaryClick -> {
                    if (features.rightClick) {
                        send?.invoke(JSONObject().apply {
                            put("type", "click")
                            put("button", "right")
                            put("x", fine(output.x))
                            put("y", fine(output.y))
                        })
                    }
                }
            }
        }
    }

    private fun sendTouches(points: List<Triple<Int, String, TouchTranslator.Position>>) {
        val array = org.json.JSONArray()
        for ((id, phase, position) in points) {
            array.put(JSONObject().apply {
                put("id", id)
                put("phase", phase)
                put("x", fine(position.x))
                put("y", fine(position.y))
            })
        }
        send?.invoke(JSONObject().apply {
            put("type", "touches")
            put("points", array)
        })
    }

    private fun sendPencil(phase: String, position: TouchTranslator.Position, pressure: Double) {
        send?.invoke(JSONObject().apply {
            put("type", "pencil")
            put("phase", phase)
            put("x", fine(position.x))
            put("y", fine(position.y))
            put("pressure", fine(pressure))
            // Sudut dalam radian: tegak lurus layar 1,57 dan rebah 0; arah 0 ke kanan.
            put("altitude", fine(1.57))
            put("azimuth", fine(0.0))
        })
    }

    private fun fine(value: Double): Double = kotlin.math.round(value * 100_000) / 100_000.0
}
