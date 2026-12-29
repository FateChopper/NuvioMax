package com.nuvio.app.features.aisearch

import com.nuvio.app.features.home.MetaPreview

/** A film or series the AI suggests. It may not exist: [AiSearchRepository] only shows those a source has. */
internal data class AiSuggestion(
    val title: String,
    val year: Int? = null,
    val isSeries: Boolean = false,
)

enum class AiSearchProblem {
    /** The phone's AI is busy, or gave no answer. */
    Unavailable,

    /** The model could not be fetched, or arrived damaged. */
    DownloadFailed,

    /** No room on the phone for the model. */
    NoSpace,
}

internal class AiSearchException(val problem: AiSearchProblem) : Exception(problem.name)

/** What the AI adds to a search. */
data class AiSearchUiState(
    /** What was searched; empty when nothing is. */
    val request: String = "",
    val isLoading: Boolean = false,
    /** The titles the large model came up with, the best first. */
    val titles: List<MetaPreview> = emptyList(),
    /** Titles of the user's add-ons that are about the same thing. */
    val alike: List<MetaPreview> = emptyList(),
)

/** Whether the phone's AI can be used yet. */
sealed interface AiSearchSetup {
    data object Checking : AiSearchSetup

    /** This phone has too little memory for the model, or a processor the engine doesn't support. */
    data object Unavailable : AiSearchSetup

    /** The model must be fetched once. [problem] is why the last try failed. */
    data class NeedsDownload(val problem: AiSearchProblem? = null) : AiSearchSetup

    data class Downloading(val percent: Int?) : AiSearchSetup

    data object Ready : AiSearchSetup
}
