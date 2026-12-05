package pt.escolapais.app

import pt.escolapais.app.ui.common.PlatformGap
import pt.escolapais.app.ui.common.platformGap
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.Source
import pt.escolapais.core.model.Student
import kotlin.test.Test
import kotlin.test.assertEquals

class PlatformGapTest {
    private val inovarOnly = Student("b", "Ana", listOf(PlatformStudent(Source.INOVAR, "inovar:x", "1", "Ana Exemplo")))
    private val accounts = mapOf("siga:n" to Source.SIGA, "inovar:x" to Source.INOVAR)

    @Test fun noAccountAtAllInvitesToAdd() {
        assertEquals(PlatformGap.NO_ACCOUNT, platformGap(Source.SIGA, false, mapOf("inovar:x" to Source.INOVAR), inovarOnly))
    }

    @Test fun accountExistsButStudentNotLinkedInvitesToLink() {
        assertEquals(PlatformGap.NOT_LINKED, platformGap(Source.SIGA, false, accounts, inovarOnly))
    }

    @Test fun linkedOrWithCapabilityShowsContent() {
        assertEquals(PlatformGap.NONE, platformGap(Source.INOVAR, false, accounts, inovarOnly))
        assertEquals(PlatformGap.NONE, platformGap(Source.SIGA, true, accounts, inovarOnly))
    }
}
