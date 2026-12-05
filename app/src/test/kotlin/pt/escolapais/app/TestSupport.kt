package pt.escolapais.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import pt.escolapais.app.demo.FakeSchoolRepository
import pt.escolapais.app.ui.shell.Targets
import pt.escolapais.core.model.SCHOOL_ZONE
import java.time.Clock
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(UnconfinedTestDispatcher())
    override fun finished(description: Description) = Dispatchers.resetMain()
}

/** Terça-feira, 8 de dezembro de 2026, 09:00 em Lisboa (inverno: UTC+0). */
val TEST_CLOCK: Clock = Clock.fixed(Instant.parse("2026-12-08T09:00:00Z"), SCHOOL_ZONE)

fun fakeRepo() = FakeSchoolRepository(TEST_CLOCK)

fun FakeSchoolRepository.target(id: String) = Targets(students.value.filter { it.id == id })
fun FakeSchoolRepository.targetAll() = Targets(students.value, isAll = true)
