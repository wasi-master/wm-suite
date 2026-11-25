package com.wasimaster.wmsuite.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** A stepper's buttons, on its ladder and off it. */
class StepNeighboursTest {

    private val ladder = listOf(5, 15, 30, 60)

    @Test fun onTheLadderTheButtonsGoOneStep() {
        assertEquals(null to 15, stepNeighbours(5, ladder))
        assertEquals(15 to 60, stepNeighbours(30, ladder))
        assertEquals(30 to null, stepNeighbours(60, ladder))
    }

    /** A stored 120 showed "5" and "+" wrote 15, lowering it. */
    @Test fun offTheLadderTheyGoToTheNearestSteps() {
        assertEquals(60 to null, stepNeighbours(120, ladder))
        assertEquals(15 to 30, stepNeighbours(20, ladder))
        assertEquals(null to 5, stepNeighbours(-1, ladder))
        assertEquals(null to null, stepNeighbours(3, emptyList()))
    }
}
