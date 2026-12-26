package com.yavin.parcelonmap.ui.parcel.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteCameraZoomTest {
    @Test
    fun `nearby stops use street-level framing instead of the old city-wide zoom`() {
        assertEquals(17f, calculateRouteCameraZoom(100.0))
        assertEquals(16f, calculateRouteCameraZoom(500.0))
        assertEquals(15f, calculateRouteCameraZoom(1000.0))
        assertEquals(14f, calculateRouteCameraZoom(2500.0))
        assertEquals(13f, calculateRouteCameraZoom(5000.0))
    }

    @Test
    fun `street-level range boundaries switch to the next wider view`() {
        listOf(
            250.0 to 16f,
            750.0 to 15f,
            1500.0 to 14f,
            3000.0 to 13f,
            7500.0 to 12f
        ).forEach { (distance, expected) ->
            assertEquals(expected + 1f, calculateRouteCameraZoom(distance - 1.0))
            assertEquals(expected, calculateRouteCameraZoom(distance))
        }
    }

    @Test
    fun `longer routes preserve existing regional framing`() {
        listOf(
            20_000.0 to 12f,
            50_000.0 to 10f,
            100_000.0 to 7f,
            200_000.0 to 6.5f,
            500_000.0 to 5f,
            1_000_000.0 to 4.5f,
            2_000_000.0 to 4f,
            4_000_000.0 to 2f
        ).forEach { (distance, expected) ->
            assertEquals(expected, calculateRouteCameraZoom(distance))
        }
    }

    @Test
    fun `zoom stays bounded and never increases as stops get farther apart`() {
        val distances = listOf(
            0.0, 100.0, 249.0, 250.0, 749.0, 750.0, 1499.0, 1500.0,
            2999.0, 3000.0, 7499.0, 7500.0, 24_999.0, 25_000.0,
            74_999.0, 75_000.0, 149_999.0, 150_000.0, 299_999.0, 300_000.0,
            699_999.0, 700_000.0, 1_499_999.0, 1_500_000.0,
            2_999_999.0, 3_000_000.0, 6_000_000.0, 20_000_000.0
        )
        val zooms = distances.map(::calculateRouteCameraZoom)
        assertTrue(zooms.all { it in 2f..17f })
        assertTrue(zooms.zipWithNext().all { (closer, farther) -> closer >= farther })
    }
}
