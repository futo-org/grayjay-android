package com.futo.platformplayer.views.sources

import android.content.Context
import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.futo.platformplayer.R
import com.futo.platformplayer.api.media.Serializer
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import com.futo.platformplayer.api.media.platforms.js.SourcePluginDescriptor
import com.futo.platformplayer.states.StatePlatform
import com.futo.platformplayer.states.StatePlugins
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PluginSetupViewModel(private val saved: SavedStateHandle) : ViewModel() {
    private val _status = MutableStateFlow(Status())

    var review: Review? = null
        private set

    val values = hashMapOf<String, String?>()
    val status = _status.asStateFlow()
    val template: SourcePluginDescriptor?
        get() = saved.get<String>("templateId")?.let { StatePlugins.instance.getPlugin(it) }
    var name: String
        get() = saved["name"] ?: ""
        set(value) { saved["name"] = value; clearError() }

    fun initialize(templateId: String, reset: Boolean = false) {
        if (_status.value.creating) return
        if (reset || saved.get<String>("templateId") != templateId) {
            review = null
            saved["templateId"] = templateId
            saved["name"] = ""
            saved.remove<Bundle>("values")
            saved.remove<String>("createdId")
            _status.value = Status()
        }
        values.clear()
        val stored = saved.get<Bundle>("values")
        template?.config?.setup?.properties.orEmpty().forEach { property ->
            values[property.variableOrName] = if (stored?.containsKey(property.variableOrName) == true)
                stored.getString(property.variableOrName)
            else property.default ?: when (property.type.lowercase()) {
                "boolean" -> "false"
                "dropdown" -> if (property.options.isNullOrEmpty()) null else "0"
                else -> null
            }
        }
    }

    fun saveValues() {
        saved["values"] = Bundle().apply { values.forEach { (key, value) -> putString(key, value) } }
        clearError()
    }

    fun prepare(context: Context): Boolean {
        if (_status.value.creating || _status.value.created) return false
        return try {
            val template = template
            require(template?.isTemplate == true) { context.getString(R.string.plugin_template_unavailable) }
            require(name.isNotBlank()) { context.getString(R.string.plugin_instance_name_required) }
            val snapshot = SourcePluginConfig.fromJson(Serializer.json.encodeToString(SourcePluginConfig.serializer(), template.config))
            val instance = SourcePluginDescriptor(snapshot).createInstance(name, values)
            val script = requireNotNull(StatePlugins.instance.getScript(snapshot.id)) { "Template script is missing" }
            review = Review(instance, snapshot, script)
            _status.value = Status()
            true
        } catch (ex: Exception) {
            review = null
            _status.value = Status(error = ex.message)
            false
        }
    }

    fun cancelReview() {
        if (_status.value.creating || _status.value.created) return
        review = null
        clearError()
    }

    fun create(context: Context) {
        if (_status.value.creating || _status.value.created) return
        val reviewed = review ?: return
        val app = context.applicationContext
        _status.value = Status(creating = true)
        viewModelScope.launch {
            try {
                if (saved.get<String>("createdId") == null) {
                    val instance = withContext(Dispatchers.IO) {
                        StatePlugins.instance.createPluginInstance(app, reviewed.template.id,
                            reviewed.instance.config.name, reviewed.instance.setup, reviewed.template, reviewed.script)
                    }
                    saved["createdId"] = instance.config.id
                }
                withContext(Dispatchers.IO) { StatePlatform.instance.updateAvailableClients(app) }
                _status.value = Status(created = true)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                _status.value = Status(error = ex.message ?: app.getString(R.string.plugin_instance_creation_failed))
            }
        }
    }

    data class Review(val instance: SourcePluginDescriptor, val template: SourcePluginConfig, val script: String)

    private fun clearError() {
        if (_status.value.error != null) _status.value = _status.value.copy(error = null)
    }

    data class Status(val creating: Boolean = false, val created: Boolean = false, val error: String? = null)
}
