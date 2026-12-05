package pt.escolapais.app.ui.preview

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import pt.escolapais.app.data.ThemeMode
import pt.escolapais.app.demo.FakeSchoolRepository
import pt.escolapais.app.ui.common.toSection
import pt.escolapais.app.ui.components.EmptyState
import pt.escolapais.app.ui.components.ErrorState
import pt.escolapais.app.ui.components.SkeletonCard
import pt.escolapais.app.ui.components.StatusBanner
import pt.escolapais.app.ui.components.Tone
import pt.escolapais.app.ui.components.UnavailableState
import pt.escolapais.app.ui.finance.FinanceContent
import pt.escolapais.app.ui.finance.FinanceUiState
import pt.escolapais.app.ui.meals.MealsContent
import pt.escolapais.app.ui.meals.MealsUiState
import pt.escolapais.app.ui.school.SchoolContent
import pt.escolapais.app.ui.school.SchoolTab
import pt.escolapais.app.ui.school.SchoolUiState
import pt.escolapais.app.ui.shell.SelectionUiState
import pt.escolapais.app.ui.theme.EscolaPaisTheme
import pt.escolapais.app.ui.today.TodayContent
import pt.escolapais.app.ui.today.TodayNav
import pt.escolapais.app.ui.today.TodaySummary
import pt.escolapais.app.ui.today.TodayUiState
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import pt.escolapais.core.result.ConnectorError
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

// Previews com dados FICTÍCIOS (FakeSchoolRepository). Cada estado de docs/design.md §4 tem uma.

private val repo = FakeSchoolRepository()
private val ana: Student get() = repo.students.value.first()
private val selection get() = SelectionUiState(true, repo.students.value)
private val clock: Clock = Clock.systemDefaultZone()

@Composable
private fun Themed(dark: Boolean = false, content: @Composable () -> Unit) {
    EscolaPaisTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT) { Surface { content() } }
}

private fun summary(student: Student): TodaySummary = runBlocking {
    val now = LocalDateTime.now(clock)
    val today = now.toLocalDate()
    TodaySummary(
        student, repo.capabilities(student.id), today, now,
        meals = repo.meals(student.id, YearMonth.from(today)).toSection(),
        agenda = repo.agendaWeek(student.id, null).toSection(),
        absences = repo.absenceSummary(student.id).toSection(),
        messages = repo.messages(student.id, null).toSection(),
        invoices = repo.invoices(student.id).toSection(),
    )
}

private fun todayState(all: Boolean) = TodayUiState(
    summaries = if (all) repo.students.value.map(::summary) else listOf(summary(ana)),
    isAll = all, loadedAt = Instant.now().minusSeconds(180),
)

@Preview(name = "Hoje", showBackground = true, heightDp = 900)
@Composable
private fun TodayPreview() = Themed { TodayContent(todayState(false), selection, TodayNav(), {}) }

@Preview(name = "Hoje escuro", showBackground = true, heightDp = 900)
@Composable
private fun TodayDarkPreview() = Themed(dark = true) { TodayContent(todayState(false), selection, TodayNav(), {}) }

@Preview(name = "Hoje texto 200%", showBackground = true, heightDp = 1400, fontScale = 2f)
@Composable
private fun TodayLargeTextPreview() = Themed { TodayContent(todayState(false), selection, TodayNav(), {}) }

@Preview(name = "Hoje todos", showBackground = true, heightDp = 700)
@Composable
private fun TodayAllPreview() = Themed { TodayContent(todayState(true), selection, TodayNav(), {}) }

@Preview(name = "Refeições", showBackground = true, heightDp = 900)
@Composable
private fun MealsPreview() = Themed {
    val now = LocalDateTime.now(clock)
    val id = ana.id
    val state = runBlocking {
        MealsUiState(
            studentId = id, today = now.toLocalDate(), now = now, month = YearMonth.from(now),
            meals = repo.meals(id, YearMonth.from(now)).toSection(),
            balance = repo.balance(id).toSection(), menus = repo.menus(id).toSection(),
        )
    }
    MealsContent(state, "Ana", {}, {}, {}, {})
}

@Preview(name = "Escola – horário", showBackground = true, heightDp = 900)
@Composable
private fun SchoolPreview() = Themed {
    val today = LocalDate.now(clock)
    val id = ana.id
    val state = runBlocking {
        SchoolUiState(
            studentId = id, tab = SchoolTab.SCHEDULE, today = today,
            agenda = repo.agendaWeek(id, null).toSection(),
        )
    }
    SchoolContent(state, {}, {}, {})
}

@Preview(name = "Escola – horário (letra 150%)", showBackground = true, heightDp = 900, fontScale = 1.5f)
@Composable
private fun SchoolLargeFontPreview() = Themed {
    val today = LocalDate.now(clock)
    val id = ana.id
    val state = runBlocking {
        SchoolUiState(studentId = id, tab = SchoolTab.SCHEDULE, today = today, agenda = repo.agendaWeek(id, null).toSection())
    }
    SchoolContent(state, {}, {}, {})
}

@Preview(name = "Escola – avaliações", showBackground = true, heightDp = 900)
@Composable
private fun SchoolEvaluationsPreview() = Themed {
    val id = ana.id
    val state = runBlocking {
        SchoolUiState(
            studentId = id, tab = SchoolTab.EVALUATIONS, today = LocalDate.now(clock),
            periodAssessments = repo.periodAssessments(id).toSection(), evaluations = repo.evaluations(id).toSection(),
        )
    }
    SchoolContent(state, {}, {}, {})
}

@Preview(name = "Barra inferior (letra 150%)", showBackground = true, fontScale = 1.5f)
@Composable
private fun BottomBarLargeFontPreview() = Themed {
    androidx.compose.material3.NavigationBar {
        pt.escolapais.app.ui.shell.MainTab.entries.forEachIndexed { i, tab ->
            NavigationBarItem(
                selected = i == 2, onClick = {}, label = null, alwaysShowLabel = false,
                icon = { androidx.compose.material3.Icon(if (i == 2) tab.selectedIcon else tab.icon, null) },
            )
        }
    }
}

@Preview(name = "Finanças", showBackground = true, heightDp = 900)
@Composable
private fun FinancePreview() = Themed {
    val id = ana.id
    val state = runBlocking {
        FinanceUiState(
            studentId = id, today = LocalDate.now(clock),
            balance = repo.balance(id).toSection(), invoices = repo.invoices(id).toSection(),
        )
    }
    FinanceContent(state, {}, {})
}

@Preview(name = "Estados", showBackground = true, heightDp = 1800)
@Composable
private fun StatesPreview() = Themed {
    Column(Modifier_padding, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        EmptyState(Icons.Outlined.Restaurant, "Sem almoço marcado hoje", text = "A Ana não tem almoço marcado para hoje.")
        UnavailableState(Source.INOVAR)
        ErrorState(mapOf(Source.INOVAR to ConnectorError.Network("x")), "demo", {})
        ErrorState(mapOf(Source.SIGA to ConnectorError.Network("x", httpCode = 503)), "demo", {})
        ErrorState(mapOf(Source.SIGA to ConnectorError.SessionExpired()), "demo", {})
        ErrorState(mapOf(Source.INOVAR to ConnectorError.CaptchaRequired("https://exemplo.invalid/")), "demo", {})
        ErrorState(mapOf(Source.INOVAR to ConnectorError.Unexpected("x")), "demo", {})
        StatusBanner(Icons.Outlined.CloudOff, "Sem ligação à internet. A mostrar dados de há 2 h.", tone = Tone.Info, actionLabel = "Tentar de novo", onAction = {})
        SkeletonCard()
    }
}

private val Modifier_padding = androidx.compose.ui.Modifier.padding(16.dp)
