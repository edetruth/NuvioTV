package com.nuvio.tv.ui.screens.sportslive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/**
 * Panel tests (l28 hangs): an open player panel ticks for ever on the test scheduler, so a test that fails (or forgets to
 * close it) never ends: runTest's final advanceUntilIdle keeps running the panel's lineup. Open panels through [open] and
 * run the test with [runPanelTest]: every panel opened is closed when the body ends, whatever happens, so a failure fails
 * fast instead of hanging the suite.
 */
internal object PanelTests {
    private val opened = ThreadLocal.withInitial { mutableListOf<ViewModel>() }

    private fun openedList(): MutableList<ViewModel> = opened.get()!!

    /** Opens [viewModel]'s panel and has [runPanelTest] close it at the end. */
    fun open(viewModel: SportsLiveZapViewModel) {
        openedList() += viewModel
        viewModel.openPanel()
    }

    /** Registers [viewModel] for end-of-test cleanup without opening its panel. */
    fun track(viewModel: ViewModel) {
        openedList() += viewModel
    }

    fun forget() = openedList().clear()

    fun closeAll() {
        val panels = openedList().toList()
        openedList().clear()
        panels.filterIsInstance<SportsLiveZapViewModel>().forEach { runCatching { it.closePanel() } }
        panels.forEach { it.clearForTest() }
    }
}

/** [runTest] on [dispatcher] that closes every panel opened through [PanelTests.open] when [body] ends, even by failure. */
internal fun runPanelTest(dispatcher: TestDispatcher, body: suspend TestScope.() -> Unit): TestResult {
    PanelTests.forget()
    return runTest(dispatcher) {
        try {
            body()
        } finally {
            PanelTests.closeAll()
        }
    }
}

/**
 * Cancels this ViewModel's scope so a repeating loop cannot keep runTest's final idle pass alive after the test body ends.
 * Cancels [viewModelScope] directly and also invokes [ViewModel.clear] (protected) so [SportsLiveZapViewModel.onCleared]
 * runs and releases its own resources.
 */
internal fun ViewModel.clearForTest() {
    runCatching { viewModelScope.cancel() }
    runCatching {
        val clear = ViewModel::class.java.getDeclaredMethod("clear")
        clear.isAccessible = true
        clear.invoke(this)
    }
}
