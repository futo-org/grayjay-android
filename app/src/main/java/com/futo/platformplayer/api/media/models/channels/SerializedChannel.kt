package com.futo.platformplayer.api.media.models.channels

import com.futo.platformplayer.api.media.IPlatformClient
import com.futo.platformplayer.api.media.PlatformID
import com.futo.platformplayer.api.media.Serializer
import com.futo.platformplayer.api.media.models.contents.IPlatformContent
import com.futo.platformplayer.api.media.structures.IPager
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@kotlinx.serialization.Serializable
class SerializedChannel(
    override val id: PlatformID,
    override val name: String,
    override val thumbnail: String?,
    override val banner: String?,
    override val subscribers: Long,
    override val description: String?,
    override val url: String,
    override val links: Map<String, String>,
    override val urlAlternatives: List<String> = listOf()
) : IPlatformChannel {

    fun toJson(): String {
        return Json.encodeToString(this);
    }

    fun fromJson(str: String): SerializedChannel {
        return Serializer.json.decodeFromString<SerializedChannel>(str);
    }
    fun fromJsonArray(str: String): Array<SerializedChannel> {
        return Serializer.json.decodeFromString<Array<SerializedChannel>>(str);
    }

    override fun getContents(client: IPlatformClient): IPager<IPlatformContent> {
        TODO("Not yet implemented")
    }

    fun isSameUrl(url: String): Boolean {
        return this.url == url || urlAlternatives.contains(url) || isSameRumbleChannel(this.url, url);
    }

    companion object {
        private val REGEX_RUMBLE_CHANNEL = Regex("^(https?://(?:www\\.)?rumble\\.com/(?:c|user)/[^/?#]+)/?(?:[?#].*)?$", RegexOption.IGNORE_CASE);

        /**
         * Rumble adds tracking parameters to channel links depending on the page they are found on (eg. search),
         * without removing these the same channel is not recognized elsewhere.
         */
        fun normalizeUrl(url: String): String {
            return REGEX_RUMBLE_CHANNEL.find(url)?.groupValues?.get(1) ?: url;
        }

        //Rumble channel names are case insensitive
        private fun isSameRumbleChannel(url: String, other: String): Boolean {
            val channel = REGEX_RUMBLE_CHANNEL.find(url)?.groupValues?.get(1) ?: return false;
            return channel.equals(REGEX_RUMBLE_CHANNEL.find(other)?.groupValues?.get(1), true);
        }

        private fun normalizeId(channel: IPlatformChannel): PlatformID {
            val id = channel.id;
            if(normalizeUrl(channel.url) == channel.url || id.value?.contains('?') != true)
                return id;
            return PlatformID(id.platform, id.value.substringBefore('?'), id.pluginId, id.claimType, id.claimFieldType);
        }

        fun fromChannel(channel: IPlatformChannel): SerializedChannel {
            return SerializedChannel(
                normalizeId(channel),
                channel.name,
                channel.thumbnail,
                channel.banner,
                channel.subscribers,
                channel.description,
                normalizeUrl(channel.url),
                channel.links,
                channel.urlAlternatives
            );
        }
    }
}