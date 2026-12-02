package org.jellyfin.mobile.sessionbrowser.page

import android.content.Context
import org.jellyfin.mobile.R
import org.jellyfin.mobile.sessionbrowser.LibraryItemAction
import org.jellyfin.mobile.sessionbrowser.LibraryPageElement
import org.jellyfin.mobile.sessionbrowser.LibraryRoute
import org.jellyfin.mobile.sessionbrowser.libraryPage
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userViewsApi
import org.jellyfin.sdk.model.api.CollectionType

/**
 * The tabs of Android Auto (at most 4, each with its icon): Home, Music, Audiobooks and Playlists, those the user has.
 */
val RootLibraryPage = { context: Context, api: ApiClient ->
    libraryPage<LibraryRoute.Root>(grid = true) { _, offset, limit ->
        val views = api.userViewsApi.getUserViews().content.items
        val music = views.firstOrNull { it.collectionType == CollectionType.MUSIC }
        val books = views.firstOrNull { it.collectionType == CollectionType.BOOKS }
        val playlists = views.firstOrNull { it.collectionType == CollectionType.PLAYLISTS }

        buildList {
            add(
                LibraryPageElement.Item(
                    title = context.getString(R.string.media_service_car_tab_home),
                    iconRes = R.drawable.ic_car_home,
                    action = LibraryItemAction.Navigate(LibraryRoute.Home),
                ),
            )
            if (music != null) {
                add(
                    LibraryPageElement.Item(
                        title = music.name ?: context.getString(R.string.media_service_car_tab_music),
                        iconRes = R.drawable.ic_car_music,
                        action = LibraryItemAction.Navigate(LibraryRoute.Library(music.id, music.collectionType)),
                    ),
                )
            }
            if (books != null) {
                add(
                    LibraryPageElement.Item(
                        title = books.name ?: context.getString(R.string.media_service_car_section_audiobooks),
                        iconRes = R.drawable.ic_audiobooks,
                        action = LibraryItemAction.Navigate(LibraryRoute.Library(books.id, books.collectionType)),
                    ),
                )
            }
            if (playlists != null) {
                add(
                    LibraryPageElement.Item(
                        title = playlists.name ?: context.getString(R.string.media_service_car_section_playlists),
                        iconRes = R.drawable.ic_playlist,
                        action = LibraryItemAction.Navigate(LibraryRoute.Playlists),
                    ),
                )
            }
        }.drop(offset).take(limit)
    }
}
