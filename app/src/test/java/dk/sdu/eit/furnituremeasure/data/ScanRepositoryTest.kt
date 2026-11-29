package dk.sdu.eit.furnituremeasure.data

import dk.sdu.eit.furnituremeasure.measure.BoxFit
import dk.sdu.eit.furnituremeasure.measure.Confidence
import dk.sdu.eit.furnituremeasure.measure.Measurement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ScanRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun measurement() = Measurement(
        BoxFit(centerX = 0f, centerZ = 0f, yaw = 0f, width = 0.5f, depth = 0.4f, height = 0.9f, floorY = 0f),
        floatArrayOf(0f, 0f, 0f, 0.1f, 0.2f, 0.3f), coverageDeg = 180, consistency = 0.5f, confidence = Confidence.GOOD,
    )

    @Test
    fun saveLoadAndDeleteRoundTrip() {
        val repo = ScanRepository(tmp.root)
        val saved = repo.save(measurement(), "chair", null)
        val all = repo.loadAll()
        assertEquals(1, all.size)
        assertEquals("chair", all[0].label)
        assertEquals(50, all[0].widthCm)
        assertNull(all[0].photoFile)
        assertTrue(all[0].cloudFile!!.exists())
        repo.delete(saved.id)
        assertEquals(0, repo.loadAll().size)
        assertFalse(saved.cloudFile!!.exists())
    }

    @Test
    fun corruptIndexGivesEmptyList() {
        File(tmp.root, "scans").mkdirs()
        File(tmp.root, "scans/index.json").writeText("{not json")
        assertEquals(0, ScanRepository(tmp.root).loadAll().size)
    }

    @Test
    fun brokenRecordIsSkipped() {
        File(tmp.root, "scans").mkdirs()
        File(tmp.root, "scans/index.json").writeText(
            """[{"id":"a"},{"id":"b","createdAt":"2026","widthCm":1,"depthCm":2,"heightCm":3,"photo":null,"cloud":null}]"""
        )
        val all = ScanRepository(tmp.root).loadAll()
        assertEquals(listOf("b"), all.map { it.id })
        assertNull(all[0].photoFile)
    }
}
