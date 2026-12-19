package com.yavin.parcelonmap.ui.blurlab

import org.junit.Assert.*
import org.junit.Test

class BlurLabConfigTest {
    @Test fun `preset registry is complete unique and compatible`() {
        val expected = (0..11).map { "A$it" } + (0..7).map { "B$it" } +
            (0..9).map { "C$it" } + (0..4).map { "D$it" }
        assertEquals(expected, BlurLabPresets.all.map { it.id })
        BlurLabPresets.all.forEach { preset ->
            assertNull("${preset.id} must be compatible", preset.config.limitation(preset.screen))
        }
    }

    @Test fun `baselines bypass acquisition and blur`() {
        listOf("A0", "A1", "B0", "B1", "B2", "C0", "C1", "C2", "D0").forEach { id ->
            val config = BlurLabPresets.all.first { it.id == id }.config
            assertEquals(Acquisition.None, config.acquisition)
            assertEquals(BlurAlgorithm.None, config.algorithm)
            assertFalse(config.offscreenControl)
        }
    }

    @Test fun `capture and scale presets never publish a frame`() {
        assertEquals(SnapshotStage.Capture, BlurLabPresets.find(LabScreen.Map, "C3").config.snapshotStage)
        assertEquals(SnapshotStage.Scale, BlurLabPresets.find(LabScreen.Map, "C4").config.snapshotStage)
        assertEquals(PanelLayout.None, BlurLabPresets.find(LabScreen.Map, "C4").config.panels)
    }

    @Test fun `invalid combinations explain their limitation`() {
        val list = BlurLabPresets.find(LabScreen.List, "B4").config
        assertNotNull(list.copy(acquisition = Acquisition.MapSnapshot).limitation(LabScreen.List))
        assertNotNull(list.copy(acquisition = Acquisition.None).limitation(LabScreen.List))
        assertNotNull(list.copy(downsample = 3).limitation(LabScreen.List))
        assertNotNull(list.copy(offscreenControl = true).limitation(LabScreen.List))
        assertNull(list.copy(algorithm = BlurAlgorithm.None, offscreenControl = true, samplingMarginDp = 72f).limitation(LabScreen.List))
        assertNotNull(BlurLabPresets.find(LabScreen.Image, "A9").config.copy(downsample = 4).limitation(LabScreen.Image))
    }

    @Test fun `downsampling rounds up preserves nonzero dimensions`() {
        assertEquals(120, downsampledSize(477, 4))
        assertEquals(128, downsampledSize(1024, 8))
        assertEquals(1, downsampledSize(1, 8))
        assertEquals(477, downsampledSize(477, 1))
    }

    @Test fun `motion depends on elapsed time not number of frames`() {
        val direct = labTransform(3.25, MotionMode.Combined, MotionSpeed.Normal)
        repeat(100) { labTransform(it / 60.0, MotionMode.Combined, MotionSpeed.Normal) }
        assertEquals(direct, labTransform(3.25, MotionMode.Combined, MotionSpeed.Normal))
        assertEquals(labTransform(2.0, MotionMode.Horizontal, MotionSpeed.Normal), labTransform(1.0, MotionMode.Horizontal, MotionSpeed.Fast))
        assertEquals(LabTransform(), labTransform(500.0, MotionMode.Idle, MotionSpeed.Fast))
    }
}
