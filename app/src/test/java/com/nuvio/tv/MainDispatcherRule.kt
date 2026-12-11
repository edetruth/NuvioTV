package com.nuvio.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.util.concurrent.TimeUnit
import org.junit.rules.Timeout

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    val dispatcher: TestDispatcher = StandardTestDispatcher(),
    private val timeoutSeconds: Long = 60
) : TestWatcher() {

    private val timeout = Timeout(timeoutSeconds, TimeUnit.SECONDS)

    override fun apply(base: Statement, description: Description): Statement {
        // Wall-clock timeout wraps the Main-dispatcher setup so a virtual-time loop that
        // keeps runTest's idle pass alive fails this test by name instead of hanging the suite.
        return timeout.apply(super.apply(base, description), description)
    }

    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}
