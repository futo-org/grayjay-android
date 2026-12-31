package com.futo.platformplayer.fragment.mainactivity.main

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.futo.platformplayer.R
import com.futo.platformplayer.activities.MainActivity
import com.futo.platformplayer.fragment.mainactivity.topbar.NavigationTopBarFragment
import com.futo.platformplayer.states.StatePlugins
import com.futo.platformplayer.views.mobile.inflateMobileLayout
import com.futo.platformplayer.views.sources.PluginSetupViewModel
import com.futo.platformplayer.views.sources.SourceInstallReview
import kotlinx.coroutines.launch

class PluginInstallFragment : MainFragment() {
    private var content: View? = null
    private val model get() = ViewModelProvider(requireActivity())[PluginSetupViewModel::class.java]

    override val isMainView = true
    override val hasBottomBar = false

    override fun onCreateMainView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflateMobileLayout(R.layout.activity_add_source, R.layout.activity_add_source_v2, container, false).also { content = it }

    override fun onViewCreated(view: View, state: Bundle?) {
        val error = view.findViewById<TextView>(R.id.setup_error) ?: TextView(requireContext()).apply {
            id = R.id.setup_error
            setTextColor(context.getColor(R.color.pastel_red))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            (view as LinearLayout).addView(this, 1)
        }
        (view.findViewById<View>(R.id.button_back).parent as View).isVisible = false
        val cancel = view.findViewById<View>(R.id.button_cancel)
        val install = view.findViewById<View>(R.id.button_install)
        cancel.setOnClickListener { if (!model.status.value.creating) closeSegment() }
        install.setOnClickListener { model.create(requireContext()) }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.status.collect { status ->
                    if (status.created) {
                        view.post {
                            val host = activity as? MainActivity ?: return@post
                            if (content === view && host.fragCurrent === this@PluginInstallFragment &&
                                viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                                model.status.value.created)
                                host.navigateTab(host._fragMainSources)
                        }
                        return@collect
                    }
                    error.text = status.error
                    error.isVisible = status.error != null
                    install.isEnabled = !status.creating
                    cancel.isEnabled = !status.creating
                    (topBar as? NavigationTopBarFragment)?.setBackVisible(!status.creating)
                }
            }
        }
    }

    override fun onShownWithView(parameter: Any?, isBack: Boolean) {
        val view = content ?: return
        val review = model.review ?: run { view.post { closeSegment() }; return }
        (topBar as? NavigationTopBarFragment)?.onShown(getString(R.string.add_source))
        SourceInstallReview.bind(view, review.instance.config, review.script)
        StatePlugins.instance.getPluginIconOrNull(review.template.id)
            ?.setImageView(view.findViewById<ImageView>(R.id.source_image), R.drawable.ic_sources)
        view.findViewById<TextView>(R.id.text_source_platform_tag).apply {
            text = review.template.name
            isVisible = true
        }
    }

    override fun onBackPressed(): Boolean = model.status.value.creating
    override fun onDestroyMainView() { content = null }
}
