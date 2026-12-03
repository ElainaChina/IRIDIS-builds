package com.iris.localai.ui

import com.iris.localai.ui.tour.TourId
import com.iris.localai.ui.tour.TourSteps
import com.iris.localai.data.UpdateNotes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 二次开发版：作者与社区板块已移除；保留新手引导顺序与版本号断言。 */
class V316Test {

    @Test fun tourShowsHomeLayoutRightBeforeReplay() {
        val ids = TourSteps.ALL.map { it.id }
        assertEquals(ids.indexOf(TourId.REPLAY) - 1, ids.indexOf(TourId.LAYOUT))
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test fun release() {
        val r = UpdateNotes.RELEASES.first { it.version == "3.1.6" }
        assertTrue(r.items.isNotEmpty() && r.items.all { it.res != 0 })
        val gradle = File("app/build.gradle.kts").readText()
        assertTrue(Regex("versionCode = (\\d+)").find(gradle)!!.groupValues[1].toInt() >= 1)
    }
}
