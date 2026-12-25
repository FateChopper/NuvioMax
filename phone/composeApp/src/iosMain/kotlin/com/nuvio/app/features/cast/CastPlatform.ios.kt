package com.nuvio.app.features.cast

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

actual object CastPlatform {
    actual val available: Boolean = false
    actual fun devices(): Flow<List<CastDevice>> = emptyFlow()
    actual fun connect(device: CastDevice): CastSession = error("Casting is not available here")
}
