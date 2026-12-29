package com.nuvio.app.features.livetv

import com.nuvio.app.features.home.personal.countryName
import com.nuvio.app.features.home.personal.deviceCountry
import com.nuvio.app.foldable.FoldProfileStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Which country's channels come first, and how the page was left. Kept on this device. */
internal object LiveTvPlace {
    private const val CountryKey = "fold_live_tv_country"
    private const val EverywhereKey = "fold_live_tv_everywhere"
    private const val GuideKey = "fold_live_tv_opens_guide"

    private val mutableChosen by lazy { MutableStateFlow(FoldProfileStorage.load(CountryKey)) }

    /** The code of the country that someone chose. Null for the one the device is from. */
    val chosen: StateFlow<String?> get() = mutableChosen.asStateFlow()

    private val mutableEverywhere by lazy { MutableStateFlow(FoldProfileStorage.load(EverywhereKey) != null) }

    /** Whether "On now" shows the channels of every country. */
    val everywhere: StateFlow<Boolean> get() = mutableEverywhere.asStateFlow()

    /** Whether the guide was open when Live TV was left. */
    var opensGuide: Boolean
        get() = FoldProfileStorage.load(GuideKey) != null
        set(value) {
            if (value != opensGuide) FoldProfileStorage.save(GuideKey, if (value) "1" else null)
        }

    fun choose(code: String) {
        val own = code.takeIf { it != deviceCountry()?.code }
        FoldProfileStorage.save(CountryKey, own)
        mutableChosen.value = own
        showEverywhere(false)
    }

    fun showEverywhere(value: Boolean) {
        FoldProfileStorage.save(EverywhereKey, if (value) "1" else null)
        mutableEverywhere.value = value
    }

    /** Back to how a new phone has it, after a sign-out. */
    fun forget() {
        listOf(CountryKey, EverywhereKey, GuideKey).forEach { FoldProfileStorage.save(it, null) }
        mutableChosen.value = null
        mutableEverywhere.value = false
        forgetLiveTvPages()
    }

    /** The countries to choose from with their names, in the order of the app's language. */
    fun countries(): List<Pair<String, String>> = LiveTvCountry.codes.map { it to countryName(it) }.sortedBy { (_, name) -> name.plainWords() }
}
