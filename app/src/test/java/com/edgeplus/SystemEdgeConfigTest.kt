package com.edgeplus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemEdgeConfigTest {
    @Test
    fun floatingButtonAndPreviewUseTheSameSwipeBoundaries() {
        assertNull(Gesture.swipe(27f, 0f))
        assertNull(Gesture.swipe(-40f, 0f))
        assertEquals(Gesture.SWIPE_INWARD, Gesture.swipe(28f, 0f))
        assertEquals(Gesture.SWIPE_INWARD, Gesture.swipe(40f, 16f))
        assertEquals(Gesture.SWIPE_DIAGONAL_UP, Gesture.swipe(32f, -16f))
        assertEquals(Gesture.SWIPE_DIAGONAL_DOWN, Gesture.swipe(18f, 36f))
        assertEquals(Gesture.SWIPE_UP, Gesture.swipe(18f, -37f))
        assertEquals(Gesture.SWIPE_DOWN, Gesture.swipe(0f, 28f))
    }

    @Test
    fun longStraightSwipeResolvesLockScreenOnEitherEdge() {
        val config = SystemEdgeConfig(enabled = true)
            .withAction(true, EdgeDirection.INWARD, EdgeLevel.LONG, Action.SCREEN_OFF)
            .withAction(false, EdgeDirection.INWARD, EdgeLevel.LONG, Action.SCREEN_OFF)
        val swipe = SystemEdgeConfig.classifySwipe(96f, 0f)!!
        assertEquals(Action.SCREEN_OFF, config.action(true, swipe.direction, swipe.level))
        assertEquals(Action.SCREEN_OFF, config.action(false, swipe.direction, swipe.level))
        assertEquals(Action.BACK, config.action(true, EdgeDirection.INWARD, EdgeLevel.SHORT))
    }

    @Test
    fun separateEdgeMappingsRoundTrip() {
        val config = SystemEdgeConfig(enabled = true)
            .withAction(true, EdgeDirection.DIAGONAL_UP, EdgeLevel.SHORT, Action.QUICK_PANEL)
            .withAction(true, EdgeDirection.DIAGONAL_UP, EdgeLevel.LONG, Action.SCREENSHOT)
            .withAction(false, EdgeDirection.DIAGONAL_UP, EdgeLevel.LONG, Action.NONE)
        val result = SystemEdgeConfig.decode(config.encode())
        assertEquals(config, result)
        assertEquals(Action.QUICK_PANEL, result.action(true, EdgeDirection.DIAGONAL_UP, EdgeLevel.SHORT))
        assertEquals(Action.SCREENSHOT, result.action(true, EdgeDirection.DIAGONAL_UP, EdgeLevel.LONG))
        assertEquals(Action.HOME, result.action(false, EdgeDirection.DIAGONAL_UP, EdgeLevel.SHORT))
        assertEquals(Action.NONE, result.action(false, EdgeDirection.DIAGONAL_UP, EdgeLevel.LONG))
    }

    @Test
    fun legacyMappingsCarryOverForBothLengths() {
        val config = SystemEdgeConfig.decode("1:RECENTS:BACK:HOME:HOME:RECENTS:BACK")
        assertTrue(config.enabled)
        assertEquals(Action.RECENTS, config.action(true, EdgeDirection.INWARD, EdgeLevel.SHORT))
        assertEquals(Action.RECENTS, config.action(true, EdgeDirection.INWARD, EdgeLevel.LONG))
        assertEquals(Action.HOME, config.action(false, EdgeDirection.INWARD, EdgeLevel.SHORT))
        assertNull(config.mapping(false, EdgeDirection.INWARD, EdgeLevel.LONG))
        assertEquals(SystemEdgeConfig.DEFAULT_DIAGONAL_ANGLE, config.diagonalAngleDegrees)
        assertEquals(config, SystemEdgeConfig.decode(config.encode()))
    }

    @Test
    fun sameAsShortAndNoneAreDifferent() {
        val config = SystemEdgeConfig(enabled = true)
            .withAction(false, EdgeDirection.INWARD, EdgeLevel.SHORT, Action.VOLUME_UP)
        assertEquals(Action.VOLUME_UP, config.action(false, EdgeDirection.INWARD, EdgeLevel.LONG))
        val muted = config.withAction(false, EdgeDirection.INWARD, EdgeLevel.LONG, Action.NONE)
        assertEquals(Action.NONE, muted.action(false, EdgeDirection.INWARD, EdgeLevel.LONG))
        assertEquals(config, muted.withAction(false, EdgeDirection.INWARD, EdgeLevel.LONG, null))
    }

    @Test
    fun missingOrInvalidConfigLeavesStockNavigation() {
        val valid = SystemEdgeConfig(enabled = true).encode()
        val overlayOnly = valid.replaceFirst("back", "switch_side")
        val invalidLong = valid.replaceFirst(":-", ":not_an_action")
        for (raw in listOf(null, "1", "1:BACK:HOME:RECENTS:BACK:HOME:SWITCH_SIDE", overlayOnly, invalidLong)) {
            assertFalse(SystemEdgeConfig.decode(raw).enabled)
        }
    }

    @Test
    fun classifiesOnlyInwardAndUsableDiagonals() {
        assertEquals(EdgeSwipe(EdgeDirection.INWARD, EdgeLevel.SHORT), SystemEdgeConfig.classifySwipe(95.9f, 12f))
        assertEquals(EdgeSwipe(EdgeDirection.INWARD, EdgeLevel.LONG), SystemEdgeConfig.classifySwipe(96f, 12f))
        assertEquals(EdgeSwipe(EdgeDirection.DIAGONAL_UP, EdgeLevel.SHORT), SystemEdgeConfig.classifySwipe(64f, -36f))
        assertEquals(EdgeSwipe(EdgeDirection.INWARD, EdgeLevel.SHORT), SystemEdgeConfig.classifySwipe(64f, 18f))
        assertEquals(EdgeSwipe(EdgeDirection.DIAGONAL_DOWN, EdgeLevel.SHORT), SystemEdgeConfig.classifySwipe(64f, 36f))
        assertNull(SystemEdgeConfig.classifySwipe(15f, 10f))
        assertNull(SystemEdgeConfig.classifySwipe(-80f, 10f))
        assertNull(SystemEdgeConfig.classifySwipe(32f, 90f))
        assertNull(SystemEdgeConfig.classifySwipe(Float.NaN, 0f))
    }

    @Test
    fun acceptsShorterAndSteeperDiagonalsWithoutLoweringStraightThreshold() {
        assertEquals(EdgeSwipe(EdgeDirection.DIAGONAL_UP, EdgeLevel.SHORT), SystemEdgeConfig.classifySwipe(22f, -35f))
        assertEquals(EdgeSwipe(EdgeDirection.DIAGONAL_UP, EdgeLevel.LONG), SystemEdgeConfig.classifySwipe(96f, -150f))
        assertEquals(EdgeSwipe(EdgeDirection.DIAGONAL_DOWN, EdgeLevel.SHORT), SystemEdgeConfig.classifySwipe(32f, 18f))
        assertEquals(EdgeSwipe(EdgeDirection.DIAGONAL_DOWN, EdgeLevel.SHORT), SystemEdgeConfig.classifySwipe(64f, 36f))
        assertEquals(EdgeSwipe(EdgeDirection.DIAGONAL_DOWN, EdgeLevel.LONG), SystemEdgeConfig.classifySwipe(96f, 60f))
        assertEquals(EdgeSwipe(EdgeDirection.DIAGONAL_UP, EdgeLevel.SHORT), SystemEdgeConfig.classifySwipe(32f, -18f))
        assertEquals(EdgeSwipe(EdgeDirection.INWARD, EdgeLevel.SHORT), SystemEdgeConfig.classifySwipe(32f, 17f))
        assertEquals(EdgeSwipe(EdgeDirection.INWARD, EdgeLevel.SHORT), SystemEdgeConfig.classifySwipe(32f, -17f))
        assertNull(SystemEdgeConfig.classifySwipe(24f, 5f))
        assertNull(SystemEdgeConfig.classifySwipe(22f, 45f))
    }

    @Test
    fun olderVersionTwoMappingsKeepEnabledAndDefaultAngle() {
        val original = SystemEdgeConfig(enabled = true)
            .withAction(true, EdgeDirection.DIAGONAL_DOWN, EdgeLevel.LONG, Action.SCREENSHOT)
        val versionThree = original.encode().split(':')
        val versionTwo = (listOf("2", versionThree[1]) + versionThree.drop(3)).joinToString(":")
        assertEquals(original, SystemEdgeConfig.decode(versionTwo))
    }

    @Test
    fun anglePersistsAndOnlyChangesDiagonalBoundary() {
        val config = SystemEdgeConfig(enabled = true, diagonalAngleDegrees = 40)
            .withAction(true, EdgeDirection.INWARD, EdgeLevel.SHORT, Action.HOME)
        assertEquals(config, SystemEdgeConfig.decode(config.encode()))
        for (angle in listOf(SystemEdgeConfig.MIN_DIAGONAL_ANGLE, SystemEdgeConfig.MAX_DIAGONAL_ANGLE)) {
            assertEquals(angle, SystemEdgeConfig.decode(config.copy(diagonalAngleDegrees = angle).encode()).diagonalAngleDegrees)
        }
        assertEquals(EdgeSwipe(EdgeDirection.DIAGONAL_DOWN, EdgeLevel.SHORT), SystemEdgeConfig.classifySwipe(64f, 40f, 15))
        assertEquals(EdgeSwipe(EdgeDirection.INWARD, EdgeLevel.SHORT), SystemEdgeConfig.classifySwipe(64f, 40f, 40))
        assertEquals(EdgeSwipe(EdgeDirection.INWARD, EdgeLevel.SHORT), SystemEdgeConfig.classifySwipe(64f, -40f, 40))
        assertEquals(EdgeSwipe(EdgeDirection.DIAGONAL_UP, EdgeLevel.LONG), SystemEdgeConfig.classifySwipe(100f, -100f, 40))
        assertEquals(EdgeSwipe(EdgeDirection.DIAGONAL_DOWN, EdgeLevel.LONG), SystemEdgeConfig.classifySwipe(100f, 55f, 29))
        for (badAngle in listOf("0", "56", "-1", "oops", "")) {
            val parts = config.encode().split(':').toMutableList()
            parts[2] = badAngle
            assertFalse(SystemEdgeConfig.decode(parts.joinToString(":")).enabled)
        }
    }

    @Test
    fun visualTiltUsesTheChosenThreshold() {
        val sensitive = SystemEdgeFeedback()
        val strict = SystemEdgeFeedback()
        assertTrue(sensitive.updateTilt(100f, 40f, 15))
        assertFalse(strict.updateTilt(100f, 40f, 40))
        assertEquals(EdgeDirection.DIAGONAL_DOWN, sensitive.tilt)
        assertEquals(EdgeDirection.INWARD, strict.tilt)
        assertTrue(strict.updateTilt(100f, -100f, 40))
        assertEquals(EdgeDirection.DIAGONAL_UP, strict.tilt)
        assertFalse(strict.updateTilt(100f, -75f, 40))
        assertTrue(strict.updateTilt(100f, -60f, 40))
        assertEquals(EdgeDirection.INWARD, strict.tilt)
    }

    @Test
    fun releaseKeepsTheDisplayedDiagonalThroughHysteresisAndLiftOffDrift() {
        val feedback = SystemEdgeFeedback()
        assertTrue(feedback.updateTilt(64f, -36f))
        assertFalse(feedback.updateTilt(64f, -32f))
        assertEquals(EdgeSwipe(EdgeDirection.DIAGONAL_UP, EdgeLevel.SHORT), feedback.resolveSwipe(64f, -32f))
        assertEquals(EdgeSwipe(EdgeDirection.DIAGONAL_UP, EdgeLevel.SHORT), feedback.resolveSwipe(68f, -28f))

        assertTrue(feedback.updateTilt(90f, 80f, 40))
        assertFalse(feedback.updateTilt(94f, 70f, 40))
        assertEquals(EdgeSwipe(EdgeDirection.DIAGONAL_DOWN, EdgeLevel.LONG), feedback.resolveSwipe(96f, 70f, 40))
    }

    @Test
    fun releaseFollowsAnIntentionalReturnToStraight() {
        val feedback = SystemEdgeFeedback()
        assertTrue(feedback.updateTilt(40f, 30f))
        assertTrue(feedback.updateTilt(64f, 12f))
        assertEquals(EdgeSwipe(EdgeDirection.INWARD, EdgeLevel.SHORT), feedback.resolveSwipe(64f, 36f))
    }

    @Test
    fun releaseFallsBackToGeometryWithoutAnIndicatorAndRejectsInvalidSwipes() {
        val feedback = SystemEdgeFeedback()
        assertEquals(EdgeSwipe(EdgeDirection.INWARD, EdgeLevel.SHORT), feedback.resolveSwipe(64f, 40f, 40))
        assertFalse(feedback.updateTilt(8f, 4f))
        assertEquals(EdgeSwipe(EdgeDirection.DIAGONAL_DOWN, EdgeLevel.SHORT), feedback.resolveSwipe(64f, 40f))
        assertTrue(feedback.updateTilt(32f, 24f))
        assertNull(feedback.resolveSwipe(21f, 10f))
        assertNull(feedback.resolveSwipe(32f, 90f))
        assertNull(feedback.resolveSwipe(Float.NaN, 24f))
    }

    @Test
    fun freezesVerticalOnlyForSwipesThatCouldBeDiagonal() {
        assertTrue(SystemEdgeConfig.shouldFreezeVertical(10f, 10f, 8f))
        assertTrue(SystemEdgeConfig.shouldFreezeVertical(10f, -16f, 8f))
        assertTrue(SystemEdgeConfig.shouldFreezeVertical(1f, 10f, 8f))
        assertFalse(SystemEdgeConfig.shouldFreezeVertical(5f, 40f, 8f))
        assertFalse(SystemEdgeConfig.shouldFreezeVertical(0f, 6f, 8f))
        assertFalse(SystemEdgeConfig.shouldFreezeVertical(-10f, 16f, 8f))
        assertFalse(SystemEdgeConfig.shouldFreezeVertical(10f, 10f, 0f))
        assertFalse(SystemEdgeConfig.shouldFreezeVertical(Float.NaN, 10f, 8f))
    }

    @Test
    fun levelTwoFeedbackFiresOnceAndResetsForTheNextSwipe() {
        val feedback = SystemEdgeFeedback()
        assertFalse(feedback.enterLong(EdgeLevel.SHORT, Action.HOME))
        assertFalse(feedback.enterLong(EdgeLevel.LONG, Action.NONE))
        assertTrue(feedback.enterLong(EdgeLevel.LONG, Action.RECENTS))
        assertFalse(feedback.enterLong(EdgeLevel.SHORT, Action.HOME))
        assertFalse(feedback.enterLong(EdgeLevel.LONG, Action.RECENTS))
        assertTrue(SystemEdgeFeedback().enterLong(EdgeLevel.LONG, Action.BACK))
    }

    @Test
    fun arrowUsesOnlyThreeStaticTilts() {
        assertEquals(0f, SystemEdgeFeedback.rotationFor(EdgeDirection.INWARD, true), 0.01f)
        assertEquals(45f, SystemEdgeFeedback.rotationFor(EdgeDirection.DIAGONAL_DOWN, true), 0.01f)
        assertEquals(-45f, SystemEdgeFeedback.rotationFor(EdgeDirection.DIAGONAL_UP, true), 0.01f)
        assertEquals(-45f, SystemEdgeFeedback.rotationFor(EdgeDirection.DIAGONAL_DOWN, false), 0.01f)
        assertEquals(45f, SystemEdgeFeedback.rotationFor(EdgeDirection.DIAGONAL_UP, false), 0.01f)
    }

    @Test
    fun tiltSwitchesWithHysteresisAndNeverJitters() {
        val feedback = SystemEdgeFeedback()
        assertFalse(feedback.updateTilt(10f, 12f))
        assertEquals(EdgeDirection.INWARD, feedback.tilt)
        assertFalse(feedback.updateTilt(30f, 16f))
        assertEquals(EdgeDirection.INWARD, feedback.tilt)
        assertTrue(feedback.updateTilt(30f, 17f))
        assertEquals(EdgeDirection.DIAGONAL_DOWN, feedback.tilt)
        assertFalse(feedback.updateTilt(28f, 13f))
        assertFalse(feedback.updateTilt(40f, 20f))
        assertEquals(EdgeDirection.DIAGONAL_DOWN, feedback.tilt)
        assertTrue(feedback.updateTilt(60f, 3f))
        assertEquals(EdgeDirection.INWARD, feedback.tilt)
        assertTrue(feedback.updateTilt(30f, -20f))
        assertEquals(EdgeDirection.DIAGONAL_UP, feedback.tilt)
    }
}
