package org.jellyfin.mobile.sessionbrowser

import org.jellyfin.sdk.model.api.BaseItemDto

sealed interface LibraryItemAction {
    data class Play(
        val item: BaseItemDto,
    ) : LibraryItemAction

    data class Navigate(val route: LibraryRoute) : LibraryItemAction

    /** One touch plays everything of a page (a mix, the shuffle of the music), from its start. */
    data class PlayAll(val route: LibraryRoute) : LibraryItemAction
}
