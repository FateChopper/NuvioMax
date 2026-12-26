package com.nuvio.app.foldable.bar

import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.foldable.FoldProfileStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The buttons the active profile chose for its navigation bar, in order: on this device only, and gone at sign-out. */
internal object BarButtonsRepository {
    private const val BaseKey = "fold_bar_buttons"
    private val mutableChosen = MutableStateFlow(BarButton.Default)
    private var profileId: Int? = null

    val chosen: StateFlow<List<BarButton>> = mutableChosen.asStateFlow()

    fun activate(profileId: Int) {
        if (this.profileId == profileId) return
        this.profileId = profileId
        mutableChosen.value = FoldProfileStorage.load(ProfileScopedKey.of(BaseKey, profileId))
            ?.split(',')
            ?.mapNotNull { name -> BarButton.entries.firstOrNull { it.name == name } }
            ?.takeIf { it.isNotEmpty() }
            ?: BarButton.Default
    }

    fun choose(buttons: List<BarButton>) {
        val profileId = profileId ?: return
        mutableChosen.value = buttons
        FoldProfileStorage.save(ProfileScopedKey.of(BaseKey, profileId), buttons.joinToString(",") { it.name }.takeIf { buttons != BarButton.Default })
    }

    fun forgetProfile(profileIndex: Int) {
        if (profileIndex == profileId) clearLocalState()
        FoldProfileStorage.save(ProfileScopedKey.of(BaseKey, profileIndex), null)
    }

    fun clearLocalState() {
        profileId = null
        mutableChosen.value = BarButton.Default
    }
}
