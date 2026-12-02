package org.jellyfin.mobile.sessionbrowser.page

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.jellyfin.mobile.R
import org.jellyfin.mobile.sessionbrowser.LibraryItemAction
import org.jellyfin.mobile.sessionbrowser.LibraryPageElement
import org.jellyfin.mobile.sessionbrowser.LibraryRoute
import org.jellyfin.mobile.sessionbrowser.libraryPage
import org.jellyfin.sdk.model.api.CollectionType

/**
 * The tab of a library. Music: shuffle first (one touch), then the favorites, the new albums and the ways to look for
 * something. Audiobooks: going on with the book first, then the new ones and all of them.
 */
val UserViewLibraryPage = { context: Context ->
    libraryPage<LibraryRoute.Library> { route, offset, limit ->
        fun entry(@StringRes title: Int, @DrawableRes icon: Int, action: LibraryItemAction) =
            LibraryPageElement.Item(title = context.getString(title), iconRes = icon, action = action)

        fun nav(@StringRes title: Int, @DrawableRes icon: Int, to: LibraryRoute) = entry(title, icon, LibraryItemAction.Navigate(to))

        val id = route.libraryId
        when (route.collectionType) {
            CollectionType.MUSIC -> listOf(
                entry(R.string.media_service_car_shuffle, R.drawable.ic_car_shuffle, LibraryItemAction.PlayAll(LibraryRoute.Shuffle(id))),
                nav(R.string.media_service_car_section_favorites, R.drawable.ic_favorite, LibraryRoute.Favorites(id)),
                nav(R.string.media_service_car_section_new_albums, R.drawable.ic_album, LibraryRoute.LatestAlbums(id)),
                nav(R.string.media_service_car_section_albums, R.drawable.ic_album, LibraryRoute.AlbumsAlpha(id)),
                nav(R.string.media_service_car_section_artists, R.drawable.ic_artist, LibraryRoute.ArtistsAlpha(id)),
                nav(R.string.media_service_car_section_genres, R.drawable.ic_genres, LibraryRoute.Genres(id)),
                nav(R.string.media_service_car_section_recents, R.drawable.ic_recently_played, LibraryRoute.Recent(id)),
            )

            CollectionType.BOOKS -> listOf(
                nav(R.string.media_service_car_section_continue, R.drawable.ic_recently_played, LibraryRoute.Resume(id)),
                nav(R.string.media_service_car_section_new_books, R.drawable.ic_audiobooks, LibraryRoute.LatestBooks(id)),
                nav(R.string.media_service_car_section_all_books, R.drawable.ic_audiobooks, LibraryRoute.AudioBooksAlpha(id)),
                nav(R.string.media_service_car_section_favorites, R.drawable.ic_favorite, LibraryRoute.Favorites(id)),
            )

            else -> listOf(
                nav(R.string.media_service_car_section_favorites, R.drawable.ic_favorite, LibraryRoute.Favorites(id)),
                nav(R.string.media_service_car_section_recents, R.drawable.ic_recently_played, LibraryRoute.Recent(id)),
            )
        }.drop(offset).take(limit)
    }
}
