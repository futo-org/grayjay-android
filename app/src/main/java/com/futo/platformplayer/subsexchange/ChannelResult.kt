package com.futo.platformplayer.subsexchange

import com.futo.platformplayer.api.media.models.channels.IPlatformChannel
import com.futo.platformplayer.api.media.models.contents.IPlatformContent
import com.futo.platformplayer.api.media.models.video.IPlatformVideo
import com.futo.platformplayer.api.media.models.video.SerializedPlatformContent
import com.futo.platformplayer.serializers.OffsetDateTimeNullableSerializer
import com.futo.platformplayer.serializers.OffsetDateTimeSerializer
import com.futo.platformplayer.serializers.OffsetDateTimeStringSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

@Serializable
class ChannelResult(
    @kotlinx.serialization.Serializable(with = OffsetDateTimeSerializer::class)
    @SerialName("dateTime")
    var dateTime: OffsetDateTime,
    @SerialName("channelUrl")
    var channelUrl: String,
    @SerialName("content")
    var content: List<SerializedPlatformContent>,
    @SerialName("channel")
    var channel: IPlatformChannel? = null
) {
    /**
     * Videos another client read from a channel RSS feed have neither a duration nor a channel thumbnail.
     * Older YouTube plugins gave those the last edit time as upload date, making old videos appear new.
     */
    fun hasUnreliableDates(): Boolean = content.any {
        it is IPlatformVideo && !it.isLive && it.duration <= 0 && it.author.thumbnail.isNullOrEmpty()
    }
}
