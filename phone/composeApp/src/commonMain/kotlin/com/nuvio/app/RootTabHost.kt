package com.nuvio.app

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.compose.rememberLifecycleOwner
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.foldable.motion.BackSwipe
import com.nuvio.app.foldable.motion.rememberPageStep

@Composable
internal fun RootTabHost(
    selectedTab: AppScreenTab,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    profileId: Int? = null,
    backSwipe: BackSwipe? = null,
    /** The selected tab's place on the bar: the page arrives from that side. */
    position: Int = selectedTab.ordinal,
    content: @Composable (AppScreenTab) -> Unit,
) {
    val parentLifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val hostActive = active && parentLifecycleState.isAtLeast(Lifecycle.State.STARTED)
    val focusManager = LocalFocusManager.current
    DisposableEffect(selectedTab, hostActive, profileId) {
        onDispose { focusManager.clearFocus(force = true) }
    }

    key(profileId) {
        val tabStateHolder = rememberSaveableStateHolder()
        val visitedTabs = remember { mutableSetOf<AppScreenTab>() }
        val displayedTabs = remember(selectedTab) { (visitedTabs + selectedTab).toList() }
        // With animations disabled, place only the destination, even on the first frame.
        val duration = rememberCoroutineScope().coroutineContext[MotionDurationScale]
        val animate = hostActive && FoldOptions.animateTabs && duration?.scaleFactor != 0f
        val last = remember { LastTab(selectedTab, position) }
        // The page before goes the other way, and quickly.
        val leaving = remember(selectedTab, animate) {
            val swiped = last.swipe?.let { Snapshot.withoutReadObservation { it.progress } } ?: 0f
            LeavingTab(last.tab.takeIf { it != selectedTab && swiped == 0f && animate }, toStart = position > last.position)
        }
        if (leaving.tab != null) LaunchedEffect(leaving) { leaving.run() }
        val pageStep = rememberPageStep(selectedTab, position, backSwipe, animated = animate, enterAlpha = leaving.enterAlpha)
        val leaveLayer = if (leaving.tab != null) leaving.layer() else Modifier
        SideEffect {
            visitedTabs += selectedTab
            last.tab = selectedTab
            last.position = position
            last.swipe = backSwipe
        }

        Layout(
            modifier = modifier.fillMaxSize(),
            content = {
                displayedTabs.forEach { tab ->
                    key(tab) {
                        RootTabPane(
                            tab = tab,
                            active = hostActive && tab == selectedTab,
                            stateHolder = tabStateHolder,
                            enterLayer = if (tab == selectedTab) pageStep else if (tab == leaving.tab) leaveLayer else Modifier,
                            content = content,
                        )
                    }
                }
            },
        ) { measurables, constraints ->
            val placeable = measurables[displayedTabs.indexOf(selectedTab)].measure(constraints)
            val before = displayedTabs.indexOf(leaving.shown).takeIf { it >= 0 }?.let { measurables[it].measure(constraints) }
            layout(placeable.width, placeable.height) {
                before?.placeRelative(0, 0)
                placeable.placeRelative(0, 0)
            }
        }
    }
}

private class LastTab(var tab: AppScreenTab, var position: Int) {
    var swipe: BackSwipe? = null
}

private class LeavingTab(val tab: AppScreenTab?, private val toStart: Boolean) {
    private val left = Animatable(0f)

    /** Null once it has gone. */
    var shown by mutableStateOf(tab)
        private set

    suspend fun run() {
        if (tab != null) left.animateTo(1f, tween(LeaveMillis))
        shown = null
    }

    @Composable
    fun layer(): Modifier {
        val sign = if (toStart == (LocalLayoutDirection.current == LayoutDirection.Ltr)) -1 else 1
        return Modifier.graphicsLayer {
            translationX = sign * LeaveDistance.toPx() * left.value
            alpha = 1f - (left.value / MostlyGone).coerceAtMost(1f)
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
    }

    /** For the page that takes over: it shows as this one clears, so that they hardly mix. */
    val enterAlpha: (() -> Float)? = if (tab == null) null else {
        { ((left.value - ComesIn) / (1f - ComesIn)).coerceIn(0f, 1f) }
    }
}

private const val LeaveMillis = 130
private const val MostlyGone = 0.6f
private const val ComesIn = 0.3f
private val LeaveDistance = 28.dp

@Composable
private fun RootTabPane(
    tab: AppScreenTab,
    active: Boolean,
    stateHolder: SaveableStateHolder,
    enterLayer: Modifier,
    content: @Composable (AppScreenTab) -> Unit,
) {
    val lifecycleOwner = rememberLifecycleOwner(
        maxLifecycle = if (active) Lifecycle.State.RESUMED else Lifecycle.State.CREATED,
    )
    CompositionLocalProvider(
        LocalLifecycleOwner provides lifecycleOwner,
        LocalScreenActive provides active,
    ) {
        stateHolder.SaveableStateProvider(tab.name) {
            Box(
                Modifier.fillMaxSize()
                    .then(enterLayer)
                    .focusProperties { canFocus = active }
                    .pointerInput(active) {
                        if (!active) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                }
                            }
                        }
                    }
                    .then(if (active) Modifier else Modifier.clearAndSetSemantics {}),
            ) {
                content(tab)
            }
        }
    }
}
