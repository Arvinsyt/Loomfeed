package com.arvinsyt.loomfeed.core.designsystem

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.SnackbarDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class LoomfeedMotionAndAccessibilityTest {

    @Test
    fun resolveLoomfeedMotionScheme_returnsExpressiveSpringsWhenMotionEnabled() {
        val scheme = resolveLoomfeedMotionScheme(reduceMotion = false)
        assertTrue(scheme.fastSpatialSpec<Float>() is SpringSpec<*>)
        assertTrue(scheme.defaultSpatialSpec<Float>() is SpringSpec<*>)
        assertTrue(scheme.slowSpatialSpec<Float>() is SpringSpec<*>)
        assertTrue(scheme.fastEffectsSpec<Float>() is SpringSpec<*>)
        assertTrue(scheme.defaultEffectsSpec<Float>() is SpringSpec<*>)
        assertTrue(scheme.slowEffectsSpec<Float>() is SpringSpec<*>)
    }

    @Test
    fun resolveLoomfeedMotionScheme_returnsZeroDelaySnapForAllSixSlotsUnderReduceMotion() {
        val scheme = resolveLoomfeedMotionScheme(reduceMotion = true)
        val specs = listOf(
            scheme.fastSpatialSpec<Float>(),
            scheme.defaultSpatialSpec<Float>(),
            scheme.slowSpatialSpec<Float>(),
            scheme.fastEffectsSpec<Float>(),
            scheme.defaultEffectsSpec<Float>(),
            scheme.slowEffectsSpec<Float>(),
        )
        specs.forEach { spec ->
            assertTrue("Expected SnapSpec under Reduce Motion, got $spec", spec is SnapSpec<*>)
            assertEquals(0, (spec as SnapSpec<*>).delay)
        }
    }

    @Test
    fun isReduceMotionFromAnimatorScale_treatsZeroScaleAsReduceMotionOnly() {
        assertTrue(isReduceMotionFromAnimatorScale(0f))
        assertFalse(isReduceMotionFromAnimatorScale(0.5f))
        assertFalse(isReduceMotionFromAnimatorScale(1f))
        assertFalse(isReduceMotionFromAnimatorScale(Float.NaN))
    }

    @Test
    fun resolveAccessibleSnackbarDuration_extendsActionSnackbarsUnderTalkBack() {
        assertEquals(
            SnackbarDuration.Long,
            resolveAccessibleSnackbarDuration(hasAction = true, talkBackEnabled = true),
        )
        assertEquals(
            SnackbarDuration.Short,
            resolveAccessibleSnackbarDuration(hasAction = false, talkBackEnabled = true),
        )
        assertEquals(
            SnackbarDuration.Short,
            resolveAccessibleSnackbarDuration(hasAction = true, talkBackEnabled = false),
        )
        assertEquals(
            SnackbarDuration.Short,
            resolveAccessibleSnackbarDuration(hasAction = false, talkBackEnabled = false),
        )
    }
}
