package com.arvinsyt.loomfeed.core.designsystem

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

val LocalReduceMotion = compositionLocalOf { false }

val LocalTalkBackEnabled = compositionLocalOf { false }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private object ReduceMotionScheme : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = snap()

    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = snap()

    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = snap()

    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = snap()

    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = snap()

    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = snap()
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun resolveLoomfeedMotionScheme(reduceMotion: Boolean): MotionScheme =
    if (reduceMotion) ReduceMotionScheme else MotionScheme.expressive()

internal fun isReduceMotionFromAnimatorScale(scale: Float): Boolean =
    !scale.isNaN() && scale == 0f

private fun isSystemReduceMotionEnabled(context: Context): Boolean =
    runCatching {
        val scale = Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        isReduceMotionFromAnimatorScale(scale)
    }.getOrDefault(false)

private fun isTalkBackTouchExplorationEnabled(context: Context): Boolean =
    runCatching {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        manager != null && manager.isEnabled && manager.isTouchExplorationEnabled
    }.getOrDefault(false)

fun resolveAccessibleSnackbarDuration(
    hasAction: Boolean,
    talkBackEnabled: Boolean,
): SnackbarDuration =
    if (hasAction && talkBackEnabled) SnackbarDuration.Long else SnackbarDuration.Short

@Composable
fun rememberSystemReduceMotion(): Boolean {
    if (LocalInspectionMode.current) return false
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var reduceMotion by remember(context) { mutableStateOf(isSystemReduceMotionEnabled(context)) }

    DisposableEffect(context, lifecycleOwner) {
        val refresh = { reduceMotion = isSystemReduceMotionEnabled(context) }
        val resolver = context.contentResolver
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                refresh()
            }
        }
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        runCatching { resolver.registerContentObserver(uri, false, observer) }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        refresh()
        onDispose {
            runCatching { resolver.unregisterContentObserver(observer) }
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
        }
    }

    return reduceMotion
}

@Composable
fun rememberTalkBackEnabled(): Boolean {
    if (LocalInspectionMode.current) return false
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var talkBackEnabled by remember(context) {
        mutableStateOf(isTalkBackTouchExplorationEnabled(context))
    }

    DisposableEffect(context, lifecycleOwner) {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val refresh = { talkBackEnabled = isTalkBackTouchExplorationEnabled(context) }
        val touchListener = AccessibilityManager.TouchExplorationStateChangeListener { refresh() }
        val stateListener = AccessibilityManager.AccessibilityStateChangeListener { refresh() }
        manager?.addTouchExplorationStateChangeListener(touchListener)
        manager?.addAccessibilityStateChangeListener(stateListener)
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        refresh()
        onDispose {
            manager?.removeTouchExplorationStateChangeListener(touchListener)
            manager?.removeAccessibilityStateChangeListener(stateListener)
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
        }
    }

    return talkBackEnabled
}
