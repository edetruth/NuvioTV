package com.nuvio.tv.ui.screens.sportslive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PanelTestSupportTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `runPanelTest cancels a tracked view model scope so an endless virtual-time loop does not hang`() =
        runPanelTest(mainDispatcherRule.dispatcher) {
            val vm = object : ViewModel() {}
            PanelTests.track(vm)
            val job = vm.viewModelScope.launch {
                while (isActive) {
                    delay(1_000)
                }
            }
            // The body ends while the VM's own loop would keep scheduling forever on the test scheduler.
            // runPanelTest must clear the VM so runTest's final idle pass can finish.
            assertTrue(job.isActive)
        }
}
