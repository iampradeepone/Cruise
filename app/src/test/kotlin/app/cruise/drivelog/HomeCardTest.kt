package app.cruise.drivelog

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The map on the Drive page: a third of the page at first, then what the tiles leave, within limits. */
class HomeCardTest {
    @Test fun aThirdOfAnOrdinaryPhone() = assertEquals(708f * 0.34f, homeCard(708.dp).value, 0.01f)

    @Test fun neverTooSmallOnAShortPhone() = assertEquals(200f, homeCard(500.dp).value, 0.01f)

    @Test fun neverTooTallOnATallPhone() = assertEquals(340f, homeCard(1200.dp).value, 0.01f)

    // Once the tiles are measured: the map and the tiles share the space between the top and Start.
    @Test fun theMapTakesWhatTheTilesLeave() = assertEquals(280f, homeMap(580.dp, 300.dp).value, 0.01f)

    @Test fun theMapKeepsItsLeastWhenTheTilesAreTall() = assertEquals(160f, homeMap(400.dp, 300.dp).value, 0.01f)

    @Test fun theMapStopsGrowingOnATallPhone() = assertEquals(520f, homeMap(1000.dp, 300.dp).value, 0.01f)

    @Test fun fullTilesWhenTheyFitOverTheLeastMapElseCompact() {
        assertTrue(tilesFit(580.dp, 300.dp))
        assertFalse(tilesFit(400.dp, 300.dp))
        assertTrue(tilesFit(400.dp, 240.dp))
    }
}
