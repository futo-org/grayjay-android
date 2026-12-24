package com.futo.platformplayer.tv.fragments

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.bumptech.glide.Glide
import com.futo.platformplayer.R
import com.futo.platformplayer.api.media.platforms.js.SourcePluginConfig
import com.futo.platformplayer.states.StatePlugins
import com.futo.platformplayer.tv.TvActivity
import com.futo.platformplayer.tv.views.TvMenuDialog
import com.futo.platformplayer.tv.views.TvPlayerPanel
import com.futo.platformplayer.tv.views.TvTextEditor
import com.futo.platformplayer.tv.views.TvUi
import com.futo.platformplayer.tv.views.TvUi.dp
import com.futo.platformplayer.views.sources.SourceInstallReview
import com.futo.platformplayer.views.sources.PluginSetupViewModel
import kotlinx.coroutines.launch

class TvPluginSetupFragment : Fragment() {
    private lateinit var identity: LinearLayout
    private lateinit var panel: TvPlayerPanel
    private var error: TextView? = null
    private var create: TextView? = null
    private var editing = false
    private var warning: TvMenuDialog? = null
    private val model get() = ViewModelProvider(this)[PluginSetupViewModel::class.java]
    private val host get() = requireActivity() as TvActivity

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        model.initialize(requireArguments().getString("templateId")!!)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        val c = requireContext()
        val template = model.template
        val root = TvUi.row(c).apply {
            gravity = Gravity.TOP
            setPadding(c.dp(32), c.dp(28), c.dp(32), c.dp(24))
        }
        identity = TvUi.column(c)
        identity.addView(TvUi.text(c, getString(R.string.plugin_create_instance), 14f, true))
        identity.addView(ImageView(c).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            val storedIcon = template?.let { StatePlugins.instance.getPluginIconOrNull(it.config.id) }
            if (storedIcon != null) storedIcon.setImageView(this, R.drawable.ic_sources)
            else Glide.with(this).load(template?.config?.absoluteIconUrl)
                .placeholder(R.drawable.ic_sources).error(R.drawable.ic_sources).into(this)
        }, LinearLayout.LayoutParams(c.dp(72), c.dp(72)).apply { topMargin = c.dp(32); bottomMargin = c.dp(20) })
        identity.addView(TvUi.heading(c, template?.config?.name.orEmpty()).apply { textSize = 28f })
        identity.addView(TvUi.text(c, template?.config?.setup?.description?.takeIf { it.isNotBlank() }
            ?: getString(R.string.plugin_template_description), 15f, true).apply { setPadding(0, c.dp(16), 0, 0) })
        identity.addView(View(c), LinearLayout.LayoutParams(1, 0, 1f))
        error = TvUi.text(c, "", 13f).apply {
            setTextColor(context.getColor(R.color.pastel_red))
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        identity.addView(error)
        create = TvUi.button(c, getString(R.string.plugin_review_install)) {
            if (model.review != null) model.create(requireContext())
            else if (model.prepare(requireContext())) renderReview()
        }.apply {
            id = R.id.setup_create
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.dp(16) }
        }
        identity.addView(create)
        root.addView(identity, LinearLayout.LayoutParams(c.dp(240), -1).apply { marginEnd = c.dp(32) })
        panel = TvPlayerPanel(c) { back() }.apply { useScrollingPageLayout() }
        root.addView(panel, LinearLayout.LayoutParams(0, -1, 1f))
        return root
    }

    override fun onViewCreated(view: View, state: Bundle?) {
        render()
        host.onBackPressedDispatcher.addCallback(viewLifecycleOwner, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (model.status.value.creating) return
                if (model.review != null) { model.cancelReview(); render() }
                else if (editing) render()
                else {
                    isEnabled = false
                    host.onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.status.collect { status ->
                    if (status.created) host.supportFragmentManager.popBackStack()
                    else {
                        error?.apply { text = status.error; visibility = if (status.error == null) View.GONE else View.VISIBLE }
                        create?.apply {
                            isEnabled = !status.creating
                            alpha = if (status.creating) .5f else 1f
                            setText(if (status.creating) R.string.plugin_creating_instance else if (model.review != null) R.string.install else R.string.plugin_review_install)
                        }
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        warning?.dismiss()
        warning = null
        error = null
        create = null
        super.onDestroyView()
    }

    private fun back() { host.onBackPressedDispatcher.onBackPressed() }

    private fun render(focus: String = "name") {
        if (model.review != null) { renderReview(); return }
        create?.id = R.id.setup_create
        create?.setText(R.string.plugin_review_install)
        (identity.getChildAt(2) as TextView).text = model.template?.config?.name
        editing = false
        identity.visibility = View.VISIBLE
        panel.title(getString(R.string.plugin_setup), true)
        panel.onBack = { back(); true }
        val menu = panel.menu()
        fun option(title: String, value: String?, key: String, action: () -> Unit) {
            menu.addView(panel.option(title, value) { if (!model.status.value.creating) action() }.apply { tag = key })
        }
        option(getString(R.string.plugin_instance_name), model.name.ifBlank { getString(R.string.plugin_setup_required) }, "name") {
            edit(getString(R.string.plugin_instance_name), getString(R.string.plugin_instance_name_hint), model.name) {
                model.name = it
                render("name")
            }
        }
        for (property in model.template?.config?.setup?.properties.orEmpty()) {
            if (property.dependency != null && model.values[property.dependency] !in listOf("true", "1")) continue
            val value = model.values[property.variableOrName].orEmpty()
            val label = when (property.type.lowercase()) {
                "boolean" -> getString(if (value == "true" || value == "1") R.string.tv_enabled else R.string.tv_disabled)
                "dropdown" -> property.options?.getOrNull(value.toIntOrNull() ?: 0).orEmpty()
                else -> value.ifBlank { getString(R.string.plugin_setup_required) }
            }
            if (property.type.equals("header", true)) menu.addView(TvUi.heading(requireContext(), property.name))
            else option(property.name, listOf(label, property.description).filter { it.isNotBlank() }.joinToString("\n"), property.variableOrName) {
                when (property.type.lowercase()) {
                    "boolean" -> change(property, if (value == "true" || value == "1") "false" else "true")
                    "string" -> edit(property.name, property.description, value, property.regex, property.regexWarning) { change(property, it) }
                    "dropdown" -> {
                        editing = true
                        panel.title(property.name, true)
                        panel.onBack = { render(property.variableOrName); true }
                        val options = panel.menu()
                        property.options.orEmpty().forEachIndexed { index, text ->
                            options.addView(panel.option(text, checked = value == index.toString()) { change(property, index.toString()) })
                        }
                        options.getChildAt(value.toIntOrNull() ?: 0)?.requestFocus()
                    }
                }
            }
        }
        menu.findViewWithTag<View>(focus)?.requestFocus()
    }

    private fun renderReview() {
        val review = model.review ?: return
        editing = false
        identity.visibility = View.VISIBLE
        (identity.getChildAt(2) as TextView).text = review.instance.config.name
        create?.id = R.id.button_install
        create?.setText(R.string.install)
        panel.title(getString(R.string.add_source), true)
        panel.onBack = { if (!model.status.value.creating) { model.cancelReview(); render() }; true }
        val menu = panel.menu()
        fun text(value: String, warning: Boolean = false) {
            menu.addView(TvUi.text(requireContext(), value, 15f, true).apply {
                setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(16))
                isFocusable = true
                setBackgroundResource(R.drawable.tv_panel_item)
                if (warning) setTextColor(context.getColor(R.color.pastel_red))
            })
        }
        SourceInstallReview.permissions(requireContext(), review.instance.config).forEach { permission ->
            menu.addView(TvUi.heading(requireContext(), permission.title).apply { textSize = 20f })
            text((listOf(permission.description) + permission.values).filter { it.isNotBlank() }.joinToString("\n"))
        }
        review.instance.config.getWarnings(review.script).forEach { (title, description) ->
            menu.addView(TvUi.heading(requireContext(), title).apply { textSize = 20f })
            text(description, true)
        }
        menu.addView(panel.option(getString(R.string.cancel)) {
            if (!model.status.value.creating) { model.cancelReview(); render() }
        })
        menu.getChildAt(1)?.requestFocus()
    }

    private fun edit(title: String, description: String, value: String, regex: String? = null, regexWarning: String? = null, save: (String) -> Unit) {
        editing = true
        identity.visibility = View.GONE
        panel.title(title, true)
        panel.onBack = { render(); true }
        val editor = TvTextEditor(requireContext(), title, description, value, required = true, regex = regex, regexWarning = regexWarning, submit = save)
        panel.menu().addView(editor)
        editor.focusKeyboard()
    }

    private fun change(property: SourcePluginConfig.Setting, value: String) {
        fun apply() {
            model.values[property.variableOrName] = value
            model.saveValues()
            render(property.variableOrName)
        }
        if (property.type.equals("boolean", true) && value == "true" && !property.warningDialog.isNullOrBlank()) {
            warning = TvMenuDialog(requireContext()).also { dialog ->
                dialog.panel.title(property.name)
                val menu = dialog.panel.menu()
                menu.addView(TvUi.text(requireContext(), property.warningDialog, 15f, true))
                menu.addView(dialog.panel.option(getString(R.string.cancel)) { dialog.dismiss() })
                menu.addView(dialog.panel.option(getString(R.string.ok)) { dialog.dismiss(); apply() })
                dialog.show()
            }
        } else apply()
    }
}
