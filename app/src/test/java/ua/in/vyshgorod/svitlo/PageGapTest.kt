package ua.`in`.vyshgorod.svitlo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ua.`in`.vyshgorod.svitlo.data.PageGap
import java.nio.file.Files

class PageGapTest {
    @Test
    fun htmlPagesAreTakenAtMostOnceAnHour() {
        val dir = Files.createTempDirectory("page-gap").toFile()
        val start = 1_700_000_000_000L
        assertTrue(PageGap.tryAcquire(dir, PageGap.VYSHGOROD, start))
        assertFalse(PageGap.tryAcquire(dir, PageGap.VYSHGOROD, start + 59 * 60_000L))
        assertTrue(PageGap.tryAcquire(dir, PageGap.VYSHGOROD, start + PageGap.INTERVAL_MS))
        assertTrue(PageGap.tryAcquire(dir, PageGap.alerts("kyiv"), start))
        assertFalse(PageGap.tryAcquire(dir, PageGap.alerts("kyiv"), start + 1))
        assertTrue(PageGap.tryAcquire(dir, PageGap.alerts("odesa"), start + 1))
    }
}
