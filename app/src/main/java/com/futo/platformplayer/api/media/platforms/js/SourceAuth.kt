package com.futo.platformplayer.api.media.platforms.js

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class SourceAuth(val cookieMap: HashMap<String, HashMap<String, String>>? = null, val headers: Map<String, Map<String, String>> = mapOf(), val userAgent: String? = null, val cookieSourceSeen: Map<String, Map<String, String>> = mapOf(), val credentials: Map<String, String> = mapOf()) {
    override fun toString(): String {
        return "SourceAuth(credentials=redacted)";
    }

    fun toEncrypted(): String{
        return SourceEncrypted.fromDecrypted { serialize() }.toJson();
    }

    private fun serialize(): String {
        return Json.encodeToString(SerializedAuth(cookieMap, headers, userAgent, cookieSourceSeen, credentials));
    }

    companion object {
        val TAG = "SourceAuth";
        private val _json = Json { ignoreUnknownKeys = true };

        fun fromEncrypted(encrypted: String?): SourceAuth? {
            return SourceEncrypted.decryptEncrypted(encrypted) { deserialize(it) };
        }

        private fun deserialize(str: String): SourceAuth {
            val data = _json.decodeFromString<SerializedAuth>(str);
            return SourceAuth(data.cookieMap, data.headers, data.userAgent, data.cookieSourceSeen, data.credentials);
        }
    }

    @Serializable
    data class SerializedAuth(val cookieMap: HashMap<String, HashMap<String, String>>?,
                              val headers: Map<String, Map<String, String>> = mapOf(),
                              val userAgent: String? = null,
                              val cookieSourceSeen: Map<String, Map<String, String>> = mapOf(),
                              val credentials: Map<String, String> = mapOf())
}