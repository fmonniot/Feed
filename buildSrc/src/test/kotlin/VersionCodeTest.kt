import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class VersionCodeTest {

    @Test
    fun `release versions map to major-minor-patch digits`() {
        assertEquals(11_007, versionCodeFor("0.11.7"))
        assertEquals(1_000_000, versionCodeFor("1.0.0"))
        assertEquals(12_034_056, versionCodeFor("12.34.56"))
    }

    @Test
    fun `dev builds use their base version code`() {
        assertEquals(11_007, versionCodeFor("0.11.7-5-gabcdef0"))
    }

    @Test
    fun `no-tag fallback maps to the minimum valid code`() {
        assertEquals(1, versionCodeFor("0.0.0-dev"))
    }

    @Test
    fun `codes increase across patch, minor and major bumps`() {
        val ordered = listOf("0.11.7", "0.11.8", "0.11.999", "0.12.0", "0.999.999", "1.0.0", "2099.999.999")
        val codes = ordered.map(::versionCodeFor)
        assertTrue(codes.zipWithNext().all { (a, b) -> a < b }, "not strictly increasing: $codes")
        assertTrue(codes.last() <= 2_100_000_000)
    }

    @Test
    fun `rejects versions that do not fit the scheme`() {
        assertFailsWith<IllegalArgumentException> { versionCodeFor("0.1000.0") }
        assertFailsWith<IllegalArgumentException> { versionCodeFor("0.0.1000") }
        assertFailsWith<IllegalArgumentException> { versionCodeFor("2100.0.0") }
    }

    @Test
    fun `rejects unparseable version names`() {
        assertFailsWith<IllegalArgumentException> { versionCodeFor("v0.11.7") }
        assertFailsWith<IllegalArgumentException> { versionCodeFor("0.11") }
        assertFailsWith<IllegalArgumentException> { versionCodeFor("") }
    }
}
