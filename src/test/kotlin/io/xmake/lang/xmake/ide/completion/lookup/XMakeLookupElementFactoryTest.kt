package io.xmake.lang.xmake.ide.completion.lookup

import com.intellij.codeInsight.lookup.LookupElementPresentation
import io.xmake.lang.lua.analysis.VisibleDeclarationSemantics
import io.xmake.lang.lua.psi.IdentifierDeclarationKind
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionEntry
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionEntryKind
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionInsertKind
import io.xmake.lang.xmake.ide.completion.candidates.XMakeCompletionCandidate
import junit.framework.TestCase

class XMakeLookupElementFactoryTest : TestCase() {

    fun testCandidateVariantsKeepTheirLookupAndTypePresentation() {
        assertPresentation(
            XMakeCompletionCandidate.Api(
                ApiCompletionEntry(
                    api =
                        ApiModel(
                fullName = "target",
                name = "target",
                type = ApiType.DescriptionApi.ConfigurationDomainEntry(ConfigurationDomainType.TARGET),
                availability = ApiAvailability.DESCRIPTION_ONLY,
            ),
                    typeText = "global",
                    kind = ApiCompletionEntryKind.FUNCTION,
                    insertKind = ApiCompletionInsertKind.STRUCTURAL_ENTRY
                )
            ),
            lookup = "target",
            typeText = "global"
        )
        assertPresentation(
            XMakeCompletionCandidate.Module("json", "core.base.json"),
            lookup = "json",
            typeText = "core.base.json"
        )
        assertPresentation(
            XMakeCompletionCandidate.Name("kind", "target"),
            lookup = "kind",
            typeText = "target"
        )
        assertPresentation(
            XMakeCompletionCandidate.PolicyName("build.warning"),
            lookup = "build.warning",
            typeText = "policy"
        )
        assertPresentation(
            XMakeCompletionCandidate.VisibleDeclaration(
                VisibleDeclarationSemantics("parameter", IdentifierDeclarationKind.PARAMETER)
            ),
            lookup = "parameter",
            typeText = "parameter"
        )
        assertPresentation(
            XMakeCompletionCandidate.Keyword("local"),
            lookup = "local",
            typeText = "keyword"
        )
    }

    private fun assertPresentation(
        candidate: XMakeCompletionCandidate,
        lookup: String,
        typeText: String
    ) {
        val element = XMakeLookupElementFactory.completion(candidate)
        val presentation = LookupElementPresentation()
        element.renderElement(presentation)

        assertEquals(lookup, element.lookupString)
        assertEquals(typeText, presentation.typeText)
    }
}
