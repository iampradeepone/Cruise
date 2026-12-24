package app.cruise.drivelog

import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pictures of any shape stand on the Garage stage at a sensible size. */
class StageTest {
    private val stage = Size(1080f, 1380f)
    private val floor = stage.height * FLOOR

    @Test fun wideCutOutIsHeldByTheWidthAndStandsOnTheFloor() {
        val r = fitted(Size(2400f, 420f), stage, cutOut = true)
        assertEquals(stage.width * 0.82f, r.width, 1f)
        assertEquals(floor, r.bottom, 0.5f)
        assertEquals(stage.width / 2, r.center.x, 0.5f)
    }

    @Test fun tallCutOutIsHeldByTheHeight() {
        val r = fitted(Size(300f, 1200f), stage, cutOut = true)
        assertEquals(stage.height * 0.44f, r.height, 1f)
        assertTrue(r.width < stage.width * 0.3f)
    }

    @Test fun tinyPictureGrowsButNotIntoABlur() {
        val r = fitted(Size(40f, 24f), stage, cutOut = true)
        // About half the stage wide at most, never the full 82 %.
        assertTrue(r.width <= stage.width * 0.45f + 1f)
        assertTrue(r.width >= 40f * 4 - 1f)
    }

    @Test fun hugePictureFitsInside() {
        val r = fitted(Size(6000f, 4000f), stage, cutOut = true)
        assertTrue(r.width <= stage.width * 0.82f + 1f)
        assertTrue(r.height <= stage.height * 0.44f + 1f)
    }

    @Test fun framedPhotoStandsJustAboveTheFloor() {
        val r = fitted(Size(1600f, 1200f), stage, cutOut = false)
        assertTrue(r.bottom < floor)
        assertTrue(r.height <= stage.height * 0.48f + 1f)
    }

    @Test fun aPictureWithNoSizeStillGetsAPlace() {
        val r = fitted(Size.Unspecified, stage, cutOut = true)
        assertTrue(r.width > 0 && r.height > 0)
    }
}
