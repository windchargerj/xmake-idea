package io.xmake.lang.xmake.ide.completion.candidates

import io.xmake.lang.lua.analysis.VisibleDeclarationSemantics
import io.xmake.lang.lua.psi.IdentifierDeclarationKind
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionEntry
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionInsertKind
import junit.framework.TestCase

class XMakeCompletionCandidateTest : TestCase() {

    fun testCandidateVariantsPreserveTheirExactPayloads() {
        val entry = ApiCompletionEntry(
            api =
                ApiModel(
                fullName = "target",
                name = "target",
                type = ApiType.DescriptionApi.ConfigurationDomainEntry(ConfigurationDomainType.TARGET),
                availability = ApiAvailability.DESCRIPTION_ONLY,
            ),
            typeText = "global",
            insertKind = ApiCompletionInsertKind.STRUCTURAL_ENTRY
        )
        val declaration = VisibleDeclarationSemantics("local_name", IdentifierDeclarationKind.LOCAL_VARIABLE)

        assertEquals(entry, XMakeCompletionCandidate.Api(entry).entry)
        assertEquals("json", XMakeCompletionCandidate.Module("json", "core.base.json").name)
        assertEquals("base", XMakeCompletionCandidate.ModulePath("base").name)
        assertEquals("build.warning", XMakeCompletionCandidate.PolicyName("build.warning").name)
        assertEquals(declaration, XMakeCompletionCandidate.VisibleDeclaration(declaration).declaration)
        assertEquals("local", XMakeCompletionCandidate.Keyword("local").keyword)
    }
}
