package io.github.sekari.feature.library.detail

import io.github.sekari.domain.model.HoldingGrouping
import org.junit.Assert.assertEquals
import org.junit.Test

class HoldingGroupingSettingTest {
    @Test
    fun restoresEverySavedGroupingAndDefaultsToRangeForMissingOrUnknownValues() {
        for (mode in HoldingGrouping.entries) {
            assertEquals(mode, holdingGroupingFromSetting(mode.name))
        }
        assertEquals(HoldingGrouping.RANGE, holdingGroupingFromSetting(null))
        assertEquals(HoldingGrouping.RANGE, holdingGroupingFromSetting("obsolete"))
    }
}
