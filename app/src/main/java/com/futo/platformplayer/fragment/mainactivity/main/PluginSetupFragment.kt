package com.futo.platformplayer.fragment.mainactivity.main

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.bumptech.glide.Glide
import com.futo.platformplayer.R
import com.futo.platformplayer.fragment.mainactivity.topbar.NavigationTopBarFragment
import com.futo.platformplayer.states.StatePlugins
import com.futo.platformplayer.views.fields.FieldForm
import com.futo.platformplayer.views.fields.StringField
import com.futo.platformplayer.views.mobile.inflateMobileLayout
import com.futo.platformplayer.views.sources.PluginSetupViewModel
import kotlinx.coroutines.launch

class PluginSetupFragment : MainFragment() {
    private var content: View? = null

    override val isMainView = true
    override val hasBottomBar = false

    private val model get() = ViewModelProvider(requireActivity())[PluginSetupViewModel::class.java]

    override fun onCreateMainView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflateMobileLayout(R.layout.fragment_plugin_setup, R.layout.fragment_plugin_setup_v2, container, false).also { content = it }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val error = view.findViewById<TextView>(R.id.setup_error)
        val create = view.findViewById<TextView>(R.id.setup_create)
        val name = view.findViewById<StringField>(R.id.setup_name)
        val properties = view.findViewById<FieldForm>(R.id.setup_properties)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.status.collect { status ->
                    (topBar as? NavigationTopBarFragment)?.setBackVisible(!status.creating)
                    error.apply {
                        text = status.error
                        isVisible = status.error != null
                    }
                    create.apply {
                        isEnabled = !status.creating
                        alpha = if (status.creating) .5f else 1f
                        setText(if (status.creating) R.string.plugin_creating_instance else R.string.plugin_review_install)
                    }
                    setInputsEnabled(name, !status.creating)
                    setInputsEnabled(properties, !status.creating)
                }
            }
        }
    }

    override fun onShownWithView(parameter: Any?, isBack: Boolean) {
        val id = parameter as? String ?: return
        val root = content ?: return
        model.initialize(id, reset = !isBack)
        if (isBack) model.cancelReview()
        (topBar as? NavigationTopBarFragment)?.apply {
            onShown(getString(R.string.plugin_create_instance))
            setBackVisible(true)
        }
        val template = model.template ?: return
        root.findViewById<TextView>(R.id.setup_title).text = template.config.name
        root.findViewById<TextView>(R.id.setup_description).text = template.config.setup?.description
            ?.takeIf { it.isNotBlank() } ?: getString(R.string.plugin_template_description)
        val icon = root.findViewById<ImageView>(R.id.setup_icon)
        val storedIcon = StatePlugins.instance.getPluginIconOrNull(id)
        if (storedIcon != null) storedIcon.setImageView(icon, R.drawable.ic_sources)
        else Glide.with(icon).load(template.config.absoluteIconUrl)
            .placeholder(R.drawable.ic_sources).error(R.drawable.ic_sources).into(icon)
        root.findViewById<StringField>(R.id.setup_name).apply {
            onChanged.clear()
            withValue(getString(R.string.plugin_instance_name), getString(R.string.plugin_instance_name_hint), model.name)
            onChanged.subscribe { _, value, _ -> model.name = value.toString() }
        }
        root.findViewById<FieldForm>(R.id.setup_properties).apply {
            fromPluginSettings(template.config.setup!!.properties.map { it.copy(isAdvanced = false) }, model.values)
            setShowAdvancedSettings(true, true)
            onChanged.clear()
            onChanged.subscribe { _, _ -> model.saveValues() }
        }
        root.findViewById<TextView>(R.id.setup_create).apply {
            setText(R.string.plugin_review_install)
            setOnClickListener { if (model.prepare(requireContext())) navigate<PluginInstallFragment>() }
        }
    }

    override fun onBackPressed(): Boolean = model.status.value.creating

    override fun onDestroyMainView() { content = null }

    private fun setInputsEnabled(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        if (view is ViewGroup) for (i in 0 until view.childCount) setInputsEnabled(view.getChildAt(i), enabled)
    }
}
