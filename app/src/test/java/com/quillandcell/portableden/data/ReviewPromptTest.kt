package com.quillandcell.portableden.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewPromptTest {
    @Test fun notBeforeThreeLongSessions() {
        assertFalse(ReviewPrompt.isDue(asked = false, sessions = 0))
        assertFalse(ReviewPrompt.isDue(asked = false, sessions = 2))
    }
    @Test fun dueAfterThree() = assertTrue(ReviewPrompt.isDue(asked = false, sessions = 3))
    @Test fun neverTwice() = assertFalse(ReviewPrompt.isDue(asked = true, sessions = 10))
}
