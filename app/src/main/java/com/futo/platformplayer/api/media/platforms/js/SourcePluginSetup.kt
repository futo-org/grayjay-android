package com.futo.platformplayer.api.media.platforms.js

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Serializable
class SourcePluginSetup(
    val description: String = "",
    val properties: List<SourcePluginConfig.Setting> = emptyList()
) {
    fun resolve(values: Map<String, String?>): HashMap<String, String?> {
        val result = hashMapOf<String, String?>();
        for (property in properties.filter { !it.type.equals("header", true) }) {
            val key = property.variableOrName;
            require(!result.containsKey(key)) { "Duplicate setup variable: $key" };
            val value = values[key] ?: property.default;
            require(!value.isNullOrBlank()) { "${property.name} is required" };
            result[key] = when (property.type.lowercase()) {
                "string" -> {
                    require(property.hasValidFormat(value)) {
                        "${property.name}: ${property.regexWarning?.takeIf { it.isNotBlank() } ?: "Incorrect format"}"
                    };
                    value;
                }
                "boolean" -> when (value.lowercase()) {
                    "true", "1" -> "true";
                    "false", "0" -> "false";
                    else -> throw IllegalArgumentException("${property.name} must be a Boolean");
                }
                "dropdown" -> {
                    val index = value.toIntOrNull();
                    require(index != null && index in property.options.orEmpty().indices) { "Select ${property.name}" };
                    index.toString();
                }
                else -> throw IllegalArgumentException("Unsupported setup type: ${property.type}");
            };
        }
        return result;
    }

    fun resolveUrls(config: JsonObject, values: Map<String, String?>): JsonObject {
        fun replace(value: String): String {
            val resolved = Regex("\\{\\{setup:([^{}]+)\\}\\}").replace(value) { match ->
                requireNotNull(values[match.groupValues[1]]) { "Unknown setup variable: ${match.groupValues[1]}" }
            };
            require(!resolved.contains("{{setup:")) { "Unresolved setup variable in URL" };
            return resolved;
        }
        fun strings(value: JsonElement): JsonElement = when (value) {
            is JsonArray -> JsonArray(value.map { strings(it) });
            is JsonPrimitive -> if (value.isString) JsonPrimitive(replace(value.content)) else value;
            else -> value;
        };
        val fields = config.toMutableMap();
        fields["allowUrls"]?.let { fields["allowUrls"] = strings(it) };
        (fields["authentication"] as? JsonObject)?.let { auth ->
            val resolved = auth.toMutableMap();
            for (key in listOf("loginUrl", "completionUrl", "allowedDomains"))
                resolved[key]?.let { resolved[key] = strings(it) };
            (resolved["domainHeadersToFind"] as? JsonObject)?.let { domains ->
                resolved["domainHeadersToFind"] = JsonObject(domains.mapKeys { replace(it.key) });
            };
            fields["authentication"] = JsonObject(resolved);
        };
        return JsonObject(fields);
    }

    fun toRuntime(values: Map<String, String?>): JsonObject {
        val resolved = resolve(values);
        return JsonObject(properties.filter { resolved.containsKey(it.variableOrName) }.associate { property ->
            val value = resolved[property.variableOrName]!!;
            property.variableOrName to when (property.type.lowercase()) {
                "boolean" -> JsonPrimitive(value == "true");
                "dropdown" -> JsonPrimitive(value.toInt());
                else -> JsonPrimitive(value);
            };
        });
    }
}
