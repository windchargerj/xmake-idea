package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.XMakeTestCase

/** Where a scope ends and the name to show there. */
class ScopeClosingLabelsTest : XMakeTestCase() {

    fun testAClosedScopeWithAPlainNameHasALabelBehindItsClosingCall() {
        assertEquals(
            listOf(ScopeClosingLabel(opensAt = 0, closesAt = "target(\"core\") set_kind(\"binary\") target_end()".length, name = "core")),
            labelsOf("""target("core") set_kind("binary") target_end()"""),
        )
    }

    fun testTheFileScopeAndHooksHaveNone() {
        assertEquals(
            emptyList<ScopeClosingLabel>(),
            labelsOf("""on_load(function(target) return end)"""),
        )
    }

    fun testAScopeTheParserRecoveredHasNone() {
        assertEquals(
            emptyList<ScopeClosingLabel>(),
            labelsOf("""target( set_kind("binary") target_end()"""),
        )
    }

    private fun labelsOf(code: String): List<ScopeClosingLabel> =
        ScopeClosingLabels.inFile(configureXMakeLua(code))
}
