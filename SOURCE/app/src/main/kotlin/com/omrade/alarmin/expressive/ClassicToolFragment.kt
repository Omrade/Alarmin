@file:Suppress("DEPRECATION")

package com.omrade.alarmin.expressive

import android.app.Fragment
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.omrade.alarmin.PageFragment
import com.omrade.alarmin.clock.ClockTool

/** Native Classic pager page with its own view lifetime, including detach/attach on long swipes. */
class ClassicToolFragment : Fragment(), PageFragment {
    companion object {
        private const val TOOL = "tool"
        private const val STATE = "clockViewState"

        @JvmStatic fun create(tool: ClockTool) = ClassicToolFragment().apply {
            arguments = Bundle().apply { putString(TOOL, tool.key) }
        }
    }

    private class Owners(saved: Bundle?) : SavedStateRegistryOwner {
        override val lifecycle = LifecycleRegistry(this)
        private val controller = SavedStateRegistryController.create(this)
        override val savedStateRegistry get() = controller.savedStateRegistry

        init {
            controller.performAttach()
            controller.performRestore(saved)
            lifecycle.currentState = Lifecycle.State.CREATED
        }

        fun save() = Bundle().also { controller.performSave(it) }
    }

    private var owners: Owners? = null
    private var detachedState: Bundle? = null
    private var primary = false
    private var phase = Lifecycle.State.CREATED

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        val key = arguments?.getString(TOOL)
        val tool = ClockTool.entries.first { it.key == key }
        val owner = Owners(detachedState ?: state?.getBundle(STATE))
        owners = owner
        detachedState = null
        return ComposeView(inflater.context).apply {
            id = tool.id
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { EmbeddedClock(tool, classic = true) }
        }
    }

    fun setPrimaryPage(selected: Boolean) {
        if (primary && !selected) view?.clearFocus()
        primary = selected
        update(phase)
    }

    // Only the selected tab observes time ticks. Timer deadlines and stopwatch runs
    // are owned by their engines and outlive these short-lived clock readouts.
    private fun update(state: Lifecycle.State) {
        phase = state
        owners?.lifecycle?.currentState = if (primary) state else Lifecycle.State.CREATED
    }

    override fun onStart() { super.onStart(); update(Lifecycle.State.STARTED) }
    override fun onResume() { super.onResume(); update(Lifecycle.State.RESUMED) }
    override fun onPause() { update(Lifecycle.State.STARTED); super.onPause() }
    override fun onStop() { update(Lifecycle.State.CREATED); super.onStop() }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle(STATE, owners?.save() ?: detachedState)
    }

    override fun onDestroyView() {
        owners?.let {
            detachedState = it.save()
            it.lifecycle.currentState = Lifecycle.State.DESTROYED
        }
        owners = null
        primary = false
        super.onDestroyView()
    }

    override fun onNewDay() = Unit
}
