package com.nuvio.app.features.cloud

import com.nuvio.app.features.debrid.DebridProviders
import com.nuvio.app.features.debrid.PremiumizeApiClient
import com.nuvio.app.features.debrid.PremiumizeCloudFileDto
import com.nuvio.app.features.debrid.PremiumizeTransferDto
import kotlinx.coroutines.CancellationException

internal class PremiumizeCloudLibraryProviderApi : CloudLibraryProviderApi {
    override val provider = DebridProviders.Premiumize

    override suspend fun listItems(apiKey: String): Result<List<CloudLibraryItem>> =
        runCatching {
            val response = PremiumizeApiClient.listAllItems(apiKey)
            if (!response.isSuccessful || response.body?.status.equals("error", ignoreCase = true)) {
                throw IllegalStateException(response.body?.message ?: response.body?.code ?: response.rawBody.takeIf { it.isNotBlank() })
            }
            runningTransfers(apiKey) + premiumizeCloudItemsFromFiles(
                files = response.body?.files.orEmpty(),
                providerId = provider.id,
                providerName = provider.displayName,
            )
        }

    /** What is still on its way. The files are what matters, so it's no failure if these can't be had. */
    private suspend fun runningTransfers(apiKey: String): List<CloudLibraryItem> =
        try {
            PremiumizeApiClient.listTransfers(apiKey).body?.transfers.orEmpty().mapNotNull { it.toCloudLibraryItem() }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            emptyList()
        }

    override suspend fun resolvePlayback(
        apiKey: String,
        item: CloudLibraryItem,
        file: CloudLibraryFile,
    ): CloudLibraryPlaybackResult {
        if (!file.playable) return CloudLibraryPlaybackResult.NotPlayable
        file.playbackUrl?.takeIf { it.isNotBlank() }?.let { url ->
            return CloudLibraryPlaybackResult.Success(
                url = url,
                filename = file.name.takeIf { it.isNotBlank() },
                videoSizeBytes = file.sizeBytes,
            )
        }

        val fileId = file.id?.takeIf { it.isNotBlank() } ?: return CloudLibraryPlaybackResult.Failed()
        return try {
            val response = PremiumizeApiClient.itemDetails(apiKey = apiKey, itemId = fileId)
            if (!response.isSuccessful || response.body?.status.equals("error", ignoreCase = true)) {
                return CloudLibraryPlaybackResult.Failed(response.body?.message ?: response.body?.code, fileOnly = cloudFileRefused(response.status))
            }
            val url = response.body?.link?.takeIf { it.isNotBlank() }
                ?: return CloudLibraryPlaybackResult.Failed(fileOnly = true)
            CloudLibraryPlaybackResult.Success(
                url = url,
                filename = response.body.name?.takeIf { it.isNotBlank() } ?: file.name.takeIf { it.isNotBlank() },
                videoSizeBytes = response.body.size ?: file.sizeBytes,
            )
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            CloudLibraryPlaybackResult.Failed(error.message)
        }
    }
}

/** Null once the transfer has finished, because its files are listed by then. */
internal fun PremiumizeTransferDto.toCloudLibraryItem(): CloudLibraryItem? {
    val transferId = id?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (status?.lowercase() in setOf("finished", "seeding", "success")) return null
    return CloudLibraryItem(
        providerId = DebridProviders.Premiumize.id,
        providerName = DebridProviders.Premiumize.displayName,
        id = "transfer:$transferId",
        type = CloudLibraryItemType.File,
        name = name?.trim()?.takeIf { it.isNotBlank() } ?: transferId,
        status = status,
        progressFraction = progress?.toFloat()?.coerceIn(0f, 1f),
    )
}

internal fun premiumizeCloudItemsFromFiles(
    files: List<PremiumizeCloudFileDto>,
    providerId: String,
    providerName: String,
): List<CloudLibraryItem> {
    val mappedFiles = files.mapNotNull { it.toPremiumizeCloudFile() }
    val groups = mappedFiles.groupBy { file ->
        file.groupKey
    }
    return groups.values
        .mapNotNull { group ->
            val first = group.firstOrNull() ?: return@mapNotNull null
            val cloudFiles = group
                .map { it.file }
                .sortedWith(compareBy<CloudLibraryFile> { !it.playable }.thenBy { it.name.lowercase() })
            val size = cloudFiles
                .mapNotNull { it.sizeBytes }
                .takeIf { it.isNotEmpty() }
                ?.sum()
            CloudLibraryItem(
                providerId = providerId,
                providerName = providerName,
                id = first.itemId,
                type = CloudLibraryItemType.File,
                name = first.itemName,
                status = "Ready",
                sizeBytes = size,
                files = cloudFiles,
            )
        }
        .sortedBy { it.name.lowercase() }
}

private data class PremiumizeMappedCloudFile(
    val groupKey: String,
    val itemId: String,
    val itemName: String,
    val file: CloudLibraryFile,
)

private fun PremiumizeCloudFileDto.toPremiumizeCloudFile(): PremiumizeMappedCloudFile? {
    val normalizedPath = path?.trim()?.trim('/')?.takeIf { it.isNotBlank() }
    val fileName = name?.trim()?.takeIf { it.isNotBlank() }
        ?: normalizedPath?.pathBasename()?.takeIf { it.isNotBlank() }
        ?: return null
    val fileId = id?.trim()?.takeIf { it.isNotBlank() }
    val playable = isPlayableCloudFile(name = fileName, mimeType = mimeType)
    val segments = normalizedPath
        ?.split('/')
        ?.map { it.trim() }
        ?.filter { it.isNotBlank() }
        .orEmpty()
    val topLevel = segments.firstOrNull()
    val isRootFile = segments.size <= 1
    val itemName = if (isRootFile) fileName else topLevel ?: fileName
    val itemId = if (isRootFile) {
        "file:${fileId ?: normalizedPath ?: fileName}"
    } else {
        "folder:${topLevel ?: itemName}"
    }
    val groupKey = if (isRootFile) itemId else "folder:${topLevel ?: itemName}"
    return PremiumizeMappedCloudFile(
        groupKey = groupKey,
        itemId = itemId,
        itemName = itemName,
        file = CloudLibraryFile(
            id = fileId,
            name = fileName,
            sizeBytes = size,
            mimeType = mimeType,
            playable = playable,
            playbackUrl = link?.takeIf { playable && it.isNotBlank() },
        ),
    )
}

private fun String.pathBasename(): String =
    substringAfterLast('/').substringAfterLast('\\')
