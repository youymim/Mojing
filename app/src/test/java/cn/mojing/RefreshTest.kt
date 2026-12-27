package cn.mojing

import org.junit.Assert.*
import org.junit.Test

class RefreshTest {
    @Test fun useOnlyAdvertisedRatesAndNeverForceADowngrade() {
        assertEquals(144f,writingRate(floatArrayOf(60f,120f,165f,144f),60f),0f)
        assertEquals(119.88f,writingRate(floatArrayOf(Float.NaN,119.88f,165f),90f),0f)
        assertEquals(0f,writingRate(floatArrayOf(144f),165f),0f)
        assertEquals(0f,writingRate(floatArrayOf(),60f),0f)
        assertEquals(0f,writingRate(floatArrayOf(60f),90f),0f)
    }
}
