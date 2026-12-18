package com.kidguard.app.domain.usecase

import com.kidguard.app.domain.repository.AuthRepository
import com.kidguard.app.domain.repository.SettingsRepository
import java.lang.reflect.Proxy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class RecoverAccessCancellationTest {
    private inline fun <reified T> fake(crossinline call: (String) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) {
            _, method, _ -> call(method.name)
        } as T

    @Test fun cancellationFromEitherVerifierPropagatesAndWipesPin() = runTest {
        for (key in listOf(true, false)) {
            val cancellation = CancellationException("test cancellation")
            val auth = fake<AuthRepository> { throw cancellation }
            val settings = fake<SettingsRepository> { error("Must not update settings") }
            val pin = "1234".toCharArray()
            try {
                val useCase = RecoverAccessUseCase(auth, settings)
                if (key) useCase.resetPinWithRecoveryKey("fixture", pin)
                else useCase.resetPinWithSecurityAnswer("fixture", pin)
                fail("Cancellation must propagate")
            } catch (actual: CancellationException) {
                assertSame(cancellation, actual)
            }
            assertTrue(pin.all { it == '\u0000' })
        }
    }

    @Test fun ordinaryVerifierFailureRemainsAResultAndWipesPin() = runTest {
        val failure = IllegalStateException("fixture")
        val auth = fake<AuthRepository> { throw failure }
        val settings = fake<SettingsRepository> { error("Must not update settings") }
        for (key in listOf(true, false)) {
            val pin = "1234".toCharArray()
            val useCase = RecoverAccessUseCase(auth, settings)
            val result = if (key) useCase.resetPinWithRecoveryKey("fixture", pin)
                else useCase.resetPinWithSecurityAnswer("fixture", pin)
            assertSame(failure, result.exceptionOrNull())
            assertTrue(pin.all { it == '\u0000' })
        }
    }
}
