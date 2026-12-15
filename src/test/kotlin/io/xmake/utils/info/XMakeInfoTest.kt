package io.xmake.utils.info

import junit.framework.TestCase.assertEquals
import org.junit.Test

class XMakeInfoTest {

    private val esc = Char(27)

    @Test
    fun testArchitecturesPlainListingFallbackFiltersDiagnostics() {
        val output = """
            checking for the xmake version ... ok
            windows x86 x64
            linux: x86_64, arm64
        """.trimIndent()

        assertEquals(
            mapOf("windows" to listOf("x86", "x64"), "linux" to listOf("x86_64", "arm64")),
            XMakeInfo.parseArchitectures(output)
        )
    }

    @Test
    fun testToolchainsPlainFallbackStripsAnsiEscapeFromNames() {
        val output = esc + "[32m" + "mingw" + esc + "[0m\n" + "checking for toolchains ... done"

        assertEquals(mapOf("mingw" to ""), XMakeInfo.parseToolchains(output))
    }
}
