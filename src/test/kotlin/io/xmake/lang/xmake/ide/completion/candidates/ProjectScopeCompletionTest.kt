package io.xmake.lang.xmake.ide.completion.candidates

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.catalog.FakeXMakeCatalogSource
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.language.xmakeCatalogSource

class ProjectScopeCompletionTest : XMakeTestCase() {
    fun testOnlyTheOwningProjectOffersCustomEntriesAtRootOrBesideAnotherScope() {
        val main = myFixture.addFileToProject("main/xmake.lua", "target('main')") as XMakeFile
        val other = myFixture.addFileToProject("other/xmake.lua", "target('other')") as XMakeFile
        val source = project.xmakeCatalogSource as FakeXMakeCatalogSource
        source.localProjectDirectory = main.virtualFile.parent.path
        publishRuntimeApiTypes(projectScopeKinds = listOf("custom_scope"))

        fun names(file: XMakeFile, context: ApiLookupView) =
            XMakeCompletionCandidateCollector.normalCompletions(
                project, context, file, structuralEntryPrefix = "tar",
            ).filterIsInstance<XMakeCompletionCandidate.Api>().map { it.entry.name }

        for (context in listOf(ApiLookupView.DESCRIPTION_GLOBAL_ROOT, ApiLookupView.configuration(ConfigurationDomainType.TARGET))) {
            assertTrue("custom_scope" in names(main, context))
            val independent = names(other, context)
            assertTrue("target" in independent)
            assertFalse("custom_scope" in independent)
        }
    }
}
