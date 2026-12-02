package org.jellyfin.mobile.sessionbrowser.page

import android.content.Context
import java.text.Normalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import org.jellyfin.mobile.R
import org.jellyfin.mobile.sessionbrowser.LibraryItemAction
import org.jellyfin.mobile.sessionbrowser.LibraryPageElement
import org.jellyfin.mobile.sessionbrowser.LibraryRoute
import org.jellyfin.mobile.sessionbrowser.libraryPage
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemSortBy

private suspend fun search(
    api: ApiClient,
    query: String,
    itemTypes: Collection<BaseItemKind>,
) = withContext(Dispatchers.IO) {
    async {
        api.itemsApi.getItems(
            searchTerm = query,
            imageTypeLimit = 1,
            enableImageTypes = listOf(ImageType.PRIMARY),
            limit = 50,
            includeItemTypes = itemTypes,
            recursive = true,
        )
    }
}

val SearchLibraryPage = { context: Context, api: ApiClient ->
    libraryPage<LibraryRoute.Search>(grid = true, paged = false) { route, _, _ ->
        if (route.query.isNullOrBlank()) return@libraryPage emptyList()

        val (songs, playlists, albums, artists, audioBooks) = listOf(
            search(api, route.query, setOf(BaseItemKind.AUDIO)) to { item: BaseItemDto ->
                LibraryPageElement.baseItem(api, item)
            },
            search(api, route.query, setOf(BaseItemKind.PLAYLIST)) to { item: BaseItemDto ->
                LibraryPageElement.baseItem(api, item, action = LibraryItemAction.Navigate(LibraryRoute.Playlist(item.id)))
            },
            search(api, route.query, setOf(BaseItemKind.MUSIC_ALBUM)) to { item: BaseItemDto ->
                LibraryPageElement.baseItem(api, item, action = LibraryItemAction.Navigate(LibraryRoute.Album(item.id)))
            },
            search(api, route.query, setOf(BaseItemKind.MUSIC_ARTIST)) to { item: BaseItemDto ->
                LibraryPageElement.baseItem(api, item, action = LibraryItemAction.Navigate(LibraryRoute.Artist(item.id)))
            },
            search(api, route.query, setOf(BaseItemKind.AUDIO_BOOK)) to { item: BaseItemDto ->
                LibraryPageElement.baseItem(api, item, action = LibraryItemAction.Play(item))
            },
        ).map { (deferred, mapper) ->
            deferred.await().content.items.map(mapper)
        }

        // "Play Shakira": the songs of the artist with that name come first (in random order), before the songs that
        // only have the word in their title; an artist that merely resembles the words is used only without songs
        fun normalized(text: String?) = Normalizer.normalize(text.orEmpty(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").lowercase().trim()
        val exactArtist = artists.firstOrNull { normalized(it.title) == normalized(route.query) }
        val artist = exactArtist ?: artists.firstOrNull()?.takeIf { songs.isEmpty() }
        val artistRoute = (artist?.action as? LibraryItemAction.Navigate)?.route as? LibraryRoute.Artist
        val artistSongs = artistRoute?.let {
            api.itemsApi.getItems(
                artistIds = listOf(it.artistId),
                includeItemTypes = listOf(BaseItemKind.AUDIO),
                sortBy = listOf(ItemSortBy.RANDOM),
                recursive = true,
                imageTypeLimit = 1,
                enableImageTypes = listOf(ImageType.PRIMARY),
                limit = 50,
            ).content.items.map { LibraryPageElement.baseItem(api, it) }
        }.orEmpty()
        val playable = artistSongs + songs

        listOf(
            LibraryPageElement.Group(context.getString(R.string.media_service_car_section_songs), playable),
            LibraryPageElement.Group(context.getString(R.string.media_service_car_section_playlists), playlists),
            LibraryPageElement.Group(context.getString(R.string.media_service_car_section_albums), albums),
            LibraryPageElement.Group(context.getString(R.string.media_service_car_section_artists), artists),
            LibraryPageElement.Group(context.getString(R.string.media_service_car_section_audiobooks), audioBooks),
        )
    }
}
