package com.nuvio.app.core.poster

import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Shows a title's own poster when a poster service has none for it, is slow or is down. The own poster comes with the
 * request under [FALLBACK_URL_KEY], or else from [PosterOriginals].
 */
class CustomPosterFallbackInterceptor : Interceptor {

    companion object {
        const val FALLBACK_URL_KEY = "custom_poster_fallback_url"
        private val Patience = 12.seconds
    }

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val given = request.memoryCacheKeyExtras[FALLBACK_URL_KEY]?.takeIf { it.isNotBlank() }
        val url = request.data.toString()
        val original = PosterOriginals.of(url) ?: return chain.proceedOr(given)

        if (PosterOriginals.isUnavailable(url)) return chain.withRequest(request.showing(original)).proceed()
        val result = withTimeoutOrNull(Patience) { chain.proceed() }
        if (result != null && result !is ErrorResult) {
            PosterOriginals.loaded()
            return result
        }
        PosterOriginals.failed(url)
        return chain.withRequest(request.showing(original)).proceed()
    }

    /** For pictures that no poster service made, such as a missing backdrop. */
    private suspend fun Interceptor.Chain.proceedOr(fallback: String?): ImageResult {
        val result = proceed()
        return if (result is ErrorResult && fallback != null) withRequest(request.showing(fallback)).proceed() else result
    }

    private fun ImageRequest.showing(url: String): ImageRequest = newBuilder()
        .data(url)
        .memoryCacheKeyExtras(memoryCacheKeyExtras - FALLBACK_URL_KEY)
        .build()
}
