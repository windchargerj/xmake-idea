package io.xmake.lang.xmake.analysis.description.project

import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.names.classification.NameResolutionIssue
import io.xmake.lang.xmake.analysis.names.classification.ScopeCallKind
import io.xmake.lang.xmake.analysis.scopes.ScopeTable
import io.xmake.lang.xmake.analysis.scopes.xmakeScopes
import io.xmake.lang.xmake.analysis.description.ownership.DescriptionProjects
import io.xmake.lang.xmake.analysis.identifiers.IdentifierFacts
import io.xmake.lang.xmake.catalog.FakeXMakeCatalogSource
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.ide.isScopeEntryByName
import io.xmake.lang.xmake.language.xmakeCatalogSource

class DescriptionProjectTest : XMakeTestCase() {
    private val source get() = project.xmakeCatalogSource as FakeXMakeCatalogSource

    fun testIndependentFileDoesNotInheritScopeTablesCallsOrDescriptionCallbacks() {
        val text = """
            custom_scope("item", {title = "some text"})
            custom_scope("load", function () includes("extra") end)
            target("builtin")
            target_end()
        """.trimIndent()
        val main = myFixture.addFileToProject("main/xmake.lua", text)
        val other = myFixture.addFileToProject("other/xmake.lua", text)
        myFixture.addFileToProject("main/extra/xmake.lua", "target('from_main')")
        myFixture.addFileToProject("other/extra/xmake.lua", "target('from_other')")
        source.localProjectDirectory = main.virtualFile.parent.path
        publishRuntimeApiTypes(projectScopeKinds = listOf("custom_scope"))

        fun checkScopes(file: PsiFile, ownsScope: Boolean) {
            val calls = PsiTreeUtil.findChildrenOfType(file, LuaFunctionCall::class.java)
            val entry = calls.first { it.calleeName == "custom_scope" }
            assertEquals(ownsScope, entry.isScopeEntryByName())
            assertTrue(calls.single { it.calleeName == "target" }.isScopeEntryByName())
            val facts = IdentifierFacts.forElement(requireNotNull(entry.calledFunction))
            assertEquals(ownsScope, facts.classificationKind == ScopeCallKind.CONFIGURATION_DOMAIN_ENTRY)
            val key = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).single { it.text == "title" }
            assertEquals(ownsScope, ScopeTable.keyAt(key)?.scopeKind == ConfigurationScopeKind.Custom("custom_scope"))
            assertEquals(if (ownsScope) 2 else 1, requireNotNull(DescriptionModel.forPlace(file)).files.size)
        }

        checkScopes(main, true)
        checkScopes(other, false)
    }

    fun testChangingConfiguredRootMovesLoadedStateAndCustomScopesWithoutEditingEitherFile() {
        val text = "unknown_call()\ncustom_scope('demo')\ncustom_scope_end()"
        val first = myFixture.addFileToProject("first/xmake.lua", text)
        val other = myFixture.addFileToProject("other/xmake.lua", text)
        publishRuntimeApiTypes(projectScopeKinds = listOf("custom_scope"), projectDescriptionLoaded = true)

        fun checkOwner(file: PsiFile, configured: Boolean) {
            assertEquals(file.virtualFile.parent, DescriptionProjects.rootDirectory(file))
            assertEquals(configured, file.xmakeScopes().regions.any {
                it.configurationScopeKind == ConfigurationScopeKind.Custom("custom_scope")
            })
            val unknown = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).single { it.text == "unknown_call" }
            val issue = IdentifierFacts.forElement(unknown).nameIssue
            assertEquals(if (configured) NameResolutionIssue.UNRESOLVED_FUNCTION else null, issue)
        }

        source.localProjectDirectory = first.virtualFile.parent.path
        checkOwner(first, true)
        checkOwner(other, false)
        source.localProjectDirectory = other.virtualFile.parent.path
        checkOwner(first, false)
        checkOwner(other, true)
    }

    fun testReportedExternalIncludeSeesOnlyTheConfiguredProjectsTargets() {
        myFixture.addFileToProject("outer/xmake.lua", "target('outer')")
        val root = myFixture.addFileToProject("outer/inner/xmake.lua", "target('inner') target_end()\nincludes('../../shared')")
        val shared = myFixture.addFileToProject("shared/xmake.lua", "target('shared')")
        val independent = myFixture.addFileToProject("other/xmake.lua", "target('other')")
        val nested = myFixture.addFileToProject("outer/inner/example/xmake.lua", "target('example')")
        val standalone = myFixture.addFileToProject("loose.lua", "return 1")
        source.localProjectDirectory = root.virtualFile.parent.path
        publishXMakeApis(recordedApis { it.copy(descriptionFiles = listOf(root.virtualFile.path, shared.virtualFile.path)) })

        assertEquals(root.virtualFile.parent, DescriptionProjects.rootDirectory(root))
        assertEquals(root.virtualFile.parent, DescriptionProjects.rootDirectory(shared))
        val environment = requireNotNull(source.apiSnapshot().environment)
        for (file in listOf(root, shared)) {
            assertEquals(environment, DescriptionProjects.runtimeEnvironment(file))
            assertEquals(listOf("inner", "shared"), XMakeDeclarations.shortNames(file, "target"))
        }
        assertEquals(independent.virtualFile.parent, DescriptionProjects.rootDirectory(independent))
        assertNull(DescriptionProjects.runtimeEnvironment(independent))
        assertEquals(nested.virtualFile.parent, DescriptionProjects.rootDirectory(nested))
        assertNull(DescriptionProjects.runtimeEnvironment(nested))
        assertNull(DescriptionProjects.rootDirectory(standalone))
        assertNull(DescriptionProjects.runtimeEnvironment(standalone))
    }
}
