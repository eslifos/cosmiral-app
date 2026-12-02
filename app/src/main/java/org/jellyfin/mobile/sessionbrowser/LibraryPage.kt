package org.jellyfin.mobile.sessionbrowser

import kotlin.reflect.KClass

interface LibraryPage<R : LibraryRoute> {
    val route: KClass<R>
    val grid: Boolean

    /**
     * Whether the page itself honors offset and limit. A page that is not paged (the home rows, a search, a mix) gives
     * all its items at once, and the session cuts them to the page the car asks for.
     */
    val paged: Boolean

    suspend fun getContent(
        route: R,
        offset: Int,
        limit: Int,
    ): List<LibraryPageElement>
}

inline fun <reified T : LibraryRoute> libraryPage(
    grid: Boolean = false,
    paged: Boolean = true,
    crossinline getContent: suspend (route: T, offset: Int, limit: Int) -> List<LibraryPageElement>,
) = object : LibraryPage<T> {
    override val route = T::class
    override val grid = grid
    override val paged = paged
    override suspend fun getContent(route: T, offset: Int, limit: Int): List<LibraryPageElement> =
        getContent(route, offset, limit)
}
