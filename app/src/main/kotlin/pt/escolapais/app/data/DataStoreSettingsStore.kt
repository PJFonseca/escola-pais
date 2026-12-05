package pt.escolapais.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** [SettingsStore] sobre DataStore Preferences (ficheiro privado da app). */
class DataStoreSettingsStore(context: Context) : SettingsStore {
    private val store = context.applicationContext.settingsDataStore

    override val settings: Flow<AppSettings> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it.toSettings() }

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        store.edit { prefs -> prefs.write(transform(prefs.toSettings())) }
    }

    override suspend fun clear() {
        store.edit { it.clear() }
    }

    private fun Preferences.toSettings() = AppSettings(
        onboardingDone = this[ONBOARDING_DONE] ?: false,
        selectedStudentId = this[SELECTED],
        studentColors = this[COLORS].orEmpty().mapNotNull { entry ->
            val i = entry.lastIndexOf('=')
            if (i <= 0) null else entry.substring(0, i) to (entry.substring(i + 1).toIntOrNull() ?: return@mapNotNull null)
        }.toMap(),
        themeMode = this[THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
        highContrast = this[HIGH_CONTRAST] ?: false,
        readMessageKeys = this[READ].orEmpty(),
        notifications = NotificationPrefs(
            lunch = this[N_LUNCH] ?: true,
            lunchLeadMinutes = this[N_LEAD] ?: 60,
            tests = this[N_TESTS] ?: true,
            absences = this[N_ABSENCES] ?: true,
            payments = this[N_PAYMENTS] ?: true,
            messages = this[N_MESSAGES] ?: true,
            grades = this[N_GRADES] ?: true,
            accessStudents = this[N_ACCESS].orEmpty(),
            lowBalance = this[N_LOW_BALANCE] ?: false,
        ),
        mealBooking = this[MEAL_BOOKING] ?: true,
        mealBookingIntroSeen = this[MEAL_BOOKING_INTRO] ?: false,
    )

    private fun androidx.datastore.preferences.core.MutablePreferences.write(s: AppSettings) {
        this[ONBOARDING_DONE] = s.onboardingDone
        if (s.selectedStudentId == null) remove(SELECTED) else this[SELECTED] = s.selectedStudentId
        this[COLORS] = s.studentColors.mapTo(linkedSetOf()) { "${it.key}=${it.value}" }
        this[THEME] = s.themeMode.name
        this[HIGH_CONTRAST] = s.highContrast
        this[READ] = s.readMessageKeys
        this[N_LUNCH] = s.notifications.lunch
        this[N_LEAD] = s.notifications.lunchLeadMinutes
        this[N_TESTS] = s.notifications.tests
        this[N_ABSENCES] = s.notifications.absences
        this[N_PAYMENTS] = s.notifications.payments
        this[N_MESSAGES] = s.notifications.messages
        this[N_GRADES] = s.notifications.grades
        this[N_ACCESS] = s.notifications.accessStudents
        this[N_LOW_BALANCE] = s.notifications.lowBalance
        this[MEAL_BOOKING] = s.mealBooking
        this[MEAL_BOOKING_INTRO] = s.mealBookingIntroSeen
    }

    private companion object {
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val SELECTED = stringPreferencesKey("selected_student")
        val COLORS = stringSetPreferencesKey("student_colors")
        val THEME = stringPreferencesKey("theme_mode")
        val HIGH_CONTRAST = booleanPreferencesKey("high_contrast")
        val READ = stringSetPreferencesKey("read_messages")
        val N_LUNCH = booleanPreferencesKey("notif_lunch")
        val N_LEAD = intPreferencesKey("notif_lunch_lead")
        val N_GRADES = booleanPreferencesKey("notif_grades")
        val N_ACCESS = stringSetPreferencesKey("notif_access_students")
        val N_LOW_BALANCE = booleanPreferencesKey("notif_low_balance")
        val N_TESTS = booleanPreferencesKey("notif_tests")
        val N_ABSENCES = booleanPreferencesKey("notif_absences")
        val N_PAYMENTS = booleanPreferencesKey("notif_payments")
        val N_MESSAGES = booleanPreferencesKey("notif_messages")
        val MEAL_BOOKING = booleanPreferencesKey("meal_booking")
        val MEAL_BOOKING_INTRO = booleanPreferencesKey("meal_booking_intro_seen")
    }
}
