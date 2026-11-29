package com.focalpeek

import com.focalpeek.math.CameraPick
import com.focalpeek.math.CropRegion
import com.focalpeek.math.PhoneCameraSpec
import com.focalpeek.math.SimulationMath
import com.focalpeek.math.TargetView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the field-of-view and cropping math.
 */
class SimulationMathTest {

    // --- raw angle-of-view formula -------------------------------------

    @Test
    fun `400 mm on full frame gives about 5p2 degrees horizontal FOV`() {
        val fov = SimulationMath.horizontalFovDeg(36.0, 400.0)
        // 2 * atan(18 / 400) = 5.143 degrees; the spec rounds this to ~5.2.
        assertEquals(5.143, fov, 0.05)
        assertTrue("spec says about 5.2", Math.abs(fov - 5.2) < 0.1)
    }

    @Test
    fun `24 mm on full frame gives about 73p74 degrees horizontal FOV`() {
        assertEquals(73.740, SimulationMath.horizontalFovDeg(36.0, 24.0), 0.05)
    }

    @Test
    fun `50 mm on full frame gives about 39p60 degrees horizontal FOV`() {
        assertEquals(39.598, SimulationMath.horizontalFovDeg(36.0, 50.0), 0.05)
    }

    @Test
    fun `200 mm on full frame gives about 10p30 degrees horizontal FOV`() {
        assertEquals(10.305, SimulationMath.horizontalFovDeg(36.0, 200.0), 0.05)
    }

    @Test
    fun `vertical FOV uses the sensor height`() {
        // 2 * atan(12 / 400) = 3.437 degrees
        assertEquals(3.437, SimulationMath.verticalFovDeg(24.0, 400.0), 0.05)
    }

    @Test
    fun `diagonal FOV uses the sensor diagonal`() {
        // 2 * atan(43.2665 / (2 * 400)) = 6.191 degrees
        assertEquals(6.191, SimulationMath.diagonalFovDeg(36.0, 24.0, 400.0), 0.05)
    }

    // --- crop factors ----------------------------------------------------

    @Test
    fun `full frame crop factor is 1`() {
        assertEquals(1.0, SimulationMath.cropFactor(36.0, 24.0), 0.001)
    }

    @Test
    fun `Sony APS-C crop factor is about 1p5`() {
        assertEquals(1.5, SimulationMath.cropFactor(23.5, 15.6), 0.05)
    }

    @Test
    fun `Micro Four Thirds crop factor is about 2p0`() {
        assertEquals(2.0, SimulationMath.cropFactor(17.3, 13.0), 0.05)
    }

    // --- target views ----------------------------------------------------

    @Test
    fun `400 mm on full frame target view`() {
        val target = SimulationMath.targetView(400.0, 1.0, 36.0, 24.0)
        assertEquals(400.0, target.equivalentFocalMm, 0.001)
        assertEquals(5.143, target.horizontalFovDeg, 0.05)
        assertEquals(3.437, target.verticalFovDeg, 0.05)
        assertEquals(6.191, target.diagonalFovDeg, 0.05)
    }

    @Test
    fun `400 mm on APS-C becomes 613p6 mm equivalent`() {
        // crop factor of 23.5 x 15.6 is 1.5339
        val target = SimulationMath.targetView(400.0, 1.0, 23.5, 15.6)
        assertEquals(613.57, target.equivalentFocalMm, 1.0)
        assertEquals(3.361, target.horizontalFovDeg, 0.05)
    }

    @Test
    fun `teleconverter multiplies the equivalent focal length`() {
        val withTc = SimulationMath.targetView(200.0, 2.0, 36.0, 24.0)
        assertEquals(400.0, withTc.equivalentFocalMm, 0.001)
        // Same FOV as 400 mm without teleconverter.
        val without = SimulationMath.targetView(400.0, 1.0, 36.0, 24.0)
        assertEquals(without.horizontalFovDeg, withTc.horizontalFovDeg, 0.001)
    }

    // --- digital zoom ratio ----------------------------------------------

    @Test
    fun `zoom ratio is tan of half angles`() {
        // Phone at 73.74 degrees (24 mm) down to 36.87 degrees is exactly 2.25x
        // because tan(36.87/2) / tan(73.74/2) = 0.75 / (1/3) = 2.25.
        assertEquals(2.25, SimulationMath.digitalZoomRatio(73.7398, 36.8699), 0.01)
    }

    @Test
    fun `zoom ratio for a telephoto target`() {
        // 50 degrees phone -> 25 degrees target
        assertEquals(2.1034, SimulationMath.digitalZoomRatio(50.0, 25.0), 0.005)
    }

    // --- camera selection --------------------------------------------------

    private fun specs() = listOf(
        PhoneCameraSpec("ultrawide", 100.0, 10.0),
        PhoneCameraSpec("wide", 73.74, 10.0),
        PhoneCameraSpec("tele", 25.7, 10.0),
    )

    @Test
    fun `picks the narrowest camera still wider than the target`() {
        val target = TargetView(50.0, 30.0, 20.0, 36.0)
        val pick = SimulationMath.selectPhoneCamera(specs(), target)
        assertNotNull(pick)
        assertEquals("wide", pick!!.cameraId)
        // tan(36.87) / tan(15) = 0.75 / 0.26795
        assertEquals(2.7991, pick.digitalZoom, 0.01)
        assertTrue(!pick.zoomClamped)
        assertTrue(!pick.targetTooWide)
    }

    @Test
    fun `target wider than every camera falls back to the widest`() {
        val target = TargetView(14.0, 110.0, 74.0, 132.0)
        val pick = SimulationMath.selectPhoneCamera(specs(), target)
        assertNotNull(pick)
        assertEquals("ultrawide", pick!!.cameraId)
        assertEquals(1.0, pick.digitalZoom, 0.0001)
        assertTrue(pick.targetTooWide)
    }

    @Test
    fun `zoom is clamped to the camera maximum`() {
        val cams = listOf(PhoneCameraSpec("tele", 25.7, 4.0))
        val target = TargetView(750.0, 3.0, 2.0, 3.7)
        val pick = SimulationMath.selectPhoneCamera(cams, target)
        assertNotNull(pick)
        assertEquals(4.0, pick!!.digitalZoom, 0.0001)
        assertTrue(pick.zoomClamped)
        assertTrue(!pick.targetTooWide)
    }

    @Test
    fun `empty camera list yields no pick`() {
        val target = TargetView(50.0, 30.0, 20.0, 36.0)
        assertNull(SimulationMath.selectPhoneCamera(emptyList(), target))
    }

    @Test
    fun `extremely narrow target still picks the tele camera with large zoom`() {
        // 1 degree target: the 25.7 degree tele is still the pick, with big zoom.
        val target = TargetView(1988.0, 1.0, 0.67, 1.2)
        val pick = SimulationMath.selectPhoneCamera(specs(), target)
        assertNotNull(pick)
        assertEquals("tele", pick!!.cameraId)
        assertTrue(pick.digitalZoom > 5.0)
    }

    // --- SCALER_CROP_REGION fallback ---------------------------------------

    @Test
    fun `crop region for 2x zoom on a 4000x3000 sensor`() {
        val region = CropRegion.centered(4000, 3000, 2.0)
        assertEquals(1000, region.left)
        assertEquals(750, region.top)
        assertEquals(3000, region.right)
        assertEquals(2250, region.bottom)
    }

    @Test
    fun `crop region for 3x zoom on a 4032x3024 sensor`() {
        val region = CropRegion.centered(4032, 3024, 3.0)
        assertEquals(1344, region.left)
        assertEquals(1008, region.top)
        assertEquals(2688, region.right)
        assertEquals(2016, region.bottom)
    }

    @Test
    fun `crop region zoom below 1 is treated as 1`() {
        val region = CropRegion.centered(4000, 3000, 0.5)
        assertEquals(0, region.left)
        assertEquals(0, region.top)
        assertEquals(4000, region.width)
        assertEquals(3000, region.height)
    }

    // --- photo calibration ---------------------------------------------

    // Synthetic camera: 1500 x 2000 px portrait photo, focal length 1200 px.
    // A 0.5 m segment at 2 m projects to 0.25 * 1200 = 300 px.
    private val trueLongFovDeg = Math.toDegrees(2.0 * kotlin.math.atan(1000.0 / 1200.0))

    @Test
    fun photoCalibration_recoversFovFromCenteredSegment() {
        val r = SimulationMath.calibrateFromPhoto(
            reportedLongFovDeg = 70.0,
            imageWidthPx = 1500.0, imageHeightPx = 2000.0,
            x1 = 600.0, y1 = 1000.0, x2 = 900.0, y2 = 1000.0,
            realLengthM = 0.5, distanceM = 2.0,
        )
        assertNotNull(r)
        assertEquals(trueLongFovDeg, r!!.realLongFovDeg, 1e-9)
        assertEquals(trueLongFovDeg / 70.0, r.correctionFactor, 1e-9)
        assertEquals(43.266615305567875 * 1200.0 / 2500.0, r.equivalentFocalMm, 1e-9)
    }

    @Test
    fun photoCalibration_isIndependentOfPositionAndDirection() {
        // Same 300 px length, off-center and diagonal (180 x 240 px).
        val r = SimulationMath.calibrateFromPhoto(
            reportedLongFovDeg = 70.0,
            imageWidthPx = 1500.0, imageHeightPx = 2000.0,
            x1 = 100.0, y1 = 1600.0, x2 = 280.0, y2 = 1840.0,
            realLengthM = 0.5, distanceM = 2.0,
        )
        assertEquals(trueLongFovDeg, r!!.realLongFovDeg, 1e-9)
    }

    @Test
    fun photoCalibration_usesLongSideInLandscapeToo() {
        val r = SimulationMath.calibrateFromPhoto(
            reportedLongFovDeg = 70.0,
            imageWidthPx = 2000.0, imageHeightPx = 1500.0,
            x1 = 0.0, y1 = 0.0, x2 = 0.0, y2 = 300.0,
            realLengthM = 0.5, distanceM = 2.0,
        )
        assertEquals(trueLongFovDeg, r!!.realLongFovDeg, 1e-9)
    }

    @Test
    fun photoCalibration_rejectsInvalidInput() {
        fun run(len: Double, dist: Double, x2: Double) = SimulationMath.calibrateFromPhoto(
            70.0, 1500.0, 2000.0, 0.0, 0.0, x2, 0.0, len, dist,
        )
        assertNull(run(0.0, 2.0, 300.0))
        assertNull(run(0.5, 0.0, 300.0))
        assertNull(run(0.5, 2.0, 5.0)) // segment too short
    }
}
