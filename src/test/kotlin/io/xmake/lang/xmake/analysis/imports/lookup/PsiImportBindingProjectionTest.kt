package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.analysis.imports.syntax.PsiAddImport
import io.xmake.lang.xmake.analysis.imports.syntax.PsiModuleImport
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.script.modules.ModuleImportSpec
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class PsiImportBindingProjectionTest : TestCase() {

    fun testModuleBindingUsesBasenameAndPreservesRootNoLocalAndCaptureName() {
        val binding = PsiModuleImport(
            spec = ModuleImportSpec(
                modulePath = ModulePath("core.base.json"),
                rootDir = "modules",
                noLocal = true,
            ),
            assignmentName = "localJson",
        ).bindingInScope()

        assertEquals(ModulePath("core.base.json"), binding.modulePath)
        assertEquals("json", binding.receiverName)
        assertEquals("localJson", binding.captureName)
        assertEquals("modules", binding.rootDir)
        assertTrue(binding.noLocal)
    }

    fun testConfiguredAliasOverridesDefaultBasename() {
        val binding = PsiModuleImport(
            spec = ModuleImportSpec(
                modulePath = ModulePath("core.base.json"),
                configuredAlias = "js",
            ),
        ).bindingInScope()

        assertEquals("js", binding.receiverName)
    }

    fun testAnAnonymousImportBindsNoName() {
        val binding = PsiModuleImport(
            spec = ModuleImportSpec(modulePath = ModulePath("anonymous.module"), anonymous = true),
        ).bindingInScope()

        assertNull(binding.captureName)
        assertNull(binding.receiverName)
    }

    fun testAnInheritedImportBindsSuperWhateverItsAlias() {
        val binding = PsiModuleImport(
            spec = ModuleImportSpec(modulePath = ModulePath("inherited.module"), inheritsApis = true, configuredAlias = "js"),
        ).bindingInScope()

        assertNull(binding.captureName)
        assertEquals("_super", binding.receiverName)
        assertTrue(binding.inheritsApis)
    }

    fun testAddImportsBindsTheBasename() {
        val binding = PsiAddImport(
            modulePath = ModulePath("core.base.json"),
            targetScopeKind = ConfigurationScopeKind.TARGET,
        ).bindingInScope()

        assertEquals(ModulePath("core.base.json"), binding.modulePath)
        assertEquals("json", binding.receiverName)
        assertNull(binding.captureName)
        assertTrue(binding.noLocal)
        assertFalse(binding.inheritsApis)
    }
}
