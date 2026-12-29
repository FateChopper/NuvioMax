package com.nuvio.app.features.profiles

import com.nuvio.app.core.ui.icons.Icon
import com.nuvio.app.foldable.motion.LaunchHandoff
import com.nuvio.app.foldable.paperOf
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.FoldPosture
import com.nuvio.app.core.ui.LocalFoldPosture
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.NuvioBackButton
import com.nuvio.app.core.ui.NuvioToastHost
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.pageTop
import com.nuvio.app.core.ui.posterLiftSource
import com.nuvio.app.core.ui.rememberPosterLiftSource
import com.nuvio.app.features.settings.MemberBrandWordmark
import com.nuvio.app.foldable.HingeSplit
import com.nuvio.app.foldable.HingeStack
import com.nuvio.app.foldable.foldToastPane
import com.nuvio.app.foldable.motion.AvatarHandover
import com.nuvio.app.foldable.motion.FoldMotion
import com.nuvio.app.foldable.motion.Movement
import com.nuvio.app.foldable.motion.LocalLaunchHandoff
import com.nuvio.app.foldable.motion.PressScale
import com.nuvio.app.foldable.motion.arriving
import com.nuvio.app.foldable.motion.rememberArrival
import com.nuvio.app.foldable.motion.sinks
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** "Who's watching?": one glass orb per person. The chosen one is larger and brighter and carries its light with it. */
@Composable
fun ProfileSelectionScreen(
    onProfileSelected: (NuvioProfile) -> Unit,
    onEditProfile: (NuvioProfile) -> Unit,
    onAddProfile: () -> Unit,
    onBack: (() -> Unit)? = null,
    interactionEnabled: Boolean = true,
    activeProfileIndex: Int? = null,
    modifier: Modifier = Modifier,
    startupUnlockProfileIndex: Int? = null,
    chosenProfileIndex: Int? = null,
) {
    val handoff = LocalLaunchHandoff.current
    val staying = remember(handoff) { { handoff?.staying() ?: 1f } }
    val profileState by ProfileRepository.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var pinProfile by remember { mutableStateOf<NuvioProfile?>(null) }
    var isEditMode by remember { mutableStateOf(false) }
    val profiles = profileState.profiles
    var litProfileIndex by remember { mutableStateOf<Int?>(null) }
    val lit = profiles.indexOfFirst { it.profileIndex == (chosenProfileIndex ?: litProfileIndex ?: ProfileRepository.activeProfileId) }
        .coerceAtLeast(0)

    LaunchedEffect(startupUnlockProfileIndex) {
        if (startupUnlockProfileIndex != null && interactionEnabled && !isEditMode) {
            pinProfile = profiles.find { it.profileIndex == startupUnlockProfileIndex && it.pinEnabled }
            pinProfile?.let { litProfileIndex = it.profileIndex }
        }
    }
    LaunchedEffect(Unit) {
        AvatarRepository.refreshAvatars()
    }
    // An unlocked person stays where the PIN was until Home opens; one that is not opened after all goes back.
    val wasChosen = remember { booleanArrayOf(false) }
    LaunchedEffect(chosenProfileIndex) {
        if (chosenProfileIndex == null && wasChosen[0]) pinProfile = null
        wasChosen[0] = chosenProfileIndex != null
    }

    val onProfileClick: (NuvioProfile) -> Unit = { profile ->
        if (interactionEnabled) {
            litProfileIndex = profile.profileIndex
            routeProfileSelection(
                profile = profile,
                isEditMode = isEditMode,
                activeProfileIndex = activeProfileIndex,
                onEditProfile = onEditProfile,
                onActiveProfileSelected = { scope.launch { showAlreadyActiveProfileToast(it) } },
                onPinRequired = { pinProfile = it },
                onProfileSelected = onProfileSelected,
            )
        }
    }
    val onUnlocked: (NuvioProfile) -> Unit = { profile ->
        // A check that ends after its page was left opens nothing.
        if (pinProfile?.profileIndex == profile.profileIndex) {
            if (interactionEnabled && profile.profileIndex != activeProfileIndex) onProfileSelected(profile) else pinProfile = null
        }
    }
    PlatformBackHandler(enabled = pinProfile != null && interactionEnabled) { pinProfile = null }

    val arrival = rememberArrival(delayMillis = if (handoff == null) 0 else 60, FoldMotion.arrive(Movement.Glide)).orAtOnce(handoff)
    val people = PickerPeople(
        profiles = profiles,
        // With nobody to pick yet, as for a new guest, adding a profile is the only way on.
        canAdd = if (profiles.isEmpty()) profileState.isLoaded else isEditMode && profiles.size < MAX_PROFILES,
        lit = lit,
        chosenProfileIndex = chosenProfileIndex,
        isEditMode = isEditMode,
        enabled = interactionEnabled,
        pinProfile = pinProfile,
        onClick = onProfileClick,
        onAdd = onAddProfile,
        onPinCancelled = { if (interactionEnabled) pinProfile = null },
        onUnlocked = onUnlocked,
        staying = staying,
    )
    val pinning = animateFloatAsState(if (pinProfile != null) 1f else 0f, FoldMotion.travel(), label = "profile_pin")
    val manageButton = @Composable { size: TextUnit ->
        ManageButton(size, isEditMode, interactionEnabled && pinProfile == null, { isEditMode = !isEditMode }) {
            arrival.value * staying() * (1f - pinning.value)
        }
    }

    val statusBarTop = WindowInsets.pageTop.asPaddingValues().calculateTopPadding()
    val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val light = remember { PickerLight() }
    val litColor = profiles.getOrNull(lit)?.let { profileColor(it) }
    // A background that someone chose for their profile stays: it is behind this page.
    val ownBackground = profiles.getOrNull(lit)?.let { it.profileBackgroundId ?: it.profileBackgroundUrl } != null
    Box(
        modifier
            .fillMaxSize()
            .onPlaced { light.page = it }
            .pickerLight(light, litColor, MaterialTheme.nuvio.colors.background, paper = !ownBackground) { arrival.value.coerceIn(0f, 1f) },
    ) {
        when (val posture = foldArrangement()) {
            FoldArrangement.Book -> BoxWithConstraints {
                HingeSplit(
                    modifier = Modifier.fillMaxSize(),
                    fallbackStartWidth = maxWidth / 2,
                    start = {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            MemberBrandWordmark(height = 42.dp, modifier = Modifier.graphicsLayer { alpha = arrival.value.coerceIn(0f, 1f) * staying() })
                        }
                    },
                    end = {
                        Box(Modifier.fillMaxSize()) {
                            People(people, light, pinning, statusBarTop, navigationBar, tabletop = false, manage = manageButton)
                            NuvioToastHost(modifier = Modifier.align(Alignment.TopCenter).foldToastPane())
                        }
                    },
                )
            }
            FoldArrangement.Tabletop -> HingeStack(
                modifier = Modifier.fillMaxSize(),
                top = { People(people, light, pinning, statusBarTop, 0.dp, tabletop = true, manage = null) },
                bottom = {
                    Box(Modifier.fillMaxSize().padding(top = 28.dp), contentAlignment = Alignment.TopCenter) { manageButton(17.sp) }
                },
            )
            null -> People(people, light, pinning, statusBarTop, navigationBar, tabletop = false, manage = manageButton)
        }

        if (onBack != null && interactionEnabled && pinProfile == null) {
            NuvioBackButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(LocalVerticalBarPadding.current)
                    .padding(start = 16.dp, top = statusBarTop + 8.dp),
            )
        }

        if (foldArrangement() != FoldArrangement.Book) {
            NuvioToastHost(modifier = Modifier.align(Alignment.TopCenter).foldToastPane())
        }
    }
}

private class PickerPeople(
    val profiles: List<NuvioProfile>,
    val canAdd: Boolean,
    val lit: Int,
    val chosenProfileIndex: Int?,
    val isEditMode: Boolean,
    val enabled: Boolean,
    val pinProfile: NuvioProfile?,
    val onClick: (NuvioProfile) -> Unit,
    val onAdd: () -> Unit,
    val onPinCancelled: () -> Unit,
    val onUnlocked: (NuvioProfile) -> Unit,
    /** The opacity of everything that is not chosen. */
    val staying: () -> Float,
)

/** The question, the orbs and, once one with a PIN is chosen, the keypad below it, in a window or in one half of a bent screen. */
@Composable
private fun People(
    people: PickerPeople,
    light: PickerLight,
    pinning: State<Float>,
    top: Dp,
    bottom: Dp,
    tabletop: Boolean,
    manage: (@Composable (TextUnit) -> Unit)?,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val fontScale = LocalDensity.current.fontScale
    val count = people.profiles.size + if (people.canAdd) 1 else 0
    val places = remember(count, maxWidth, maxHeight, top, bottom, fontScale, manage == null) {
        orbPlaces(count, maxWidth, maxHeight, top, bottom, fontScale, managed = manage != null)
    }
    val density = LocalDensity.current
    val handoff = LocalLaunchHandoff.current
    // At startup they roll out of the logo; coming back to this page they only rise a little.
    val rolls = remember { handoff?.logo != null }
    val titleArrival = rememberArrival(delayMillis = 80, FoldMotion.arrive(Movement.Glide)).orAtOnce(handoff)
    val asksPin = people.pinProfile != null
    val pinSpot = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val pane = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val shake = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val middle = Offset(constraints.maxWidth / 2f, constraints.maxHeight / 2f)
    val pinLight = DpOffset(maxWidth / 2, maxHeight * 0.4f)
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f

    Box(Modifier.fillMaxSize().onPlaced { pane[0] = it }.then(if (asksPin) Modifier.clearAndSetSemantics {} else Modifier)) {
        BasicText(
            text = stringResource(Res.string.profile_who_is_watching),
            style = MaterialTheme.typography.headlineLarge.copy(
                letterSpacing = (-0.02).em,
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            ),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = places.titleSize.value.sp, stepSize = 1.sp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(horizontal = 24.dp)
                .offset(y = places.titleTop)
                .arriving(titleArrival, Movement.Glide.rise) { people.staying() * (1f - pinning.value) }
                .semantics { heading() },
        )
        places.centers.forEachIndexed { index, center ->
            val profile = people.profiles.getOrNull(index)
            key(profile?.profileIndex ?: "add") {
                val chosen = profile != null && profile.profileIndex == people.chosenProfileIndex
                val asked = profile != null && profile.profileIndex == people.pinProfile?.profileIndex
                val glow = animateFloatAsState(if (index == people.lit) 1f else 0f, OrbSpring, label = "profile_light")
                if (index == people.lit) LitBy(light, pane, if (asksPin) pinLight else center, index)
                val arrives = rememberArrival(delayMillis = if (rolls) index * 45 else 80 + index * 45, FoldMotion.lively(Movement.Glide)).orAtOnce(handoff)
                Person(
                    profile = profile,
                    places = places,
                    position = index + 1,
                    count = people.profiles.size,
                    lit = index == people.lit,
                    isEditMode = people.isEditMode,
                    chosen = chosen,
                    enabled = people.enabled && !asksPin,
                    glow = glow,
                    // Only the orb goes up to the PIN: its name stands below the title there.
                    nameAlpha = { people.staying() * (1f - pinning.value) },
                    // A name that travels is hard to read: it comes in the last third of the way.
                    nameShown = { (arrives.value * 3f - 2f).coerceIn(0f, 1f) },
                    onClick = { if (profile == null) people.onAdd() else people.onClick(profile) },
                    orbLayer = {
                        if (rolls) rotationZ = (1f - arrives.value) * if (center.x < pinLight.x) 70f else -70f
                        val spot = pinSpot[0]?.takeIf { asked && it.isAttached }
                        val home = pane[0]?.takeIf { it.isAttached }
                        val up = if (asked) pinning.value else 0f
                        if (up > 0f && spot != null && home != null) {
                            val at = home.localPositionOf(spot, Offset(spot.size.width / 2f, spot.size.height / 2f))
                            val from = with(density) { Offset(center.x.toPx() * direction + if (direction < 0) middle.x * 2 else 0f, center.y.toPx()) }
                            translationX = (at.x - from.x) * up + shake.value * density.density
                            translationY = (at.y - from.y) * up
                            val target = spot.size.width / size.width
                            scaleX += (target - scaleX) * up
                            scaleY = scaleX
                        }
                    },
                    modifier = Modifier
                        .offset(center.x - places.itemWidth / 2, center.y - places.orbBox / 2)
                        .graphicsLayer {
                            val others = if (chosen) 1f else people.staying() * if (asked) 1f else 1f - pinning.value
                            alpha = arrives.value.coerceIn(0f, 1f) * others
                            // They roll out from the middle, where the logo was.
                            val out = 1f - arrives.value
                            val rollFrom = if (rolls) 0.94f else 0.2f
                            val x = with(density) { center.x.toPx() }
                            translationX = (middle.x - x) * direction * out * rollFrom
                            translationY = (middle.y - with(density) { center.y.toPx() }) * out * rollFrom
                            scaleX = 1f - out * 0.4f
                            scaleY = scaleX
                        },
                )
            }
        }
        if (manage != null) {
            Box(Modifier.align(Alignment.TopCenter).offset(y = places.manageTop)) { manage(places.manageSize.value.sp) }
        }
    }

    // Kept while it fades out.
    var shown by remember { mutableStateOf(people.pinProfile) }
    LaunchedEffect(people.pinProfile) {
        if (people.pinProfile != null) shown = people.pinProfile
        else {
            snapshotFlow { pinning.value }.first { it < 0.02f }
            shown = null
        }
    }
    shown?.let { profile ->
        PinPage(
            profile = profile,
            enabled = people.enabled && asksPin,
            tabletop = tabletop,
            top = top,
            bottom = bottom,
            onSpot = { pinSpot[0] = it },
            onDismiss = people.onPinCancelled,
            onUnlocked = { people.onUnlocked(profile) },
            onWrong = {
                scope.launch {
                    shake.snapTo(0f)
                    shake.animateTo(0f, keyframes { durationMillis = 320; 10f at 50; -9f at 120; 6f at 190; -3f at 250 })
                }
            },
            modifier = Modifier.graphicsLayer { alpha = pinning.value.coerceIn(0f, 1f) * people.staying() },
        )
    }
}

@Composable
private fun PinPage(
    profile: NuvioProfile,
    enabled: Boolean,
    tabletop: Boolean,
    top: Dp,
    bottom: Dp,
    onSpot: (LayoutCoordinates) -> Unit,
    onDismiss: () -> Unit,
    onUnlocked: () -> Unit,
    onWrong: () -> Unit,
    modifier: Modifier,
) = BoxWithConstraints(
    modifier.fillMaxSize().then(
        // A tap beside the keypad goes back to the people.
        if (enabled) Modifier.pointerInput(onDismiss) { detectTapGestures { onDismiss() } } else Modifier,
    ).padding(top = top, bottom = bottom),
    contentAlignment = Alignment.Center,
) {
    val room = maxHeight
    val sideBySide = tabletop || room < 640.dp
    val orb = if (sideBySide) (room * 0.24f).coerceIn(56.dp, 104.dp) else (room * 0.15f).coerceIn(88.dp, 128.dp)
    PinEntry(
        profileName = profile.name,
        onVerify = { pin -> ProfileRepository.verifyPin(profile.profileIndex, pin) },
        onVerified = { onUnlocked() },
        onWrong = onWrong,
        biometricUnlock = rememberProfileBiometricUnlock(profile, onUnlocked = onUnlocked).takeIf { enabled },
        sideBySide = sideBySide,
        keySize = if (sideBySide) ((room - 68.dp) / 4).coerceIn(40.dp, 64.dp) else 64.dp,
        keyTint = profileColor(profile),
        top = {
            Box(Modifier.size(orb).onPlaced(onSpot))
            Spacer(Modifier.height(if (sideBySide) 10.dp else 24.dp))
        },
        modifier = Modifier.widthIn(max = if (sideBySide) 620.dp else 420.dp).padding(horizontal = 24.dp),
    )
}

/** One orb with its name. Without a [profile] it adds one. */
@Composable
private fun Person(
    profile: NuvioProfile?,
    places: OrbPlaces,
    position: Int,
    count: Int,
    lit: Boolean,
    isEditMode: Boolean,
    chosen: Boolean,
    enabled: Boolean,
    glow: State<Float>,
    nameAlpha: () -> Float,
    nameShown: () -> Float,
    onClick: () -> Unit,
    orbLayer: GraphicsLayerScope.() -> Unit,
    modifier: Modifier,
) {
    val paper = MaterialTheme.nuvio.colors.background
    val avatar = rememberPosterLiftSource(key = null)
    if (profile != null) AvatarHandover(avatar, chosen)
    val focusScale = places.focusScale
    val said = profile?.let {
        listOfNotNull(
            stringResource(Res.string.profile_position, position, count),
            if (it.pinEnabled) stringResource(Res.string.profile_locked_with_pin) else null,
        ).joinToString(", ")
    }
    // While Home opens, taps are for Home.
    val click = if (!enabled) Modifier else Modifier.clickable(interactionSource = null, indication = PressScale, role = Role.Button, onClick = onClick)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .width(places.itemWidth)
            .sinks()
            .then(click)
            .then(if (said == null) Modifier else Modifier.semantics { stateDescription = said; selected = lit }),
    ) {
        Box(
            Modifier
                .size(places.orbBox)
                .drawBehind {
                    // What it stands on takes its light.
                    val width = size.width / focusScale
                    val shown = 0.75f * glow.value.coerceIn(0f, 1f) * nameAlpha()
                    if (profile == null || shown <= 0f) return@drawBehind
                    val color = parseHexColor(profile.avatarColorHex)
                    withTransform({
                        translate(size.width / 2, size.height / 2 + width * (0.47f * focusScale + 0.08f))
                        scale(1.25f, 0.2f, Offset.Zero)
                    }) {
                        drawCircle(Brush.radialGradient(0f to color, 0.96f to color.copy(alpha = 0f), center = Offset.Zero, radius = width / 2), width / 2, Offset.Zero, alpha = shown)
                    }
                }
                .graphicsLayer {
                    // Laid out as large as it gets, so that it is never drawn larger than its picture.
                    val rest = RestScale / focusScale
                    scaleX = rest + (1f - rest) * glow.value
                    scaleY = scaleX
                    orbLayer()
                }
                .posterLiftSource(avatar),
            contentAlignment = Alignment.Center,
        ) {
            if (profile != null) ProfileOrb(profile, places.orbBox) else AddOrb(places.orbBox)
            Box(
                Modifier.fillMaxSize().drawBehind {
                    drawCircle(paper, alpha = 0.34f * (1f - glow.value.coerceIn(0f, 1f)) * nameAlpha())
                },
            )
            if (isEditMode && profile != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(places.orbBox * 0.27f)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .border(2.dp, paper, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.fillMaxSize(0.5f))
                }
            }
        }
        Row(
            Modifier
                .padding(top = places.nameGap)
                .graphicsLayer {
                    val focus = glow.value.coerceIn(0f, 1f)
                    alpha = (0.8f + 0.2f * focus) * nameAlpha() * nameShown()
                    scaleX = (0.86f + 0.24f * glow.value) / NameScale
                    scaleY = scaleX
                    transformOrigin = TransformOrigin(0.5f, 0f)
                },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val nameSize = places.nameSize.value.sp * NameScale
            Text(
                text = profile?.run { name.ifBlank { stringResource(Res.string.profile_label_number, profileIndex) } }
                    ?: stringResource(Res.string.compose_profile_add_profile),
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = nameSize, lineHeight = nameSize * 1.2f),
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (profile?.pinEnabled == true) {
                Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(places.nameSize * 0.9f))
            }
        }
    }
}

@Composable
private fun AddOrb(size: Dp) = Box(
    Modifier
        .size(size)
        .clip(CircleShape)
        .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.1f))
        .border(1.5.dp, MaterialTheme.colorScheme.onBackground.copy(alpha = 0.35f), CircleShape),
    contentAlignment = Alignment.Center,
) {
    Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(size * 0.36f))
}

@Composable
private fun ManageButton(size: TextUnit, isEditMode: Boolean, enabled: Boolean, onClick: () -> Unit, shown: () -> Float) = Box(
    modifier = Modifier
        .graphicsLayer { alpha = shown().coerceIn(0f, 1f) }
        .sinks()
        .clip(CircleShape)
        .background(if (isEditMode) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent)
        .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .heightIn(min = 48.dp)
        .padding(horizontal = 24.dp, vertical = 10.dp),
    contentAlignment = Alignment.Center,
) {
    Text(
        text = stringResource(if (isEditMode) Res.string.action_done else Res.string.profile_manage_profiles),
        style = MaterialTheme.typography.bodyLarge.copy(fontSize = size),
        color = if (isEditMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f),
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
    )
}

/** Where everything on the page goes, from the size of the window or of the half it is in. */
internal class OrbPlaces(
    /** The middle of each orb. */
    val centers: List<DpOffset>,
    /** The room of an orb at its largest. */
    val orbBox: Dp,
    /** How much larger than its usual size the lit orb is. */
    val focusScale: Float,
    val itemWidth: Dp,
    val nameGap: Dp,
    val nameSize: Dp,
    val titleTop: Dp,
    val titleSize: Dp,
    val manageTop: Dp,
    val manageSize: Dp,
)

internal fun orbPlaces(count: Int, width: Dp, height: Dp, top: Dp, bottom: Dp, fontScale: Float, managed: Boolean): OrbPlaces {
    val n = count.coerceAtLeast(1)
    val tall = width < height * 0.9f
    val square = !tall && width < height * 1.3f
    val unit = when {
        tall -> minOf(width / 400f, height / 800f)
        square -> width / 1350f
        else -> minOf(width / 1920f, height / 1080f)
    }.value
    val text = fontScale.coerceAtMost(1.6f) // the title and the button give way before the orbs do
    val titleSize = if (tall) (34 * unit).coerceIn(24f, 48f).dp else (64 * unit).coerceIn(24f, 64f).dp
    val nameSize = if (tall) (19 * unit).coerceIn(15f, 26f).dp else (34 * unit).coerceIn(15f, 30f).dp
    val manageSize = if (tall) (17 * unit).coerceIn(15f, 22f).dp else (26 * unit).coerceIn(15f, 24f).dp
    val nameLine = nameSize * 1.35f * NameScale * fontScale
    // Below the back button, which has the corner.
    val titleTop = maxOf(height * if (tall) 0.16f else 0.155f, top + 60.dp).coerceAtMost(if (tall) height else maxOf(height * 0.155f, top + 12.dp))
    val titleEnd = titleTop + titleSize * 1.3f * text
    val manageTop = if (managed) minOf(height * if (tall) 0.9f else 0.885f, height - bottom - 56.dp) else height - 4.dp
    val clear = if (tall && managed) 24.dp else 0.dp // between the last name and the button
    val room = manageTop - clear - titleEnd
    val focusScale = if (tall) 1.1f else 1.22f
    // Two in a row on a phone, four on an unfolded screen with more people than that, so that nobody is on the crease.
    val columns = if (tall) minOf(2, n) else if (square && n > 4) 4 else n
    val rows = (n + columns - 1) / columns
    val step = room / rows
    val gap = 0.13f // between an orb at its largest and its name, as a share of its size
    val fitting = (step - nameLine - if (rows > 1) 22.dp else 10.dp) / (focusScale + gap)
    val wanted = when {
        tall -> (132 * unit).dp
        square -> width / 6.2f
        else -> (250 * unit).dp
    }
    val across = if (tall) (width - 32.dp) / 2 / 1.25f else (width - 32.dp) / ((columns - 1) * 1.5f + focusScale + 0.2f)
    val size = minOf(wanted.coerceAtMost(200.dp), fitting, across).coerceAtLeast(40.dp)
    val block = size * (focusScale + gap) + nameLine
    val centers = List(n) { index ->
        val row = index / columns
        val inRow = minOf(columns, n - row * columns)
        val alone = tall && (columns == 1 || index == n - 1 && n % 2 == 1)
        val x = when {
            alone -> width / 2
            tall -> width * if (index % 2 == 0) 0.28f else 0.72f
            else -> width / 2 + size * 1.5f * (index % columns - (inRow - 1) / 2f - if (rows > 1 && inRow % 2 == 1) 0.5f else 0f)
        }
        // The rows share the room between the question and the button, or stand where they are drawn if that fits.
        val shared = titleEnd + step * row + (step - block) / 2 + size * focusScale / 2
        val drawn = height * when {
            !tall -> 0.53f
            rows == 1 -> 0.45f
            else -> if (row == 0) 0.4f else 0.66f
        }
        val above = drawn - size * focusScale / 2
        val below = drawn + block - size * focusScale / 2
        val fits = (tall && rows <= 2 || rows == 1) && above >= titleEnd + step * row * 0.8f + 4.dp && below <= titleEnd + step * (row + 1) + step * 0.2f && below <= manageTop - clear
        DpOffset(x, if (fits) drawn else shared)
    }
    return OrbPlaces(
        centers = if (count == 0) emptyList() else centers,
        orbBox = size * focusScale,
        focusScale = focusScale,
        itemWidth = size * if (tall) 1.5f else 1.46f,
        nameGap = size * gap,
        nameSize = nameSize,
        titleTop = titleTop,
        titleSize = titleSize,
        manageTop = manageTop,
        manageSize = manageSize,
    )
}

/** The light behind the lit orb. It moves there and changes its colour; nothing else on the page is redrawn for it. */
private class PickerLight {
    var page: LayoutCoordinates? = null

    /** The middle of the lit orb in the page; the light sets off from where it is. */
    var target by mutableStateOf<Offset?>(null)
}

@Composable
private fun LitBy(light: PickerLight, pane: Array<LayoutCoordinates?>, center: DpOffset, index: Int) {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    LaunchedEffect(center, index, rtl) {
        withFrameNanos { }
        val page = light.page?.takeIf { it.isAttached } ?: return@LaunchedEffect
        val from = pane[0]?.takeIf { it.isAttached } ?: return@LaunchedEffect
        val x = with(density) { center.x.toPx() }
        light.target = page.localPositionOf(from, Offset(if (rtl) from.size.width - x else x, with(density) { center.y.toPx() }))
    }
}

@Composable
private fun Modifier.pickerLight(light: PickerLight, color: Color?, background: Color, paper: Boolean, shown: () -> Float): Modifier {
    val bright = background.luminance() > 0.5f
    val sheet = paperOf(background)
    val target = light.target
    val at = animateOffsetAsState(target ?: Offset.Zero, if (target == null) snap() else OrbSpringOffset, label = "profile_light_at")
    val tint = animateColorAsState(color ?: Color.Transparent, tween(260), label = "profile_light_color")
    return drawBehind {
        val opacity = shown()
        if (paper) drawRect(sheet, alpha = opacity)
        if (color == null || light.target == null) return@drawBehind
        val reach = maxOf(size.width, size.height) * 1.06f
        val c = tint.value
        // Towards black on dark paper; on a light page the same light is a pale wash.
        val near = if (bright) lerp(c, Color.White, 0.5f) else lerp(c, Color.Black, 0.18f)
        val mid = if (bright) lerp(c, Color.White, 0.74f) else lerp(c, Color.Black, 0.58f)
        val center = at.value + Offset(0f, size.minDimension * 0.05f)
        drawRect(
            Brush.radialGradient(
                0f to near,
                0.26f to mid,
                0.52f to mid.copy(alpha = 0.3f),
                0.7f to mid.copy(alpha = 0f),
                center = center,
                radius = reach,
            ),
            alpha = 0.9f * opacity * if (paper) 1f else 0.5f,
        )
        val floor = size.height * 0.58f
        drawRect(
            Brush.verticalGradient(0f to sheet.copy(alpha = 0f), 0.75f to sheet.copy(alpha = 0.8f), startY = floor, endY = size.height),
            topLeft = Offset(0f, floor),
            alpha = opacity,
        )
    }
}

/** Book: everything but the brand mark in the end pane. Tabletop: the buttons in the bottom pane. Only while the screen is bent. */
private enum class FoldArrangement { Book, Tabletop }

@Composable
@ReadOnlyComposable
private fun foldArrangement(): FoldArrangement? {
    val posture = LocalFoldPosture.current?.takeIf { it.isHalfOpened } ?: return null
    return if (posture.orientation == FoldPosture.Orientation.Vertical) FoldArrangement.Book else FoldArrangement.Tabletop
}

/** Settles in half a second with a little life. */
private val OrbSpring = spring<Float>(0.82f, 121f)
private val OrbSpringOffset = spring<Offset>(1f, 121f)
private const val RestScale = 0.84f
private const val NameScale = 1.1f

/** The same progress, or its end as soon as a touch asks for it. */
private fun State<Float>.orAtOnce(handoff: LaunchHandoff?): State<Float> = object : State<Float> {
    override val value get() = if (handoff?.hurried == true) 1f else this@orAtOnce.value
}
