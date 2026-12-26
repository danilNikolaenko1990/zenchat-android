package de.danil.zenchat.core

import org.drinkless.tdlib.TdApi

/** Stops of the cache size slider, in MB; the last one, 0, is "no limit". */
val CACHE_LIMITS_MB = listOf(500, 1024, 2048, 3072, 5120, 10240, 20480, 0)

/** How long media stay on the phone, in days; 0 is "always". */
val KEEP_MEDIA_DAYS = listOf(1 to "1 день", 3 to "3 дня", 7 to "Неделя", 30 to "Месяц", 0 to "Всегда")

fun cacheLimitLabel(mb: Int): String = if (mb <= 0) "без ограничения" else fileSizeText(mb * 1_048_576L)

/** The slider's stop for a saved limit (the nearest bigger one, if the list has changed since). */
fun cacheLimitStep(mb: Int): Int =
    if (mb <= 0) CACHE_LIMITS_MB.lastIndex else CACHE_LIMITS_MB.indexOfFirst { it >= mb }.takeIf { it >= 0 } ?: CACHE_LIMITS_MB.lastIndex

/** Bytes on the phone: photos, videos and files, which the limits are about, and small things that always stay. */
data class CacheUsage(val media: Long, val service: Long) {
    val total get() = media + service
}

/** Avatars, stickers and previews are small, needed all the time, and never deleted by the limits (TDLib's rule). */
private fun isService(type: TdApi.FileType?) = type is TdApi.FileTypeThumbnail || type is TdApi.FileTypeProfilePhoto ||
    type is TdApi.FileTypeSticker || type is TdApi.FileTypeWallpaper || type is TdApi.FileTypeNotificationSound

fun cacheUsage(s: TdApi.StorageStatistics): CacheUsage {
    val types = s.byChat.orEmpty().flatMap { it.byFileType.orEmpty().toList() }
    val (service, media) = types.partition { isService(it.fileType) }
    return CacheUsage(media.sumOf { it.size }, service.sumOf { it.size })
}

/**
 * TDLib's cleanup for the chosen limits: files older than [days] go, then the oldest ones until the rest fits into
 * [limitMb]; null when there is nothing to limit. No limit is written out: TDLib takes -1 for its own small defaults.
 */
fun cleanupRequest(limitMb: Int, days: Int): TdApi.OptimizeStorage? {
    if (limitMb <= 0 && days <= 0) return null
    return TdApi.OptimizeStorage(
        if (limitMb > 0) limitMb * 1_048_576L else Long.MAX_VALUE / 2,
        if (days > 0) days * 86_400 else Int.MAX_VALUE,
        Int.MAX_VALUE,
        10 * 60, // what has just been downloaded is probably on the screen
        emptyArray(), LongArray(0), LongArray(0), false, 0,
    )
}

/** Everything, avatars and stickers too (except what is being downloaded right now): it all comes back when needed. */
fun clearAllRequest() = TdApi.OptimizeStorage(
    0, 0, 0, 30,
    arrayOf(
        TdApi.FileTypeAnimation(), TdApi.FileTypeAudio(), TdApi.FileTypeDocument(), TdApi.FileTypeLivePhotoVideo(),
        TdApi.FileTypeNotificationSound(), TdApi.FileTypePhoto(), TdApi.FileTypePhotoStory(), TdApi.FileTypeProfilePhoto(),
        TdApi.FileTypeSticker(), TdApi.FileTypeThumbnail(), TdApi.FileTypeUnknown(), TdApi.FileTypeVideo(),
        TdApi.FileTypeVideoNote(), TdApi.FileTypeVideoStory(), TdApi.FileTypeVoiceNote(), TdApi.FileTypeWallpaper(),
    ),
    LongArray(0), LongArray(0), false, 0,
)
