package com.kurob.blooddisplay

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import android.widget.ImageView

/**
 * Layar laptop: video di SurfaceView, dan penunjuk mouse sebagai ImageView terpisah di atasnya
 * supaya tetap bergerak walau gambarnya diam. Pasangan `ScreenView` di iOS.
 */
class ScreenView(context: Context) : FrameLayout(context) {
    /** Diisi selama laptop tersambung. */
    var input: InputSender? = null

    /** Ukuran jendela berubah, termasuk saat Android diputar. */
    var onResize: (() -> Unit)? = null

    /** Dipanggil saat permukaan video siap. */
    var onSurfaceReady: ((android.view.Surface) -> Unit)? = null

    val surfaceView: SurfaceView = SurfaceView(context)
    private val pointerView = ImageView(context)
    private var spot = CursorSpot()
    private var picture: CursorPicture? = null
    private var videoWidth = 0
    private var videoHeight = 0

    /** Tidak ikut menunggu gambar layar berikutnya, jadi letak penunjuk selalu yang terbaru. */
    private val soon = Handler.createAsync(Looper.getMainLooper())

    init {
        setBackgroundColor(android.graphics.Color.BLACK)
        // SurfaceView tidak bisa digambar Canvas di atasnya di jendela yang sama, jadi
        // penunjuk adalah subview biasa di FrameLayout di atas SurfaceView.
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                onSurfaceReady?.invoke(holder.surface)
                reportSize()
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                reportSize()
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {}
        })
        surfaceView.isFocusable = true
        surfaceView.isFocusableInTouchMode = true
        addView(surfaceView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        pointerView.scaleType = ImageView.ScaleType.FIT_XY
        pointerView.visibility = INVISIBLE
        addView(
            pointerView,
            // Letaknya dihitung dari pojok kiri atas, juga di bahasa yang ditulis dari kanan.
            LayoutParams(1, 1, Gravity.TOP or Gravity.LEFT),
        )
        isFocusable = true
        isFocusableInTouchMode = true
    }

    /** Di utas utama. */
    fun setVideoSize(width: Int, height: Int) {
        videoWidth = width
        videoHeight = height
        placePointer()
    }

    /** Di utas utama; `PointerFeed` yang memanggilnya. */
    fun move(to: CursorSpot) {
        spot = to
        placePointer()
    }

    /** Boleh dari utas mana saja. */
    fun setPointer(picture: CursorPicture) {
        val bitmap = BitmapFactory.decodeByteArray(picture.png, 0, picture.png.size) ?: return
        soon.post {
            this.picture = picture
            pointerView.setImageBitmap(bitmap)
            placePointer()
        }
    }

    fun reset() {
        soon.post {
            spot = CursorSpot()
            picture = null
            pointerView.setImageBitmap(null)
            pointerView.visibility = INVISIBLE
        }
    }

    /** Bagian layar yang ditempati video. Tidak penuh hanya kalau bentuknya beda dari panel. */
    private fun videoArea(): Rect {
        val w = width
        val h = height
        if (w <= 0 || h <= 0 || videoWidth <= 0 || videoHeight <= 0) return Rect(0, 0, w, h)
        val aspect = videoWidth.toFloat() / videoHeight.toFloat()
        val boxAspect = w.toFloat() / h.toFloat()
        return if (aspect > boxAspect) {
            val scaledHeight = (w / aspect).toInt()
            val top = (h - scaledHeight) / 2
            Rect(0, top, w, top + scaledHeight)
        } else {
            val scaledWidth = (h * aspect).toInt()
            val left = (w - scaledWidth) / 2
            Rect(left, 0, left + scaledWidth, h)
        }
    }

    /**
     * Penunjuk digeser, bukan ditata ulang: menata ulang di setiap gerakan membuat seluruh jendela
     * dihitung lagi. Tata letaknya hanya berubah kalau ukuran penunjuknya berubah.
     */
    private fun placePointer() {
        val pic = picture
        if (pic == null || !spot.visible) {
            pointerView.visibility = INVISIBLE
            return
        }
        val area = videoArea()
        if (area.width() <= 0 || area.height() <= 0) return
        val pointerWidth = (pic.width * area.width()).toInt().coerceAtLeast(1)
        val pointerHeight = (pic.height * area.height()).toInt().coerceAtLeast(1)
        val params = pointerView.layoutParams
        if (params.width != pointerWidth || params.height != pointerHeight) {
            params.width = pointerWidth
            params.height = pointerHeight
            pointerView.layoutParams = params
        }
        pointerView.translationX = (area.left + spot.x * area.width() - pic.anchorX * pointerWidth).toFloat()
        pointerView.translationY = (area.top + spot.y * area.height() - pic.anchorY * pointerHeight).toFloat()
        pointerView.visibility = VISIBLE
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        placePointer()
        reportSize()
    }

    private var reportedWidth = 0
    private var reportedHeight = 0

    private fun reportSize() {
        val w = width
        val h = height
        if (w == reportedWidth && h == reportedHeight) return
        if (w <= 0 || h <= 0) return
        reportedWidth = w
        reportedHeight = h
        post { onResize?.invoke() }
    }

    // MARK: Masukan

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val sender = input
        if (sender != null) {
            handleMotion(event, sender)
            return true
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val sender = input ?: return super.onGenericMotionEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_HOVER_MOVE) {
            sender.hovered(position(event.x.toDouble(), event.y.toDouble()))
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    private fun handleMotion(event: MotionEvent, sender: InputSender) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val index = event.actionIndex
                val pointerId = event.getPointerId(index)
                val pos = position(event.getX(index).toDouble(), event.getY(index).toDouble())
                val timeSeconds = event.eventTime / 1000.0
                if (isStylus(event, index)) {
                    sender.stylusBegan(pointerId, pos)
                } else {
                    sender.began(pointerId, pos, timeSeconds)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val changes = ArrayList<Pair<Int, TouchTranslator.Position>>()
                val pressures = HashMap<Int, Double>()
                for (i in 0 until event.pointerCount) {
                    val pointerId = event.getPointerId(i)
                    changes.add(pointerId to position(event.getX(i).toDouble(), event.getY(i).toDouble()))
                    if (isStylus(event, i)) {
                        pressures[pointerId] = event.getPressure(i).toDouble()
                    }
                }
                sender.moved(changes, pressures)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val index = event.actionIndex
                val pointerId = event.getPointerId(index)
                val pos = position(event.getX(index).toDouble(), event.getY(index).toDouble())
                sender.ended(pointerId, pos, event.eventTime / 1000.0)
            }
            MotionEvent.ACTION_CANCEL -> sender.cancelled()
            else -> {
            }
        }
    }

    private fun isStylus(event: MotionEvent, index: Int): Boolean {
        val toolType = if (Build.VERSION.SDK_INT >= 21) {
            event.getToolType(index)
        } else {
            MotionEvent.TOOL_TYPE_FINGER
        }
        return toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
    }

    private fun position(xPx: Double, yPx: Double): TouchTranslator.Position {
        val area = videoArea()
        val w = area.width().coerceAtLeast(1)
        val h = area.height().coerceAtLeast(1)
        val nx = ((xPx - area.left) / w).coerceIn(0.0, 1.0)
        val ny = ((yPx - area.top) / h).coerceIn(0.0, 1.0)
        return TouchTranslator.Position(nx, ny, xPx, yPx)
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val sender = input
        if (sender != null) {
            val usage = hidUsage(event.keyCode)
            if (usage != null) {
                val down = event.action == android.view.KeyEvent.ACTION_DOWN
                if (sender.key(usage, down)) return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        /** Kode kunci Android ke USB HID usage (HID 1.12, pemetaan umum). */
        fun hidUsage(keyCode: Int): Int? = when (keyCode) {
            android.view.KeyEvent.KEYCODE_A -> 0x04
            android.view.KeyEvent.KEYCODE_B -> 0x05
            android.view.KeyEvent.KEYCODE_C -> 0x06
            android.view.KeyEvent.KEYCODE_D -> 0x07
            android.view.KeyEvent.KEYCODE_E -> 0x08
            android.view.KeyEvent.KEYCODE_F -> 0x09
            android.view.KeyEvent.KEYCODE_G -> 0x0A
            android.view.KeyEvent.KEYCODE_H -> 0x0B
            android.view.KeyEvent.KEYCODE_I -> 0x0C
            android.view.KeyEvent.KEYCODE_J -> 0x0D
            android.view.KeyEvent.KEYCODE_K -> 0x0E
            android.view.KeyEvent.KEYCODE_L -> 0x0F
            android.view.KeyEvent.KEYCODE_M -> 0x10
            android.view.KeyEvent.KEYCODE_N -> 0x11
            android.view.KeyEvent.KEYCODE_O -> 0x12
            android.view.KeyEvent.KEYCODE_P -> 0x13
            android.view.KeyEvent.KEYCODE_Q -> 0x14
            android.view.KeyEvent.KEYCODE_R -> 0x15
            android.view.KeyEvent.KEYCODE_S -> 0x16
            android.view.KeyEvent.KEYCODE_T -> 0x17
            android.view.KeyEvent.KEYCODE_U -> 0x18
            android.view.KeyEvent.KEYCODE_V -> 0x19
            android.view.KeyEvent.KEYCODE_W -> 0x1A
            android.view.KeyEvent.KEYCODE_X -> 0x1B
            android.view.KeyEvent.KEYCODE_Y -> 0x1C
            android.view.KeyEvent.KEYCODE_Z -> 0x1D
            android.view.KeyEvent.KEYCODE_1 -> 0x1E
            android.view.KeyEvent.KEYCODE_2 -> 0x1F
            android.view.KeyEvent.KEYCODE_3 -> 0x20
            android.view.KeyEvent.KEYCODE_4 -> 0x21
            android.view.KeyEvent.KEYCODE_5 -> 0x22
            android.view.KeyEvent.KEYCODE_6 -> 0x23
            android.view.KeyEvent.KEYCODE_7 -> 0x24
            android.view.KeyEvent.KEYCODE_8 -> 0x25
            android.view.KeyEvent.KEYCODE_9 -> 0x26
            android.view.KeyEvent.KEYCODE_0 -> 0x27
            android.view.KeyEvent.KEYCODE_ENTER -> 0x28
            android.view.KeyEvent.KEYCODE_ESCAPE -> 0x29
            android.view.KeyEvent.KEYCODE_DEL -> 0x2A
            android.view.KeyEvent.KEYCODE_TAB -> 0x2B
            android.view.KeyEvent.KEYCODE_SPACE -> 0x2C
            android.view.KeyEvent.KEYCODE_MINUS -> 0x2D
            android.view.KeyEvent.KEYCODE_EQUALS -> 0x2E
            android.view.KeyEvent.KEYCODE_LEFT_BRACKET -> 0x2F
            android.view.KeyEvent.KEYCODE_RIGHT_BRACKET -> 0x30
            android.view.KeyEvent.KEYCODE_BACKSLASH -> 0x31
            android.view.KeyEvent.KEYCODE_SEMICOLON -> 0x33
            android.view.KeyEvent.KEYCODE_APOSTROPHE -> 0x34
            android.view.KeyEvent.KEYCODE_GRAVE -> 0x35
            android.view.KeyEvent.KEYCODE_COMMA -> 0x36
            android.view.KeyEvent.KEYCODE_PERIOD -> 0x37
            android.view.KeyEvent.KEYCODE_SLASH -> 0x38
            android.view.KeyEvent.KEYCODE_CAPS_LOCK -> 0x39
            android.view.KeyEvent.KEYCODE_F1 -> 0x3A
            android.view.KeyEvent.KEYCODE_F2 -> 0x3B
            android.view.KeyEvent.KEYCODE_F3 -> 0x3C
            android.view.KeyEvent.KEYCODE_F4 -> 0x3D
            android.view.KeyEvent.KEYCODE_F5 -> 0x3E
            android.view.KeyEvent.KEYCODE_F6 -> 0x3F
            android.view.KeyEvent.KEYCODE_F7 -> 0x40
            android.view.KeyEvent.KEYCODE_F8 -> 0x41
            android.view.KeyEvent.KEYCODE_F9 -> 0x42
            android.view.KeyEvent.KEYCODE_F10 -> 0x43
            android.view.KeyEvent.KEYCODE_F11 -> 0x44
            android.view.KeyEvent.KEYCODE_F12 -> 0x45
            android.view.KeyEvent.KEYCODE_SYSRQ -> 0x46
            android.view.KeyEvent.KEYCODE_SCROLL_LOCK -> 0x47
            android.view.KeyEvent.KEYCODE_BREAK -> 0x48
            android.view.KeyEvent.KEYCODE_INSERT -> 0x49
            android.view.KeyEvent.KEYCODE_MOVE_HOME -> 0x4A
            android.view.KeyEvent.KEYCODE_PAGE_UP -> 0x4B
            android.view.KeyEvent.KEYCODE_FORWARD_DEL -> 0x4C
            android.view.KeyEvent.KEYCODE_MOVE_END -> 0x4D
            android.view.KeyEvent.KEYCODE_PAGE_DOWN -> 0x4E
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> 0x4F
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> 0x50
            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> 0x51
            android.view.KeyEvent.KEYCODE_DPAD_UP -> 0x52
            android.view.KeyEvent.KEYCODE_NUM_LOCK -> 0x53
            android.view.KeyEvent.KEYCODE_NUMPAD_DIVIDE -> 0x54
            android.view.KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> 0x55
            android.view.KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> 0x56
            android.view.KeyEvent.KEYCODE_NUMPAD_ADD -> 0x57
            android.view.KeyEvent.KEYCODE_NUMPAD_ENTER -> 0x58
            android.view.KeyEvent.KEYCODE_NUMPAD_1 -> 0x59
            android.view.KeyEvent.KEYCODE_NUMPAD_2 -> 0x5A
            android.view.KeyEvent.KEYCODE_NUMPAD_3 -> 0x5B
            android.view.KeyEvent.KEYCODE_NUMPAD_4 -> 0x5C
            android.view.KeyEvent.KEYCODE_NUMPAD_5 -> 0x5D
            android.view.KeyEvent.KEYCODE_NUMPAD_6 -> 0x5E
            android.view.KeyEvent.KEYCODE_NUMPAD_7 -> 0x5F
            android.view.KeyEvent.KEYCODE_NUMPAD_8 -> 0x60
            android.view.KeyEvent.KEYCODE_NUMPAD_9 -> 0x61
            android.view.KeyEvent.KEYCODE_NUMPAD_0 -> 0x62
            android.view.KeyEvent.KEYCODE_NUMPAD_DOT -> 0x63
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> 0x80
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> 0x81
            android.view.KeyEvent.KEYCODE_CTRL_LEFT -> 0xE0
            android.view.KeyEvent.KEYCODE_CTRL_RIGHT -> 0xE4
            android.view.KeyEvent.KEYCODE_SHIFT_LEFT -> 0xE1
            android.view.KeyEvent.KEYCODE_SHIFT_RIGHT -> 0xE5
            android.view.KeyEvent.KEYCODE_ALT_LEFT -> 0xE2
            android.view.KeyEvent.KEYCODE_ALT_RIGHT -> 0xE6
            android.view.KeyEvent.KEYCODE_META_LEFT -> 0xE3
            android.view.KeyEvent.KEYCODE_META_RIGHT -> 0xE7
            else -> null
        }
    }
}
