package com.example

import com.example.input.GyroPointer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class GyroPointerTest {

    private val stepNs = 5_000_000L // 200 Hz
    private val g = 9.81f

    private fun sweep(
        pointer: GyroPointer = GyroPointer(),
        gx: Float = 0f,
        gy: Float = 0f,
        gz: Float = 0f,
        gravX: Float = 0f,
        gravY: Float = 0f,
        gravZ: Float = g,
        displayRotation: Int = GyroPointer.ROTATION_0,
        events: Int = 100
    ): Pair<Int, Int> {
        var x = 0
        var y = 0
        var t = 1_000_000_000L
        pointer.process(0f, 0f, 0f, gravX, gravY, gravZ, t, displayRotation) // prime clock
        repeat(events) {
            t += stepNs
            val out = pointer.process(gx, gy, gz, gravX, gravY, gravZ, t, displayRotation)
            x += out.dx
            y += out.dy
        }
        return x to y
    }

    @Test
    fun `resting hand inside the dead zone does not move the cursor`() {
        val (x, y) = sweep(gx = 0.02f, gy = 0f, gz = -0.02f, events = 400)
        assertEquals(0, x)
        assertEquals(0, y)
    }

    @Test
    fun `flat portrait turning left moves left and tilting up moves up`() {
        val (yx, yy) = sweep(gz = 0.8f, events = 100)
        assertTrue("yx=$yx", yx < 0)
        assertEquals("yy=$yy", 0, yy)

        val (px, py) = sweep(gx = 0.8f, events = 100)
        assertEquals("px=$px", 0, px)
        assertTrue("py=$py", py < 0)
    }

    @Test
    fun `slow sweeps accumulate sub-count motion`() {
        // 0.1 rad/s for 2 s: (0.1 - 0.035) * 900 * 2 = 117 counts (minus slight filter ramp-up).
        val (x, y) = sweep(gz = -0.1f, events = 400)
        assertTrue("x=$x", x in 105..125)
        assertEquals("y=$y", 0, y)
    }

    @Test
    fun `sensitivity scales motion linearly`() {
        val (slow, _) = sweep(GyroPointer().apply { sensitivity = 1f }, gz = -1f, events = 100)
        val (fast, _) = sweep(GyroPointer().apply { sensitivity = 2f }, gz = -1f, events = 100)
        assertEquals(slow * 2.0, fast.toDouble(), 3.0)
    }

    @Test
    fun `45-degree tilted portrait keeps yaw horizontal and matches flat speed`() {
        val angle = (45.0 * PI / 180.0)
        val sinA = sin(angle).toFloat()
        val cosA = cos(angle).toFloat()
        val w = 0.8f

        val (flatX, _) = sweep(gz = w, events = 120)
        val (tiltYawX, tiltYawY) = sweep(
            gx = 0f,
            gy = w * sinA,
            gz = w * cosA,
            gravX = 0f,
            gravY = g * sinA,
            gravZ = g * cosA,
            events = 120
        )
        assertEquals("tiltYawY=$tiltYawY", 0, tiltYawY)
        assertEquals(flatX.toDouble(), tiltYawX.toDouble(), 2.0)

        val (tiltPitchX, tiltPitchY) = sweep(
            gx = w,
            gy = 0f,
            gz = 0f,
            gravX = 0f,
            gravY = g * sinA,
            gravZ = g * cosA,
            events = 120
        )
        assertEquals("tiltPitchX=$tiltPitchX", 0, tiltPitchX)
        assertTrue("tiltPitchY=$tiltPitchY", tiltPitchY < 0)
    }

    @Test
    fun `90-degree upright portrait keeps world yaw horizontal and pitch vertical`() {
        val w = 0.8f
        val (yawX, yawY) = sweep(gy = w, gravX = 0f, gravY = g, gravZ = 0f, events = 100)
        assertTrue("yawX=$yawX", yawX < 0)
        assertEquals("yawY=$yawY", 0, yawY)

        val (pitchX, pitchY) = sweep(gx = w, gravX = 0f, gravY = g, gravZ = 0f, events = 100)
        assertEquals("pitchX=$pitchX", 0, pitchX)
        assertTrue("pitchY=$pitchY", pitchY < 0)
    }

    @Test
    fun `wrist-rolled phone keeps world yaw horizontal and pitch vertical`() {
        val roll = (30.0 * PI / 180.0)
        val sinR = sin(roll).toFloat()
        val cosR = cos(roll).toFloat()
        val w = 0.8f

        val gravX = -g * sinR
        val gravZ = g * cosR

        val (yawX, yawY) = sweep(
            gx = -w * sinR,
            gy = 0f,
            gz = w * cosR,
            gravX = gravX,
            gravY = 0f,
            gravZ = gravZ,
            events = 100
        )
        assertTrue("yawX=$yawX", yawX < 0)
        assertEquals("yawY=$yawY", 0, yawY)

        val (pitchX, pitchY) = sweep(
            gx = w * cosR,
            gy = 0f,
            gz = w * sinR,
            gravX = gravX,
            gravY = 0f,
            gravZ = gravZ,
            events = 100
        )
        assertEquals("pitchX=$pitchX", 0, pitchX)
        assertTrue("pitchY=$pitchY", pitchY < 0)
    }

    @Test
    fun `landscape ROTATION_90 and ROTATION_270 keep axes aligned`() {
        val angle = (45.0 * PI / 180.0)
        val sinA = sin(angle).toFloat()
        val cosA = cos(angle).toFloat()
        val w = 0.8f

        // ROTATION_90 tilted 45° back
        val (r90YawX, r90YawY) = sweep(
            gx = -w * sinA,
            gy = 0f,
            gz = w * cosA,
            gravX = -g * sinA,
            gravY = 0f,
            gravZ = g * cosA,
            displayRotation = GyroPointer.ROTATION_90,
            events = 100
        )
        assertTrue("r90YawX=$r90YawX", r90YawX < 0)
        assertEquals("r90YawY=$r90YawY", 0, r90YawY)

        val (r90PitchX, r90PitchY) = sweep(
            gx = 0f,
            gy = -w,
            gz = 0f,
            gravX = -g * sinA,
            gravY = 0f,
            gravZ = g * cosA,
            displayRotation = GyroPointer.ROTATION_90,
            events = 100
        )
        assertEquals("r90PitchX=$r90PitchX", 0, r90PitchX)
        assertTrue("r90PitchY=$r90PitchY", r90PitchY < 0)

        // ROTATION_270 tilted 45° back
        val (r270YawX, r270YawY) = sweep(
            gx = w * sinA,
            gy = 0f,
            gz = w * cosA,
            gravX = g * sinA,
            gravY = 0f,
            gravZ = g * cosA,
            displayRotation = GyroPointer.ROTATION_270,
            events = 100
        )
        assertTrue("r270YawX=$r270YawX", r270YawX < 0)
        assertEquals("r270YawY=$r270YawY", 0, r270YawY)

        val (r270PitchX, r270PitchY) = sweep(
            gx = 0f,
            gy = w,
            gz = 0f,
            gravX = g * sinA,
            gravY = 0f,
            gravZ = g * cosA,
            displayRotation = GyroPointer.ROTATION_270,
            events = 100
        )
        assertEquals("r270PitchX=$r270PitchX", 0, r270PitchX)
        assertTrue("r270PitchY=$r270PitchY", r270PitchY < 0)

        // ROTATION_90 flat
        val (flat90X, flat90Y) = sweep(
            gx = 0f,
            gy = -w,
            gz = 0f,
            gravX = 0f,
            gravY = 0f,
            gravZ = g,
            displayRotation = GyroPointer.ROTATION_90,
            events = 100
        )
        assertEquals("flat90X=$flat90X", 0, flat90X)
        assertTrue("flat90Y=$flat90Y", flat90Y < 0)
    }

    @Test
    fun `near-vertical gimbal edge case produces finite orthogonal output`() {
        val (yawX, yawY) = sweep(
            gx = 0.8f,
            gravX = g,
            gravY = 0f,
            gravZ = 0f,
            displayRotation = GyroPointer.ROTATION_0,
            events = 100
        )
        assertTrue("yawX=$yawX", yawX < 0)
        assertEquals("yawY=$yawY", 0, yawY)

        val (pitchX, pitchY) = sweep(
            gy = -0.8f,
            gravX = g,
            gravY = 0f,
            gravZ = 0f,
            displayRotation = GyroPointer.ROTATION_0,
            events = 100
        )
        assertEquals("pitchX=$pitchX", 0, pitchX)
        assertTrue("pitchY=$pitchY", pitchY < 0)
    }

    @Test
    fun `radial dead zone preserves diagonal direction without axial snapping`() {
        // |pitch| (0.025) is below DEAD_ZONE_RAD_S (0.035), yet hypot (0.0604) is above it.
        val (x, y) = sweep(gx = -0.025f, gy = 0f, gz = -0.055f, events = 400)
        assertTrue("x=$x", x > 0)
        assertTrue("y=$y", y > 0)
        val expectedRatio = 0.025 / 0.055
        val actualRatio = y.toDouble() / x.toDouble()
        assertEquals("ratio=$actualRatio expected=$expectedRatio", expectedRatio, actualRatio, 0.08)
    }

    @Test
    fun `one-euro filter damps 10Hz hand tremor`() {
        val pointer = GyroPointer()
        var t = 1_000_000_000L
        pointer.process(0f, 0f, 0f, 0f, 0f, g, t)
        var absSum = 0
        var unsmoothedFloat = 0f
        val amp = 0.15f
        val freqHz = 10.0
        val dt = stepNs / 1e9f
        repeat(400) { i ->
            t += stepNs
            val sample = (amp * sin(2.0 * PI * freqHz * i * dt)).toFloat()
            val out = pointer.process(0f, 0f, sample, 0f, 0f, g, t)
            absSum += abs(out.dx)
            val excess = (abs(sample) - GyroPointer.DEAD_ZONE_RAD_S).coerceAtLeast(0f)
            unsmoothedFloat += excess * GyroPointer.COUNTS_PER_RAD * dt
        }
        val unsmoothedAbsSum = unsmoothedFloat.toInt()
        assertTrue("expected non-zero unsmoothed tremor, got $unsmoothedAbsSum", unsmoothedAbsSum > 50)
        assertTrue("filtered=$absSum unsmoothed=$unsmoothedAbsSum", absSum < unsmoothedAbsSum / 2)
    }

    @Test
    fun `tap recoil suppression freezes cursor spikes right after a click impulse`() {
        val pointer = GyroPointer()
        var t = 1_000_000_000L
        pointer.process(0f, 0f, 0f, 0f, 0f, g, t)
        pointer.notifyClickImpulse(t)

        // 18 events * 5 ms = 90 ms (inside 100 ms suppression window)
        repeat(18) {
            t += stepNs
            val out = pointer.process(3f, 0f, -3f, 0f, 0f, g, t)
            assertEquals("Expected suppressed dx during recoil at t=$t", 0, out.dx)
            assertEquals("Expected suppressed dy during recoil at t=$t", 0, out.dy)
        }

        // Advance past the 100 ms window and verify normal tracking resumes.
        var resumedX = 0
        repeat(40) {
            t += stepNs
            resumedX += pointer.process(0f, 0f, -0.8f, 0f, 0f, g, t).dx
        }
        assertTrue("resumedX=$resumedX", resumedX > 0)
    }

    @Test
    fun `adaptive zero-rate bias tracking cancels stationary thermal drift`() {
        val pointer = GyroPointer()
        var t = 1_000_000_000L
        val drift = 0.05f // above dead zone (0.035), below bias threshold (0.075)
        pointer.process(0f, 0f, drift, 0f, 0f, g, t)

        // Let the bias tracker settle and adapt over 4 s (800 events at 200 Hz).
        repeat(800) {
            t += stepNs
            pointer.process(0f, 0f, drift, 0f, 0f, g, t)
        }

        // Over the next 1 s, cursor creep should be completely eliminated.
        var creepX = 0
        var creepY = 0
        repeat(200) {
            t += stepNs
            val out = pointer.process(0f, 0f, drift, 0f, 0f, g, t)
            creepX += out.dx
            creepY += out.dy
        }
        assertEquals("creepX=$creepX", 0, creepX)
        assertEquals("creepY=$creepY", 0, creepY)
    }

    @Test
    fun `a long sensor gap does not cause a jump`() {
        val pointer = GyroPointer()
        pointer.process(0f, 0f, 0f, 0f, 0f, g, 0L)
        val out = pointer.process(0f, 0f, -2f, 0f, 0f, g, 3_000_000_000L) // 3 s later
        assertTrue("dx=${out.dx}", out.dx < 200)
    }
}
