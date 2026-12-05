package pt.escolapais.app

import pt.escolapais.app.update.ReleaseRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReleaseRulesTest {
    private val sha = "a".repeat(64)
    private val url = "https://github.com/PJFonseca/escola-pais/releases/download/v0.2.0/escola-pais-v0.2.0.apk"

    private fun json(code: Int = 2, u: String = url, s: String = sha, extra: String = "") =
        """{"version_code":$code,"version_name":"0.2.0","url":"$u","sha256":"$s","notes":"Novidades"$extra}"""

    @Test fun acceptsNewerValidRelease() {
        val rel = assertNotNull(ReleaseRules.accept(json(), currentCode = 1))
        assertEquals(2, rel.versionCode)
        assertEquals("0.2.0", rel.versionName)
        assertEquals("Novidades", rel.notes)
    }

    @Test fun ignoresUnknownFields() { assertNotNull(ReleaseRules.accept(json(extra = ""","novo":1"""), 1)) }

    @Test fun rejectsSameOrOlderVersion() {
        assertNull(ReleaseRules.accept(json(code = 1), currentCode = 1))
        assertNull(ReleaseRules.accept(json(code = 1), currentCode = 5))
    }

    @Test fun rejectsForeignUrls() {
        assertNull(ReleaseRules.accept(json(u = "https://evil.example/x.apk"), 1))
        assertNull(ReleaseRules.accept(json(u = "http://github.com/PJFonseca/escola-pais/releases/download/v1/x.apk"), 1))
        assertNull(ReleaseRules.accept(json(u = "https://github.com/Other/escola-pais/releases/download/v1/x.apk"), 1))
        assertNull(ReleaseRules.accept(json(u = ReleaseRules.DOWNLOAD_PREFIX), 1))
        assertNull(ReleaseRules.accept(json(u = ""), 1))
    }

    @Test fun rejectsBadSha() {
        assertNull(ReleaseRules.accept(json(s = "abc"), 1))
        assertNull(ReleaseRules.accept(json(s = "A".repeat(64)), 1))
        assertNull(ReleaseRules.accept(json(s = "g".repeat(64)), 1))
        assertNull(ReleaseRules.accept(json(s = "a".repeat(65)), 1))
        assertNull(ReleaseRules.accept(json(s = ""), 1))
    }

    @Test fun rejectsMalformedOrEmptyJson() {
        assertNull(ReleaseRules.accept("", 1))
        assertNull(ReleaseRules.accept("<html>404</html>", 1))
        assertNull(ReleaseRules.accept("{}", 1))
    }

    @Test fun notesAreOptional() {
        val rel = ReleaseRules.accept("""{"version_code":3,"version_name":"0.3.0","url":"$url","sha256":"$sha"}""", 1)
        assertNotNull(rel); assertNull(rel.notes)
    }

    @Test fun validators() {
        assertTrue(ReleaseRules.isValidSha256(sha))
        assertFalse(ReleaseRules.isValidSha256("$sha\n"))
    }
}
