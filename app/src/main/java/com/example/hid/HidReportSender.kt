package com.example.hid

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import kotlin.math.abs
import kotlin.math.max

/**
 * Owns every outgoing HID report on one dedicated high-priority thread.
 *
 * - Pointer motion and scrolling are *coalesced*: deltas accumulate between flushes and go out
 *   as one report at most every [MOTION_INTERVAL_MS]. If the radio is slow, motion merges
 *   instead of queueing, so latency never builds up behind a backlog of stale reports.
 * - Buttons, keys and consumer keys run through one ordered queue, so a key-up can never
 *   overtake its key-down, and pending motion is always flushed before a click lands.
 * - When the queue goes idle, the final key/button/media state is sent once more. A congested
 *   radio silently drops reports, and a lost key-up would otherwise leave a key held down on
 *   the host (Windows then auto-repeats it).
 */
class HidReportSender(private val transport: Transport, looper: Looper? = null) {

    interface Transport {
        val motionIntervalMs: Long get() = MOTION_INTERVAL_MS
        fun isReady(): Boolean
        fun send(reportId: Byte, data: ByteArray): Boolean
    }

    companion object {
        private const val TAG = "HidReportSender"
        /** ~71 Hz: safely below Bluetooth Classic's 11.25 ms QOS_OUT ceiling to avoid TX backlog. */
        const val MOTION_INTERVAL_MS = 14L
        const val MAX_MOTION_INTERVAL_MS = 32L
        private const val BACKOFF_STEP_MS = 4L
        private const val SLOW_SEND_THRESHOLD_MS = 6L
        private const val RECOVERY_CLEAN_SENDS = 8
        private const val MAX_PENDING_REQUEUE = 254
        private const val AXIS_LIMIT = 127
        private const val CLICK_HOLD_MS = 16L
        private const val MULTI_CLICK_GAP_MS = 50L
        private const val KEY_HOLD_MS = 14L
        private const val KEY_GAP_MS = 8L
        private const val CONSUMER_HOLD_MS = 40L
        private const val SYNC_DELAY_MS = 60L
        private const val SEND_RETRY_DELAY_MS = 3L
    }

    private val thread: HandlerThread? = if (looper == null) {
        HandlerThread("hid-tx", Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
    } else {
        null
    }
    private val handler = Handler(looper ?: thread!!.looper)

    // ---- Motion accumulator (any thread, guarded by lock) ----
    private data class MotionSnapshot(val dx: Int, val dy: Int, val wheel: Int, val pan: Int)
    private val lock = Any()
    private var pendingX = 0
    private var pendingY = 0
    private var pendingWheel = 0
    private var pendingPan = 0
    private var flushScheduled = false
    private var mouseBarrierCount = 0
    @Volatile private var lastMouseSendAt = -transport.motionIntervalMs
    @Volatile private var motionIntervalMs = transport.motionIntervalMs
    private var cleanMotionSends = 0

    // ---- Device state (hid-tx thread only) ----
    private var heldButtons = 0
    private var buttons = 0
    private var stickyModifiers = 0
    private val heldKeys = LinkedHashMap<Byte, Int>() // keyCode -> modifiers held with it

    private class Op(val gapAfterMs: Long, val isMouseBarrierEnd: Boolean = false, val action: () -> Unit)
    private val ops = ArrayDeque<Op>()
    private var draining = false

    // Which report types changed since the last idle sync (hid-tx thread only).
    private var keyboardDirty = false
    private var buttonsDirty = false
    private var consumerDirty = false

    private val flushRunnable = Runnable { flushMotion() }
    private val drainRunnable = Runnable { drain() }
    private val syncRunnable = Runnable { syncState() }

    // ------------------------------------------------------------------
    // Pointer
    // ------------------------------------------------------------------

    fun move(dx: Int, dy: Int) = addMotion(dx, dy, 0, 0)

    fun scroll(wheel: Int, pan: Int) = addMotion(0, 0, wheel, pan)

    private fun addMotion(dx: Int, dy: Int, wheel: Int, pan: Int) {
        if (dx == 0 && dy == 0 && wheel == 0 && pan == 0) return
        if (!transport.isReady()) return
        synchronized(lock) {
            pendingX += dx
            pendingY += dy
            pendingWheel += wheel
            pendingPan += pan
            if (mouseBarrierCount > 0 || flushScheduled) return
            flushScheduled = true
        }
        val wait = motionIntervalMs - (SystemClock.uptimeMillis() - lastMouseSendAt)
        if (wait > 0) handler.postDelayed(flushRunnable, wait) else handler.post(flushRunnable)
    }

    private fun flushSnapshot(snap: MotionSnapshot) {
        handler.removeCallbacks(flushRunnable)
        val chunks = HidReports.splitMotion(snap.dx, snap.dy, snap.wheel, snap.pan)
        for (i in chunks.indices) {
            val chunk = chunks[i]
            if (!sendMotion(chunk.dx, chunk.dy, chunk.wheel, chunk.pan)) {
                if (i + 1 < chunks.size) {
                    var remX = 0
                    var remY = 0
                    var remW = 0
                    var remP = 0
                    for (j in (i + 1) until chunks.size) {
                        val r = chunks[j]
                        remX += r.dx
                        remY += r.dy
                        remW += r.wheel
                        remP += r.pan
                    }
                    synchronized(lock) {
                        pendingX = (pendingX + remX).coerceIn(-MAX_PENDING_REQUEUE, MAX_PENDING_REQUEUE)
                        pendingY = (pendingY + remY).coerceIn(-MAX_PENDING_REQUEUE, MAX_PENDING_REQUEUE)
                        pendingWheel = (pendingWheel + remW).coerceIn(-MAX_PENDING_REQUEUE, MAX_PENDING_REQUEUE)
                        pendingPan = (pendingPan + remP).coerceIn(-MAX_PENDING_REQUEUE, MAX_PENDING_REQUEUE)
                        flushScheduled = true
                    }
                }
                break
            }
        }
    }

    private fun releaseMouseBarrier() {
        val shouldFlush: Boolean
        synchronized(lock) {
            mouseBarrierCount = (mouseBarrierCount - 1).coerceAtLeast(0)
            shouldFlush = mouseBarrierCount == 0 && !flushScheduled &&
                (pendingX != 0 || pendingY != 0 || pendingWheel != 0 || pendingPan != 0)
            if (shouldFlush) flushScheduled = true
        }
        if (shouldFlush) {
            val wait = motionIntervalMs - (SystemClock.uptimeMillis() - lastMouseSendAt)
            if (wait > 0) handler.postDelayed(flushRunnable, wait) else handler.post(flushRunnable)
        }
    }

    private fun flushMotion() {
        synchronized(lock) {
            if (mouseBarrierCount > 0) {
                flushScheduled = false
                return
            }
        }

        val remaining = motionIntervalMs - (SystemClock.uptimeMillis() - lastMouseSendAt)
        if (remaining > 0L) {
            val hasPending = synchronized(lock) {
                val any = pendingX != 0 || pendingY != 0 || pendingWheel != 0 || pendingPan != 0
                flushScheduled = any
                any
            }
            if (hasPending) {
                handler.removeCallbacks(flushRunnable)
                handler.postDelayed(flushRunnable, remaining)
            }
            return
        }

        val cx: Int
        val cy: Int
        val cw: Int
        val cp: Int
        val hasRemainder: Boolean
        synchronized(lock) {
            val largest = max(max(abs(pendingX), abs(pendingY)), max(abs(pendingWheel), abs(pendingPan)))
            if (largest <= AXIS_LIMIT) {
                cx = pendingX; cy = pendingY; cw = pendingWheel; cp = pendingPan
                pendingX = 0; pendingY = 0; pendingWheel = 0; pendingPan = 0
                hasRemainder = false
            } else {
                val n = (largest + AXIS_LIMIT - 1) / AXIS_LIMIT
                cx = pendingX / n
                cy = pendingY / n
                cw = pendingWheel / n
                cp = pendingPan / n
                pendingX -= cx
                pendingY -= cy
                pendingWheel -= cw
                pendingPan -= cp
                hasRemainder = pendingX != 0 || pendingY != 0 || pendingWheel != 0 || pendingPan != 0
            }
            flushScheduled = hasRemainder
        }
        if (cx == 0 && cy == 0 && cw == 0 && cp == 0) return
        val sent = sendMotion(cx, cy, cw, cp)
        if (sent && hasRemainder) {
            handler.removeCallbacks(flushRunnable)
            handler.postDelayed(flushRunnable, motionIntervalMs)
        }
    }

    private fun sendMotion(dx: Int, dy: Int, wheel: Int, pan: Int): Boolean {
        if (!transport.isReady()) return false
        val start = SystemClock.uptimeMillis()
        val ok = try {
            val result = transport.send(HidConstants.REPORT_ID_MOUSE, HidReports.mouse(buttons, dx, dy, wheel, pan))
            if (!result) Log.v(TAG, "sendReport(${HidConstants.REPORT_ID_MOUSE}) rejected")
            result
        } catch (e: Exception) {
            Log.w(TAG, "sendReport(${HidConstants.REPORT_ID_MOUSE}) failed", e)
            false
        }
        val now = SystemClock.uptimeMillis()
        lastMouseSendAt = now
        if (ok) {
            if (now - start >= SLOW_SEND_THRESHOLD_MS) {
                motionIntervalMs = (motionIntervalMs + BACKOFF_STEP_MS).coerceAtMost(MAX_MOTION_INTERVAL_MS)
                cleanMotionSends = 0
            } else {
                cleanMotionSends++
                if (cleanMotionSends >= RECOVERY_CLEAN_SENDS) {
                    motionIntervalMs = (motionIntervalMs - 1L).coerceAtLeast(transport.motionIntervalMs)
                    cleanMotionSends = 0
                }
            }
            return true
        }
        motionIntervalMs = (motionIntervalMs + BACKOFF_STEP_MS).coerceAtMost(MAX_MOTION_INTERVAL_MS)
        cleanMotionSends = 0
        synchronized(lock) {
            pendingX = (pendingX + dx).coerceIn(-MAX_PENDING_REQUEUE, MAX_PENDING_REQUEUE)
            pendingY = (pendingY + dy).coerceIn(-MAX_PENDING_REQUEUE, MAX_PENDING_REQUEUE)
            pendingWheel = (pendingWheel + wheel).coerceIn(-MAX_PENDING_REQUEUE, MAX_PENDING_REQUEUE)
            pendingPan = (pendingPan + pan).coerceIn(-MAX_PENDING_REQUEUE, MAX_PENDING_REQUEUE)
            flushScheduled = true
        }
        handler.removeCallbacks(flushRunnable)
        handler.postDelayed(flushRunnable, motionIntervalMs)
        return false
    }

    private fun sendMouse(dx: Int = 0, dy: Int = 0, wheel: Int = 0, pan: Int = 0) {
        if (dx == 0 && dy == 0 && wheel == 0 && pan == 0) buttonsDirty = true
        send(HidConstants.REPORT_ID_MOUSE, HidReports.mouse(buttons, dx, dy, wheel, pan))
        lastMouseSendAt = SystemClock.uptimeMillis()
    }

    /** Buttons that stay down until changed again (physical buttons, drag lock, tap-drag). */
    fun setHeldButtons(mask: Int) = enqueueMouse(Op(0) {
        heldButtons = mask
        if (buttons != mask) {
            buttons = mask
            sendMouse()
        }
    })

    fun click(mask: Int, count: Int = 1) {
        val sequence = ArrayList<Op>(count * 2)
        repeat(count) { i ->
            sequence += Op(CLICK_HOLD_MS) {
                buttons = heldButtons or mask
                sendMouse()
            }
            sequence += Op(if (i < count - 1) MULTI_CLICK_GAP_MS else 0) {
                buttons = heldButtons
                sendMouse()
            }
        }
        enqueueMouse(*sequence.toTypedArray())
    }

    // ------------------------------------------------------------------
    // Keyboard
    // ------------------------------------------------------------------

    fun setStickyModifiers(mask: Int) = enqueue(Op(0) {
        if (stickyModifiers != mask) {
            stickyModifiers = mask
            sendKeyboard()
        }
    })

    fun keyDown(modifiers: Int, keyCode: Byte) = enqueue(Op(0) {
        heldKeys.remove(keyCode)
        heldKeys[keyCode] = modifiers
        sendKeyboard()
    })

    fun keyUp(keyCode: Byte) = enqueue(Op(0) {
        if (heldKeys.remove(keyCode) != null) sendKeyboard()
    })

    fun tapKey(modifiers: Int, keyCode: Byte) = enqueue(*tapOps(modifiers, keyCode))

    /** Types a sequence of key events in order, then invokes [onDone] on the hid-tx thread. */
    fun typeKeys(events: List<CharToHidMapper.HidKeyEvent>, onDone: (() -> Unit)? = null) {
        val sequence = ArrayList<Op>(events.size * 3 + 1)
        for (event in events) sequence += tapOps(event.modifier.toInt(), event.keyCode)
        sequence += Op(0) { onDone?.invoke() }
        enqueue(*sequence.toTypedArray())
    }

    private fun tapOps(modifiers: Int, keyCode: Byte): Array<Op> {
        val mods = modifiers and 0xFF
        val down = Op(KEY_HOLD_MS) {
            // Present the modifier on its own first; some TVs and macOS drop a modifier that
            // arrives in the same report as the key it modifies.
            if (mods != 0 && (currentModifiers() and mods) != mods) {
                keyboardDirty = true
                send(HidConstants.REPORT_ID_KEYBOARD, HidReports.keyboard(currentModifiers() or mods, heldKeys.keys))
            }
            heldKeys.remove(keyCode)
            heldKeys[keyCode] = mods
            sendKeyboard()
        }
        val up = Op(KEY_GAP_MS) {
            heldKeys.remove(keyCode)
            sendKeyboard()
        }
        return arrayOf(down, up)
    }

    private fun currentModifiers(): Int {
        var mods = stickyModifiers
        for (m in heldKeys.values) mods = mods or m
        return mods and 0xFF
    }

    private fun sendKeyboard() {
        keyboardDirty = true
        send(HidConstants.REPORT_ID_KEYBOARD, HidReports.keyboard(currentModifiers(), heldKeys.keys))
    }

    // ------------------------------------------------------------------
    // Consumer (media) keys
    // ------------------------------------------------------------------

    fun tapConsumer(usage: Int) = enqueue(
        Op(CONSUMER_HOLD_MS) {
            consumerDirty = true
            send(HidConstants.REPORT_ID_CONSUMER, HidReports.consumer(usage))
        },
        Op(0) { send(HidConstants.REPORT_ID_CONSUMER, HidReports.consumer(HidConsumerKeys.NONE)) }
    )

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    /**
     * Drops anything queued and puts every key and button up. Use on connect, disconnect and
     * when the app leaves the foreground so nothing can get stuck down on the host.
     */
    fun releaseAll() {
        synchronized(lock) {
            pendingX = 0; pendingY = 0; pendingWheel = 0; pendingPan = 0
            flushScheduled = false
        }
        handler.post {
            val removedBarriers = ops.count { it.isMouseBarrierEnd }
            ops.clear()
            synchronized(lock) {
                mouseBarrierCount = (mouseBarrierCount - removedBarriers).coerceAtLeast(0)
            }
            handler.removeCallbacks(flushRunnable)
            handler.removeCallbacks(drainRunnable)
            handler.removeCallbacks(syncRunnable)
            motionIntervalMs = transport.motionIntervalMs
            cleanMotionSends = 0
            keyboardDirty = false
            buttonsDirty = false
            consumerDirty = false
            draining = false
            heldButtons = 0
            buttons = 0
            stickyModifiers = 0
            heldKeys.clear()
            if (transport.isReady()) {
                send(HidConstants.REPORT_ID_MOUSE, HidReports.emptyReport(HidConstants.REPORT_ID_MOUSE))
                send(HidConstants.REPORT_ID_KEYBOARD, HidReports.emptyReport(HidConstants.REPORT_ID_KEYBOARD))
                send(HidConstants.REPORT_ID_CONSUMER, HidReports.emptyReport(HidConstants.REPORT_ID_CONSUMER))
            }
        }
    }

    fun shutdown() {
        handler.removeCallbacksAndMessages(null)
        thread?.quitSafely()
    }

    // ------------------------------------------------------------------

    private fun enqueue(vararg newOps: Op) {
        handler.post {
            ops.addAll(newOps)
            if (!draining) drain()
        }
    }

    private fun enqueueMouse(vararg newOps: Op) {
        val preMotion: MotionSnapshot?
        synchronized(lock) {
            if (pendingX != 0 || pendingY != 0 || pendingWheel != 0 || pendingPan != 0) {
                preMotion = MotionSnapshot(pendingX, pendingY, pendingWheel, pendingPan)
                pendingX = 0; pendingY = 0; pendingWheel = 0; pendingPan = 0
            } else {
                preMotion = null
            }
            flushScheduled = false
            mouseBarrierCount++
        }
        val wrapped = ArrayList<Op>(newOps.size + if (preMotion != null) 2 else 1)
        if (preMotion != null) {
            wrapped.add(Op(0) { flushSnapshot(preMotion) })
        }
        wrapped.addAll(newOps)
        wrapped.add(Op(0, isMouseBarrierEnd = true) { releaseMouseBarrier() })
        handler.post {
            ops.addAll(wrapped)
            if (!draining) drain()
        }
    }

    private fun drain() {
        draining = true
        while (ops.isNotEmpty()) {
            val op = ops.removeFirst()
            op.action()
            if (op.gapAfterMs > 0 && ops.isNotEmpty()) {
                handler.postDelayed(drainRunnable, op.gapAfterMs)
                return
            }
        }
        draining = false
        if (keyboardDirty || buttonsDirty || consumerDirty) {
            handler.removeCallbacks(syncRunnable)
            handler.postDelayed(syncRunnable, SYNC_DELAY_MS)
        }
    }

    /** Re-sends the settled state once the queue is idle; identical reports are harmless. */
    private fun syncState() {
        if (draining || ops.isNotEmpty()) return
        if (keyboardDirty) send(HidConstants.REPORT_ID_KEYBOARD, HidReports.keyboard(currentModifiers(), heldKeys.keys))
        if (buttonsDirty) send(HidConstants.REPORT_ID_MOUSE, HidReports.mouse(buttons, 0, 0))
        if (consumerDirty) send(HidConstants.REPORT_ID_CONSUMER, HidReports.consumer(HidConsumerKeys.NONE))
        keyboardDirty = false
        buttonsDirty = false
        consumerDirty = false
    }

    private fun send(reportId: Byte, data: ByteArray) {
        repeat(2) { attempt ->
            if (!transport.isReady()) return
            try {
                if (transport.send(reportId, data)) return
                Log.v(TAG, "sendReport($reportId) rejected (attempt ${attempt + 1})")
            } catch (e: Exception) {
                Log.w(TAG, "sendReport($reportId) failed", e)
            }
            SystemClock.sleep(SEND_RETRY_DELAY_MS)
        }
    }
}
