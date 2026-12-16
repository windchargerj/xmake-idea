package io.xmake.lang.xmake.ide.navigation

import com.intellij.ide.impl.OpenProjectTask
import com.intellij.openapi.components.service
import com.intellij.openapi.project.ex.ProjectManagerEx
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeLanguage
import io.xmake.project.language.XMakeApis
import java.nio.file.Files

class XMakeApiDeclarationServiceReloadTest : XMakeTestCase() {

    fun testSyntheticApiDeclarationsRefreshAfterApiReload() {
        val service = project.service<XMakeApiDeclarationService>()
        val originalApi = apiModel("set_project")
        val originalDeclaration = requireNotNull(service.syntheticDeclaration(originalApi))

        publishXMakeApis(XMakeApis(
            descriptionBuiltinApis = listOf("fresh_global")
        ))

        assertFalse(originalDeclaration.isValid)
        assertFalse(service.isSyntheticApiDeclaration(originalDeclaration))
        assertNull(service.syntheticApiFullName(originalDeclaration))
        assertNull(service.syntheticDeclaration(originalApi))
        val refreshedApi = apiModel("fresh_global")
        val refreshedDeclaration = service.syntheticDeclaration(refreshedApi)
        assertNotNull(refreshedDeclaration)
        assertSyntheticOwner(refreshedDeclaration, "fresh_global")
        assertEquals(XMakeApiDeclarationService.SYNTHETIC_FILE_NAME, refreshedDeclaration?.containingFile?.name)
    }

    fun testSyntheticApiDeclarationOwnerInvalidatesAcrossReloadEvenWhenFullNameRemains() {
        val service = project.service<XMakeApiDeclarationService>()
        val originalApi = apiModel("set_project")
        val originalDeclaration = requireNotNull(service.syntheticDeclaration(originalApi))

        publishXMakeApis(XMakeApis(
            descriptionBuiltinApis = listOf("fresh_global", "set_project")
        ))

        val refreshedApi = apiModel("set_project")
        val refreshedDeclaration = requireNotNull(service.syntheticDeclaration(refreshedApi))

        assertFalse(originalDeclaration.isValid)
        assertFalse(originalDeclaration.isEquivalentTo(refreshedDeclaration))
        assertTrue(refreshedDeclaration.isValid)
        assertTrue(service.isSyntheticApiDeclaration(refreshedDeclaration))
    }

    fun testSyntheticApiDeclarationIdentifierInvalidatesAcrossReloadEvenWhenFullNameRemains() {
        val service = project.service<XMakeApiDeclarationService>()
        val originalApi = apiModel("set_project")
        val originalDeclaration = requireNotNull(service.syntheticDeclaration(originalApi))
        val originalIdentifier = originalDeclaration.nameIdentifier

        assertTrue(service.isSyntheticApiDeclaration(originalIdentifier))
        assertEquals("set_project", service.syntheticApiFullName(originalIdentifier))

        publishXMakeApis(XMakeApis(
            descriptionBuiltinApis = listOf("fresh_global", "set_project")
        ))

        val refreshedApi = apiModel("set_project")
        val refreshedDeclaration = requireNotNull(service.syntheticDeclaration(refreshedApi))
        val refreshedIdentifier = refreshedDeclaration.nameIdentifier

        assertFalse(service.isSyntheticApiDeclaration(originalIdentifier))
        assertNull(service.syntheticApiFullName(originalIdentifier))
        assertTrue(service.isSyntheticApiDeclaration(refreshedIdentifier))
        assertEquals("set_project", service.syntheticApiFullName(refreshedIdentifier))
    }

    fun testSyntheticDeclarationsFromSameGenerationAreEquivalentButNotSamePsi() {
        val service = project.service<XMakeApiDeclarationService>()
        val api = apiModel("path.join")

        val firstDeclaration = requireNotNull(service.syntheticDeclaration(api))
        val secondDeclaration = requireNotNull(service.syntheticDeclaration(api))

        assertNotSame(firstDeclaration, secondDeclaration)
        assertNotSame(firstDeclaration.nameIdentifier, secondDeclaration.nameIdentifier)
        assertTrue(firstDeclaration.isValid)
        assertTrue(secondDeclaration.isValid)
        assertTrue(firstDeclaration.isEquivalentTo(secondDeclaration))
        assertTrue(secondDeclaration.isEquivalentTo(firstDeclaration))
    }

    fun testSyntheticDeclarationIdentityIsIsolatedByProject() {
        val projectPath = Files.createTempDirectory("xmake-synthetic-navigation-test")
        val secondProject = requireNotNull(
            ProjectManagerEx.getInstanceEx().newProject(
                projectPath,
                OpenProjectTask {
                    isNewProject = true
                    useDefaultProjectAsTemplate = true
                }
            )
        )

        try {
            val firstDeclaration = createSyntheticDeclaration(project)
            val secondDeclaration = createSyntheticDeclaration(secondProject)
            val service = project.service<XMakeApiDeclarationService>()

            assertFalse(firstDeclaration.isEquivalentTo(secondDeclaration))
            assertFalse(firstDeclaration.manager.areElementsEquivalent(firstDeclaration, secondDeclaration))
            assertFalse(service.isSyntheticApiDeclaration(secondDeclaration))
            assertNull(service.syntheticApiFullName(secondDeclaration))
        } finally {
            ProjectManagerEx.getInstanceEx().forceCloseProject(secondProject)
            projectPath.toFile().deleteRecursively()
        }
    }

    fun testSyntheticDeclarationProjectsExpectedIdentifierForQualifiedAndInstanceApis() {
        val service = project.service<XMakeApiDeclarationService>()
        val apis = project.xmakeAnalysis.catalog.apiDeclarationModels()
        val pathJoin = apis.first { it.fullName == "path.join" }
        val targetAdd = apis.first { it.fullName == "target:add" }

        val pathJoinDeclaration = requireNotNull(service.syntheticDeclaration(pathJoin))
        val targetAddDeclaration = requireNotNull(service.syntheticDeclaration(targetAdd))

        assertSyntheticOwner(pathJoinDeclaration, "join")
        assertEquals("path.join", service.syntheticApiFullName(pathJoinDeclaration.nameIdentifier))
        assertTrue(pathJoinDeclaration.containingFile.text.contains("function path.join() end"))

        assertSyntheticOwner(targetAddDeclaration, "add")
        assertEquals("target:add", service.syntheticApiFullName(targetAddDeclaration.nameIdentifier))
        assertTrue(targetAddDeclaration.containingFile.text.contains("function target:add() end"))
    }

    fun testSyntheticOwnerAndNameHandleDelegateNavigationAndPresentationToBackingIdentifier() {
        val service = project.service<XMakeApiDeclarationService>()
        val api = apiModel("path.join")
        val declaration = requireNotNull(service.syntheticDeclaration(api))
        val navigation = declaration.navigationElement

        assertSame(declaration, declaration.nameIdentifier)
        assertTrue(navigation is LuaIdentifier)
        assertEquals(navigation.text, declaration.text)
        assertEquals(navigation.textRange, declaration.textRange)
        assertSame(navigation.containingFile, declaration.containingFile)
        assertSame(navigation.language, declaration.language)
        assertFalse(declaration.isWritable)
    }

    fun testSyntheticApiDeclarationsRefreshWhenApisObjectReferenceStaysSame() {
        val mutableDescriptionApis = mutableListOf("set_project")
        val sharedApis = XMakeApis(descriptionBuiltinApis = mutableDescriptionApis)
        publishXMakeApis(sharedApis)

        val service = project.service<XMakeApiDeclarationService>()
        val oldApi = apiModel("set_project")
        assertNotNull(service.syntheticDeclaration(oldApi))

        mutableDescriptionApis.clear()
        publishXMakeApis(sharedApis)

        assertNull(service.syntheticDeclaration(oldApi))
    }

    fun testIsSyntheticApiDeclarationIgnoresRegularProjectFileIdentifier() {
        configureXMakeLua(
            """
            set_pro<caret>ject("demo")
            """.trimIndent()
        )
        val identifier = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .firstOrNull { it.text == "set_project" }
            ?: error("Expected identifier set_project in xmake.lua")
        val service = project.service<XMakeApiDeclarationService>()
        assertFalse(service.isSyntheticApiDeclaration(identifier))
    }

    fun testIsSyntheticApiDeclarationIgnoresSpoofedProjectFile() {
        val file = PsiFileFactory.getInstance(project).createFileFromText(
            XMakeApiDeclarationService.SYNTHETIC_FILE_NAME,
            XMakeLanguage.INSTANCE,
            """
            -- @xmake:synthetic-api-declarations

            function set_project() end
            """.trimIndent()
        )
        val identifier = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
            .firstOrNull { it.text == "set_project" }
            ?: error("Expected identifier set_project in spoofed project file")

        val service = project.service<XMakeApiDeclarationService>()

        assertFalse(service.isSyntheticApiDeclaration(identifier))
    }

    private fun assertSyntheticOwner(owner: XMakeSyntheticApiDeclaration?, expectedName: String) {
        requireNotNull(owner) { "Expected synthetic declaration owner" }
        assertEquals(expectedName, owner.name)
        assertEquals(expectedName, owner.nameIdentifier.text)
        assertTrue(project.service<XMakeApiDeclarationService>().isSyntheticApiDeclaration(owner))
    }

    private fun apiModel(fullName: String): ApiModel =
        project.xmakeAnalysis.catalog.apiDeclarationModels().first { it.fullName == fullName }

    private fun createSyntheticDeclaration(ownerProject: com.intellij.openapi.project.Project): XMakeSyntheticApiDeclaration {
        val file = PsiFileFactory.getInstance(ownerProject).createFileFromText(
            XMakeApiDeclarationService.SYNTHETIC_FILE_NAME,
            XMakeLanguage.INSTANCE,
            "function path.join() end"
        )
        val identifier = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
            .first { it.text == "join" }
        return XMakeSyntheticApiDeclaration(identifier, "path.join", 1L) { true }
    }
}
