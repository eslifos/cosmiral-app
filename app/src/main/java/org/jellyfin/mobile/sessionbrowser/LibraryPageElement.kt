package org.jellyfin.mobile.sessionbrowser

import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.core.net.toUri
import org.jellyfin.mobile.R
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import java.util.UUID

sealed interface LibraryPageElement {
    /**
     * A group of items displayed as a section within Android Auto.
     */
    data class Group(
        val title: String,
        val items: List<Item>,
    ) : LibraryPageElement

    /**
     * An item with custom metadata.
     *
     * @param playRoute the page whose items play after this one (its queue); the page it is on when null
     */
    data class Item(
        val title: String,
        val artist: String? = null,
        val album: String? = null,
        val image: Uri? = null,
        @DrawableRes val iconRes: Int? = null,
        val action: LibraryItemAction,
        val playRoute: LibraryRoute? = null,
    ) : LibraryPageElement

    companion object {
        fun baseItem(
            api: ApiClient,
            item: BaseItemDto,
            title: String = item.name.orEmpty(),
            artist: String? = item.artists?.joinToString()?.takeIf { it.isNotEmpty() } ?: item.albumArtist,
            album: String? = item.album,
            image: Uri? = item.getImage(api),
            @DrawableRes iconRes: Int? = R.drawable.ic_notification,
            action: LibraryItemAction = LibraryItemAction.Play(item),
            // An audiobook plays alone: at its end the car does not go on to another book
            playRoute: LibraryRoute? = if (item.type == BaseItemKind.AUDIO_BOOK) LibraryRoute.Single(item.id) else null,
        ): Item = Item(
            title = title,
            artist = artist,
            album = album,
            image = image,
            iconRes = iconRes,
            action = action,
            playRoute = playRoute,
        )

        /** The picture of an item by its id (an artist of a mix), without knowing if it has one. */
        fun imageOf(api: ApiClient, itemId: UUID): Uri =
            api.imageApi.getItemImageUrl(itemId = itemId, imageType = ImageType.PRIMARY, maxWidth = IMAGE_SIZE).toUri()

        private const val IMAGE_SIZE = 512

        private fun BaseItemDto.getImage(api: ApiClient): Uri? {
            val primaryImageTag = imageTags?.get(ImageType.PRIMARY)

            return when {
                primaryImageTag != null -> api.imageApi.getItemImageUrl(
                    itemId = id,
                    imageType = ImageType.PRIMARY,
                    tag = primaryImageTag,
                    maxWidth = IMAGE_SIZE,
                ).toUri()

                albumId != null && albumPrimaryImageTag != null -> api.imageApi.getItemImageUrl(
                    itemId = requireNotNull(albumId),
                    imageType = ImageType.PRIMARY,
                    tag = albumPrimaryImageTag,
                    maxWidth = IMAGE_SIZE,
                ).toUri()

                parentId != null && parentPrimaryImageTag != null -> api.imageApi.getItemImageUrl(
                    itemId = requireNotNull(parentId),
                    imageType = ImageType.PRIMARY,
                    tag = parentPrimaryImageTag,
                    maxWidth = IMAGE_SIZE,
                ).toUri()

                else -> null
            }
        }
    }
}
