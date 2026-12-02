package org.jellyfin.mobile.sessionbrowser.page

import android.content.Context
import org.jellyfin.mobile.R
import org.jellyfin.mobile.sessionbrowser.LibraryItemAction
import org.jellyfin.mobile.sessionbrowser.LibraryPageElement
import org.jellyfin.mobile.sessionbrowser.LibraryRoute
import org.jellyfin.mobile.sessionbrowser.libraryPage
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.instantMixApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.userViewsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.SortOrder
import timber.log.Timber
import java.util.UUID

private const val HOME_ROW = 8
private const val MIXES = 4
private const val MIX_SIZE = 40
private const val SHUFFLE_SIZE = 40

private val IMAGES = listOf(ImageType.PRIMARY)

/** The music library of the user (the first one). */
internal suspend fun ApiClient.musicLibraryId(): UUID? =
    userViewsApi.getUserViews().content.items.firstOrNull { it.collectionType == CollectionType.MUSIC }?.id

/** The songs heard lately, the last one first. */
private suspend fun ApiClient.recentSongs(libraryId: UUID?, limit: Int): List<BaseItemDto> = itemsApi.getItems(
    parentId = libraryId,
    includeItemTypes = listOf(BaseItemKind.AUDIO),
    filters = listOf(ItemFilter.IS_PLAYED),
    sortBy = listOf(ItemSortBy.DATE_PLAYED),
    sortOrder = listOf(SortOrder.DESCENDING),
    recursive = true,
    imageTypeLimit = 1,
    enableImageTypes = IMAGES,
    limit = limit,
).content.items

/** A row of the home page, only when it has something (and never failing the whole page). */
private suspend fun MutableList<LibraryPageElement>.addGroup(title: String, items: suspend () -> List<LibraryPageElement.Item>) {
    val list = runCatching { items() }.onFailure { Timber.w(it, "Android Auto: row %s failed", title) }.getOrNull()
    if (!list.isNullOrEmpty()) add(LibraryPageElement.Group(title, list))
}

/**
 * The first tab in the car: what was left halfway, mixes of the artists heard lately (one touch plays them), the songs
 * heard lately and the new albums. Big pictures, few rows: made to choose at a glance.
 */
val HomeLibraryPage = { context: Context, api: ApiClient ->
    libraryPage<LibraryRoute.Home>(grid = true, paged = false) { _, _, _ ->
        val musicId = runCatching { api.musicLibraryId() }.getOrNull()
        val recent = runCatching { api.recentSongs(musicId, 40) }.getOrDefault(emptyList())

        buildList {
            addGroup(context.getString(R.string.media_service_car_section_continue)) {
                api.itemsApi.getResumeItems(
                    mediaTypes = listOf(MediaType.AUDIO),
                    imageTypeLimit = 1,
                    enableImageTypes = IMAGES,
                    limit = HOME_ROW,
                ).content.items.map { item ->
                    // Each one goes on by itself (a book, or the song where it was left)
                    LibraryPageElement.baseItem(api, item, playRoute = LibraryRoute.Single(item.id))
                }
            }

            addGroup(context.getString(R.string.media_service_car_section_mixes)) {
                buildList {
                    if (musicId != null) {
                        add(
                            LibraryPageElement.Item(
                                title = context.getString(R.string.media_service_car_shuffle),
                                iconRes = R.drawable.ic_car_shuffle,
                                action = LibraryItemAction.PlayAll(LibraryRoute.Shuffle(musicId)),
                            ),
                        )
                    }
                    recent.flatMap { it.albumArtists.orEmpty() }
                        .distinctBy { it.id }
                        .take(MIXES)
                        .forEach { artist ->
                            add(
                                LibraryPageElement.Item(
                                    title = context.getString(R.string.media_service_car_mix, artist.name.orEmpty()),
                                    image = LibraryPageElement.imageOf(api, artist.id),
                                    iconRes = R.drawable.ic_car_mix,
                                    action = LibraryItemAction.PlayAll(LibraryRoute.Mix(artist.id)),
                                ),
                            )
                        }
                }
            }

            addGroup(context.getString(R.string.media_service_car_section_recents)) {
                recent.take(HOME_ROW).map { item ->
                    LibraryPageElement.baseItem(api, item, playRoute = LibraryRoute.Recent(musicId))
                }
            }

            if (musicId != null) {
                addGroup(context.getString(R.string.media_service_car_section_new_albums)) {
                    latest(api, musicId, BaseItemKind.MUSIC_ALBUM, 0, HOME_ROW).map { album ->
                        LibraryPageElement.baseItem(api, album, action = LibraryItemAction.Navigate(LibraryRoute.Album(album.id)))
                    }
                }
            }
        }
    }
}

private suspend fun latest(api: ApiClient, libraryId: UUID, type: BaseItemKind, offset: Int, limit: Int) = api.itemsApi.getItems(
    parentId = libraryId,
    includeItemTypes = listOf(type),
    sortBy = listOf(ItemSortBy.DATE_CREATED),
    sortOrder = listOf(SortOrder.DESCENDING),
    recursive = true,
    imageTypeLimit = 1,
    enableImageTypes = IMAGES,
    startIndex = offset,
    limit = limit,
).content.items

/** The songs and audiobooks left halfway: each one goes on by itself from where it was. */
val ResumeLibraryPage = { api: ApiClient ->
    libraryPage<LibraryRoute.Resume>(grid = true) { route, offset, limit ->
        api.itemsApi.getResumeItems(
            parentId = route.libraryId,
            mediaTypes = listOf(MediaType.AUDIO),
            imageTypeLimit = 1,
            enableImageTypes = IMAGES,
            startIndex = offset,
            limit = limit,
        ).content.items.map { item ->
            LibraryPageElement.baseItem(api, item, playRoute = LibraryRoute.Single(item.id))
        }
    }
}

/** One item alone (the queue of an audiobook). */
val SingleLibraryPage = { api: ApiClient ->
    libraryPage<LibraryRoute.Single>(paged = false) { route, _, _ ->
        val item = api.userLibraryApi.getItem(itemId = route.itemId).content
        listOf(LibraryPageElement.baseItem(api, item))
    }
}

/** The instant mix of an artist: songs like theirs, theirs among them. */
val MixLibraryPage = { api: ApiClient ->
    libraryPage<LibraryRoute.Mix>(paged = false) { route, _, _ ->
        api.instantMixApi.getInstantMixFromItem(
            itemId = route.itemId,
            limit = MIX_SIZE,
            imageTypeLimit = 1,
            enableImageTypes = IMAGES,
        ).content.items.map { LibraryPageElement.baseItem(api, it) }
    }
}

/** Songs of the library in random order. */
val ShuffleLibraryPage = { api: ApiClient ->
    libraryPage<LibraryRoute.Shuffle>(paged = false) { route, _, _ ->
        api.itemsApi.getItems(
            parentId = route.libraryId,
            includeItemTypes = listOf(BaseItemKind.AUDIO),
            sortBy = listOf(ItemSortBy.RANDOM),
            recursive = true,
            imageTypeLimit = 1,
            enableImageTypes = IMAGES,
            limit = SHUFFLE_SIZE,
        ).content.items.map { LibraryPageElement.baseItem(api, it) }
    }
}

/** The albums added last. */
val LatestAlbumsLibraryPage = { api: ApiClient ->
    libraryPage<LibraryRoute.LatestAlbums>(grid = true) { route, offset, limit ->
        latest(api, route.libraryId, BaseItemKind.MUSIC_ALBUM, offset, limit).map { album ->
            LibraryPageElement.baseItem(api, album, action = LibraryItemAction.Navigate(LibraryRoute.Album(album.id)))
        }
    }
}

/** The audiobooks added last. */
val LatestBooksLibraryPage = { api: ApiClient ->
    libraryPage<LibraryRoute.LatestBooks>(grid = true) { route, offset, limit ->
        latest(api, route.libraryId, BaseItemKind.AUDIO_BOOK, offset, limit).map { LibraryPageElement.baseItem(api, it) }
    }
}
