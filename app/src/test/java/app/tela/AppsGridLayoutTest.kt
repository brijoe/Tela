package app.tela

import app.tela.feature.apps.appsGridLayout
import org.junit.Assert.*
import org.junit.Test

class AppsGridLayoutTest {
    @Test fun `phone and tablet budgets leave room for icon and every inter-column gap`() {
        for (width in listOf(284f, 324f, 339f, 376f, 600f, 812f, 1024f)) {
            for (scale in listOf(1f, 1.3f, 1.5f, 2f)) {
                val layout = appsGridLayout(width, scale)
                assertTrue(layout.columns >= 1)
                assertEquals(width, layout.cellWidthDp * layout.columns + 10f * (layout.columns - 1), .01f)
                assertTrue(layout.cellWidthDp >= 66f)
                if (layout.columns > 1) assertTrue(layout.cellWidthDp >= layout.minimumTileWidthDp - .01f)
            }
        }
    }

    @Test fun `larger system fonts trade columns for readable two-line labels`() {
        val normal = appsGridLayout(376f, 1f)
        val large = appsGridLayout(376f, 1.5f)
        val largest = appsGridLayout(376f, 2f)
        assertTrue(large.columns < normal.columns)
        assertTrue(largest.columns < large.columns)
        assertTrue(largest.minimumTileWidthDp > large.minimumTileWidthDp)
    }

    @Test fun `a fourth column is admitted only when its three gaps fit`() {
        assertEquals(3, appsGridLayout(317f, 1f).columns)
        val fitting = appsGridLayout(318f, 1f)
        assertEquals(4, fitting.columns)
        assertEquals(72f, fitting.cellWidthDp, .01f)
    }

    @Test fun `landscape can show more columns instead of four oversized cells`() {
        assertTrue(appsGridLayout(812f, 1f).columns > appsGridLayout(324f, 1f).columns)
        assertTrue(appsGridLayout(812f, 1f).columns > 4)
    }

    @Test fun `small font preference does not shrink the icon budget`() {
        assertEquals(appsGridLayout(324f, 1f), appsGridLayout(324f, .7f))
    }

    @Test fun `narrow windows retain one positive-width cell instead of zero columns`() {
        for (width in listOf(1f, 32f, 60f)) {
            val layout = appsGridLayout(width, 2f)
            assertEquals(1, layout.columns)
            assertEquals(width, layout.cellWidthDp, .01f)
        }
    }

    @Test fun `invalid measurement inputs are rejected before creating unsafe dimensions`() {
        for (width in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) { appsGridLayout(width, 1f) }
        }
        for (scale in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) { appsGridLayout(324f, scale) }
        }
        for (gap in listOf(-1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) { appsGridLayout(324f, 1f, gap) }
        }
    }
}
