package dk.sdu.eit.furnituremeasure.spacewise

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parsing of real scan server responses (saved in src/test/resources/api on 11 Dec 2026). */
class ApiJsonTest {
    private fun res(name: String) = javaClass.getResource("/api/$name")!!.readText()

    @Test fun healthReady() {
        val h = ApiJson.health(res("health.json"))
        assertEquals(ScannerState.Ready, h.state)
        assertEquals("Ready", h.label)
        assertEquals("GPU ready · 2861 MB VRAM", h.detail)
        assertNull(h.banner)
    }

    @Test fun healthStartingAndProblem() {
        assertEquals(ScannerState.Starting, ApiJson.health("""{"model_loaded":false,"model_error":null}""").state)
        val p = ApiJson.health("""{"model_loaded":false,"model_error":"CUDA out of memory"}""")
        assertEquals(ScannerState.Problem, p.state)
        assertEquals("CUDA out of memory", p.detail)
        assertNotNull(Health.OFFLINE.banner)
    }

    @Test fun samplesStripDatasetSuffix() {
        val s = ApiJson.samples(res("samples.json"))
        assertEquals(3, s.size)
        assertEquals("chair-1", s[0].id)
        assertEquals("Armchair", s[0].title)
        assertEquals("/samples/chair-1/thumb.jpg", s[0].thumbUrl)
        assertEquals(Dims(86.0, 70.0, 81.0), s[0].gt)
        assertEquals("86 × 70 × 81 cm", s[0].gt!!.asText())
    }

    @Test fun jobsList() {
        val j = ApiJson.jobs(res("jobs.json"))
        assertEquals(3, j.size)
        assertNull(j[0].label)
        assertEquals("Furniture", j[0].displayName)
        assertEquals("Bar chair", j[1].displayName)
        assertEquals("chair-2", j[1].sampleId)
        assertEquals("12-11 02:40", j[0].shortTime)
        assertEquals("63 × 42 × 144 cm", j[0].dims!!.asText())
        assertNull(j[0].error)
    }

    @Test fun doneJobWithResult() {
        val (j, r) = ApiJson.job(res("job-done-sample.json"))
        assertEquals("done", j.status)
        assertNotNull(r)
        r!!
        assertEquals(j.jobId, r.jobId)
        assertEquals("Measured size", r.title)
        assertEquals(Dims(63.1, 41.7, 143.8), r.dims)
        assertNull(r.gt)
        assertEquals("da3-metric", r.scaleSource)
        assertEquals(16, r.framesUsed)
        assertTrue(r.hasGlb)
        assertNull(r.notice)
        assertEquals(5, r.downloads.size)
        assertTrue(r.metaLine.contains("16 frames"))
        assertTrue(r.metaLine.endsWith("metric scale from DA3-metric"))
    }

    @Test fun runningJobHasNoResult() {
        val (j, r) = ApiJson.job("""{"job_id":"x","status":"running","stage":"recon","progress":0.4,"created":"","label":null}""")
        assertEquals("recon", j.stage)
        assertEquals(0.4, j.progress, 1e-9)
        assertNull(r)
        assertEquals("Building a 3D model…", STAGE_TEXT[j.stage])
    }

    @Test fun unscaledResultAsksForHeight() {
        val r = ApiJson.result(org.json.JSONObject(
            """{"job_id":"a","label":"Desk (mine)","dims_cm":{"w":1,"d":2,"h":3},"scale_source":"none","warnings":["thin"],"files":{}}""",
        ))
        assertTrue(r.unscaled)
        assertEquals("Desk", r.title)
        assertTrue(r.notice!!.startsWith("We couldn't work out the real size"))
        assertFalse(r.hasGlb)
        assertEquals(4, r.downloads.size)
        val k = ApiJson.result(org.json.JSONObject("""{"job_id":"b","dims_cm":{"w":1,"d":2,"h":3},"scale_source":"known-height"}"""))
        assertEquals("Measured size · scaled to your height", k.title)
    }

    @Test fun errorsLikeTheWebPage() {
        assertEquals("Actual 49 cm · −10 %", errorText(43.9, 49.0))
        assertEquals("Actual 71 cm · +1 %", errorText(71.4, 71.0))
        assertEquals(0, errorClass(-10.0)); assertEquals(1, errorClass(16.0)); assertEquals(2, errorClass(-30.0))
        assertEquals("44", 43.9.cm())
    }

    @Test fun jobIdAndUrls() {
        assertEquals("abc", ApiJson.jobId("""{"job_id":"abc","status":"queued","queue":1}"""))
        assertEquals("http://10.0.2.2:8787/", normalizeServerUrl(" 10.0.2.2:8787 "))
        assertEquals("https://pc.example.ts.net:8443/", normalizeServerUrl("https://pc.example.ts.net:8443/"))
        assertEquals("", normalizeServerUrl("  "))
        assertEquals("Armchair", stripSuffix("Armchair (Objectron chair/batch-24/14)"))
    }
}
