package com.example.input

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Air mouse: converts 3D gyroscope angular velocity (rad/s) into HID mouse counts, so the phone
 * can be waved like a laser pointer regardless of tilt, wrist roll, or landscape rotation.
 *
 * - **Gravity-aligned projection**: projects angular velocity onto the world-up gravity vector
 *   for horizontal cursor motion (yaw) and onto the horizontal screen-right axis for vertical
 *   motion (pitch), handling near-vertical gimbal orientations cleanly.
 * - **Adaptive zero-rate bias tracking**: slowly tracks stationary gyro offset to cancel thermal
 *   drift without absorbing slow intentional sweeps.
 * - **One-Euro adaptive smoothing**: damps 5–12 Hz hand tremor at low speeds while keeping fast
 *   sweeps crisp and low-latency.
 * - **2D radial dead zone**: shapes motion on the combined vector magnitude so slow diagonals
 *   never snap to an axis.
 * - **Tap-to-click recoil suppression**: briefly freezes output after touch or button clicks so
 *   tapping doesn't jolt the cursor off small targets.
 * - **Sub-count residuals**: like [PointerAccelerator], fractions carry over so slow sweeps are exact.
 */
class GyroPointer {

    /** Linear multiplier. 1.0 is the default feel. */
    @Volatile
    var sensitivity: Float = 1f

    private var residualX = 0f
    private var residualY = 0f
    private var lastTimestampNs = -1L
    private var recoilUntilNs = -1L

    // Adaptive zero-rate bias state (sensor frame, rad/s)
    private var biasX = 0f
    private var biasY = 0f
    private var biasZ = 0f
    private var refX = 0f
    private var refY = 0f
    private var refZ = 0f
    private var stationaryAccumS = 0f

    // 2D One-Euro filter state (projected world frame, rad/s)
    private var filterInitialized = false
    private var prevYaw = 0f
    private var prevPitch = 0f
    private var prevDYaw = 0f
    private var prevDPitch = 0f

    @Synchronized
    fun reset() {
        residualX = 0f
        residualY = 0f
        lastTimestampNs = -1L
        recoilUntilNs = -1L
        biasX = 0f
        biasY = 0f
        biasZ = 0f
        refX = 0f
        refY = 0f
        refZ = 0f
        stationaryAccumS = 0f
        filterInitialized = false
        prevYaw = 0f
        prevPitch = 0f
        prevDYaw = 0f
        prevDPitch = 0f
    }

    /** Suppresses cursor output briefly after a tap or button press to prevent click recoil. */
    @Synchronized
    fun notifyClickImpulse(nowNs: Long) {
        val start = if (lastTimestampNs >= 0L && abs(nowNs - lastTimestampNs) > MAX_CLOCK_SKEW_NS) {
            lastTimestampNs
        } else {
            nowNs
        }
        val until = start + RECOIL_SUPPRESS_NS
        if (until > recoilUntilNs) {
            recoilUntilNs = until
        }
    }

    /**
     * Converts a 3D gyroscope sample `(gx, gy, gz)` (rad/s) together with the gravity vector
     * `(gravX, gravY, gravZ)` (m/s², pointing world-up as reported by `Sensor.TYPE_GRAVITY`) and
     * current [displayRotation] (`ROTATION_0/90/180/270`) into relative HID mouse counts.
     */
    @Synchronized
    fun process(
        gx: Float,
        gy: Float,
        gz: Float,
        gravX: Float,
        gravY: Float,
        gravZ: Float,
        timestampNs: Long,
        displayRotation: Int = ROTATION_0
    ): PointerAccelerator.Output {
        val last = lastTimestampNs
        lastTimestampNs = timestampNs
        if (last < 0L) return ZERO

        val rawDtNs = timestampNs - last
        if (rawDtNs <= 0L) return ZERO

        val rawDtS = rawDtNs / 1e9f
        val dt = rawDtS.coerceIn(0f, MAX_DT_S)
        if (dt == 0f) return ZERO

        if (recoilUntilNs > 0L && timestampNs < recoilUntilNs) {
            stationaryAccumS = 0f
            filterInitialized = false
            residualX = 0f
            residualY = 0f
            return ZERO
        }

        // 1. Adaptive zero-rate bias tracking in the 3D sensor frame
        val rawMag = sqrt(gx * gx + gy * gy + gz * gz)
        if (stationaryAccumS == 0f) {
            refX = gx
            refY = gy
            refZ = gz
        }
        val devX = gx - refX
        val devY = gy - refY
        val devZ = gz - refZ
        val dev = sqrt(devX * devX + devY * devY + devZ * devZ)
        if (rawMag < BIAS_MAX_RAW_RAD_S && dev < BIAS_MAX_DEV_RAD_S) {
            stationaryAccumS += dt
            val aRef = dt / (BIAS_REF_TAU_S + dt)
            refX += aRef * devX
            refY += aRef * devY
            refZ += aRef * devZ
            if (stationaryAccumS >= BIAS_SETTLE_S) {
                val aBias = dt / (BIAS_EMA_TAU_S + dt)
                biasX += aBias * (gx - biasX)
                biasY += aBias * (gy - biasY)
                biasZ += aBias * (gz - biasZ)
            }
        } else {
            stationaryAccumS = 0f
            refX = gx
            refY = gy
            refZ = gz
        }

        val cx = gx - biasX
        val cy = gy - biasY
        val cz = gz - biasZ

        // 2. Gravity-aligned 3D frame projection
        val gMag = sqrt(gravX * gravX + gravY * gravY + gravZ * gravZ)
        val uX: Float
        val uY: Float
        val uZ: Float
        if (gMag >= MIN_GRAVITY_MAG) {
            uX = gravX / gMag
            uY = gravY / gMag
            uZ = gravZ / gMag
        } else {
            uX = 0f
            uY = 0f
            uZ = 1f
        }

        val srX: Float
        val srY: Float
        val srZ: Float
        when (displayRotation) {
            ROTATION_90 -> {
                srX = 0f; srY = -1f; srZ = 0f
            }
            ROTATION_180 -> {
                srX = -1f; srY = 0f; srZ = 0f
            }
            ROTATION_270 -> {
                srX = 0f; srY = 1f; srZ = 0f
            }
            else -> {
                srX = 1f; srY = 0f; srZ = 0f
            }
        }

        // Project screen-right onto the horizontal plane perpendicular to world-up u.
        val dotRU = srX * uX + srY * uY + srZ * uZ
        var rX = srX - dotRU * uX
        var rY = srY - dotRU * uY
        var rZ = srZ - dotRU * uZ
        val rMag = sqrt(rX * rX + rY * rY + rZ * rZ)
        if (rMag >= GIMBAL_RIGHT_MIN) {
            rX /= rMag
            rY /= rMag
            rZ /= rMag
        } else {
            // Near-vertical gimbal fallback: u x (0, 0, 1) = (uY, -uX, 0)
            val fbMag = hypot(uY, -uX)
            if (fbMag >= 1e-4f) {
                rX = uY / fbMag
                rY = -uX / fbMag
                rZ = 0f
            } else {
                rX = 1f
                rY = 0f
                rZ = 0f
            }
        }

        val yawWorld = cx * uX + cy * uY + cz * uZ
        val pitchWorld = cx * rX + cy * rY + cz * rZ

        // 3. 2D One-Euro adaptive smoothing filter (shared derivative magnitude keeps diagonals straight)
        if (!filterInitialized || rawDtS > FILTER_RESET_GAP_S) {
            prevYaw = yawWorld
            prevPitch = pitchWorld
            prevDYaw = 0f
            prevDPitch = 0f
            filterInitialized = true
        } else {
            val dYaw = (yawWorld - prevYaw) / dt
            val dPitch = (pitchWorld - prevPitch) / dt
            val aD = smoothingAlpha(ONE_EURO_D_CUTOFF_HZ, dt)
            prevDYaw += aD * (dYaw - prevDYaw)
            prevDPitch += aD * (dPitch - prevDPitch)
            val cutoff = ONE_EURO_MIN_CUTOFF_HZ + ONE_EURO_BETA * hypot(prevDYaw, prevDPitch)
            val a = smoothingAlpha(cutoff, dt)
            prevYaw += a * (yawWorld - prevYaw)
            prevPitch += a * (pitchWorld - prevPitch)
        }

        // 4. 2D radial dead zone + acceleration boost
        val mag = hypot(prevYaw, prevPitch)
        if (mag <= DEAD_ZONE_RAD_S) return ZERO

        val effectiveMag = mag - DEAD_ZONE_RAD_S
        val boost = 1f + BOOST * (effectiveMag / BOOST_FULL_RAD_S).coerceAtMost(1f)
        val gain = (effectiveMag / mag) * boost
        val scale = COUNTS_PER_RAD * sensitivity * dt

        // Counter-clockwise yaw swings the top edge left; tilting the top up is positive pitch.
        residualX += -(prevYaw * gain) * scale
        residualY += -(prevPitch * gain) * scale
        val outX = residualX.toInt()
        val outY = residualY.toInt()
        residualX -= outX
        residualY -= outY
        return if (outX == 0 && outY == 0) ZERO else PointerAccelerator.Output(outX, outY)
    }

    private fun smoothingAlpha(cutoffHz: Float, dtS: Float): Float {
        val rc = 1f / (2f * PI.toFloat() * cutoffHz)
        return dtS / (rc + dtS)
    }

    companion object {
        const val ROTATION_0 = 0
        const val ROTATION_90 = 1
        const val ROTATION_180 = 2
        const val ROTATION_270 = 3

        const val DEAD_ZONE_RAD_S = 0.035f
        const val COUNTS_PER_RAD = 900f
        const val BOOST = 0.8f
        const val BOOST_FULL_RAD_S = 4f

        /** Longer gaps (sensor paused, app resumed) must not turn into one giant jump. */
        const val MAX_DT_S = 0.05f

        /** Duration of gyro suppression after a tap or mouse button click. */
        const val RECOIL_SUPPRESS_NS = 100_000_000L
        private const val MAX_CLOCK_SKEW_NS = 1_000_000_000L

        // Adaptive zero-rate bias tracker thresholds (kept below slow intentional sweeps)
        const val BIAS_MAX_RAW_RAD_S = 0.075f
        const val BIAS_MAX_DEV_RAD_S = 0.015f
        const val BIAS_SETTLE_S = 0.5f
        const val BIAS_EMA_TAU_S = 1.5f
        private const val BIAS_REF_TAU_S = 0.25f

        // Gravity projection thresholds
        private const val MIN_GRAVITY_MAG = 0.5f
        private const val GIMBAL_RIGHT_MIN = 0.15f

        // One-Euro filter tuning
        const val ONE_EURO_MIN_CUTOFF_HZ = 2.2f
        const val ONE_EURO_BETA = 0.8f
        const val ONE_EURO_D_CUTOFF_HZ = 1.0f
        private const val FILTER_RESET_GAP_S = 0.25f

        private val ZERO = PointerAccelerator.Output(0, 0)
    }
}
