package org.jellyfin.mobile.notifications

import android.content.Context
import org.jellyfin.mobile.R
import org.json.JSONObject
import java.util.UUID

/** A notification of the server (Cosmiral/Notifications) and how it reads, like the bell of the web. */
data class NotificationText(
    val id: Long,
    val type: String,
    val unread: Boolean,
    val userName: String?,
    val deviceName: String?,
    val client: String?,
    val titles: List<String>,
    val targetId: UUID?,
) {
    fun title(context: Context): String = when (type) {
        FIRST_LOGIN -> context.getString(R.string.notification_first_login, userName ?: "?")
        NEW_DEVICE -> context.getString(R.string.notification_new_device, userName ?: "?")
        else -> if (titles.size == 1) {
            context.getString(R.string.notification_new_one, titles[0])
        } else {
            context.getString(R.string.notification_new_many, titles.size)
        }
    }

    fun detail(context: Context): String = when {
        type != NEW_CONTENT -> listOfNotNull(deviceName, client).filter { it.isNotBlank() }.joinToString(" · ")
        titles.size <= 1 -> ""
        else -> {
            val named = titles.take(NAMED_TITLES).joinToString(", ")
            val rest = titles.size - NAMED_TITLES
            if (rest > 0) "$named ${context.getString(R.string.notification_and_more, rest)}" else named
        }
    }

    companion object {
        const val NEW_CONTENT = "NewContent"
        const val FIRST_LOGIN = "FirstLogin"
        const val NEW_DEVICE = "NewDevice"
        private const val NAMED_TITLES = 3

        fun from(json: JSONObject): NotificationText {
            val items = json.optJSONArray("Items")
            val titles = (0 until (items?.length() ?: 0)).map { label(items!!.getJSONObject(it)) }
            val first = items?.optJSONObject(0)?.optString("Id")
            return NotificationText(
                id = json.optLong("Id"),
                type = json.optString("Type"),
                unread = json.optBoolean("Unread"),
                userName = json.optString("UserName").takeIf { it.isNotEmpty() && it != "null" },
                deviceName = json.optString("DeviceName").takeIf { it.isNotEmpty() && it != "null" },
                client = json.optString("Client").takeIf { it.isNotEmpty() && it != "null" },
                titles = titles,
                targetId = first?.let { runCatching { UUID.fromString(it) }.getOrNull() },
            )
        }

        /** An episode with its series and number ("Andor S01E05"), anything else by its name. */
        fun label(item: JSONObject): String {
            val series = item.optString("SeriesName").takeIf { it.isNotEmpty() && it != "null" }
            if (item.optString("Type") == "Episode" && series != null) {
                val season = item.optInt("ParentIndexNumber", -1)
                val episode = item.optInt("IndexNumber", -1)
                return if (season >= 0 && episode >= 0) "%s S%02dE%02d".format(series, season, episode) else series
            }
            return item.optString("Name")
        }
    }
}
