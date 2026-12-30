package com.vevolei.app.camera

import android.os.PowerManager
import com.vevolei.app.thermal.ThermalMonitor
import com.vevolei.shared.model.ThermalLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class Phase2CameraTest {

    @Test
    fun ringStoreEvictsOldestBeyondWindowAndSnapshotsTrailingDuration() {
        val tempDir = Files.createTempDirectory("vevolei_ring_test").toFile()
        try {
            val store = SegmentRingStore(maxWindowMs = 18_000L, maxBytes = 10_000L)
            val files = (1..4).map { idx ->
                File(tempDir, "seg_$idx.mp4").apply { writeBytes(ByteArray(100)) }
            }

            assertTrue(store.add(VideoSegment(files[0], 6_000L, 100L, false, 90, 6_000L)).isEmpty())
            assertTrue(store.add(VideoSegment(files[1], 6_000L, 100L, false, 90, 12_000L)).isEmpty())
            assertTrue(store.add(VideoSegment(files[2], 6_000L, 100L, false, 90, 18_000L)).isEmpty())
            val evicted = store.add(VideoSegment(files[3], 6_000L, 100L, false, 90, 24_000L))

            assertEquals(listOf(files[0]), evicted)
            assertEquals(18, store.availableSeconds())

            val last10 = store.snapshotLast(10)
            assertEquals(listOf(files[2], files[3]), last10.map { it.file })

            val last60 = store.snapshotLast(60)
            assertEquals(listOf(files[1], files[2], files[3]), last60.map { it.file })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun ringStoreKeepsSegmentsAcrossLensSwitchesAndFlagsNormalization() {
        val tempDir = Files.createTempDirectory("vevolei_lens_test").toFile()
        try {
            val store = SegmentRingStore(maxWindowMs = 65_000L, maxBytes = 10_000L)
            val files = (1..3).map { idx ->
                File(tempDir, "seg_$idx.mp4").apply { writeBytes(ByteArray(100)) }
            }

            // Front camera segment (rot=270)
            store.add(VideoSegment(files[0], 20_000L, 100L, true, 270, 20_000L))
            // Switched via Check Framing (8s pause) to rear camera (rot=90)
            store.add(VideoSegment(files[1], 20_000L, 100L, true, 90, 48_000L))
            store.add(VideoSegment(files[2], 20_000L, 100L, true, 90, 68_000L))

            val last60 = store.snapshotLast(60)
            assertEquals(listOf(files[0], files[1], files[2]), last60.map { it.file })
            assertEquals(60, store.availableSeconds())
            assertTrue(SegmentRingStore.needsNormalization(last60))
            assertTrue(!SegmentRingStore.needsNormalization(listOf(last60[1], last60[2])))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun thermalStatusMapsCorrectly() {
        assertEquals(ThermalLevel.NONE, ThermalMonitor.mapStatus(PowerManager.THERMAL_STATUS_NONE))
        assertEquals(ThermalLevel.NONE, ThermalMonitor.mapStatus(PowerManager.THERMAL_STATUS_LIGHT))
        assertEquals(ThermalLevel.MODERATE, ThermalMonitor.mapStatus(PowerManager.THERMAL_STATUS_MODERATE))
        assertEquals(ThermalLevel.SEVERE, ThermalMonitor.mapStatus(PowerManager.THERMAL_STATUS_SEVERE))
        assertEquals(ThermalLevel.CRITICAL, ThermalMonitor.mapStatus(PowerManager.THERMAL_STATUS_CRITICAL))
        assertEquals(ThermalLevel.CRITICAL, ThermalMonitor.mapStatus(PowerManager.THERMAL_STATUS_EMERGENCY))
    }
}
