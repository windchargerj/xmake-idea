package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.analysis.imports.syntax.PsiAddImport
import io.xmake.lang.xmake.analysis.imports.syntax.PsiModuleImport
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.script.modules.ModuleImportSpec
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class PsiImportBindingProjectionTest : TestCase() {

    fun testModuleBindingUsesBasenameAndPreservesRootNoLocalAndCaptureOrder() {
        val bindings = PsiModuleImport(
            spec = ModuleImportSpec(
                modulePath = ModulePath("core.base.json"),
                rootDir = "modules",
                noLocal = true,
            ),
            assignmentName = "localJson",
        ).bindingsInScope()

        assertEquals(2, bindings.size)
        with(bindings[0]) {
            assertEquals(ModulePath("core.base.json"), modulePath)
            assertFalse(isReturnCapture)
            assertEquals("json", bindingName)
            assertEquals("modules", rootDir)
            assertTrue(noLocal)
        }
        with(bindings[1]) {
            assertEquals(ModulePath("core.base.json"), modulePath)
            assertTrue(isReturnCapture)
            assertEquals("localJson", bindingName)
            assertEquals("modules", rootDir)
            assertTrue(noLocal)
        }
    }

    fun testConfiguredAliasOverridesDefaultBasename() {
        val binding = PsiModuleImport(
            spec = ModuleImportSpec(
                modulePath = ModulePath("core.base.json"),
                configuredAlias = "js",
            ),
        ).bindingsInScope().single()

        assertEquals("js", binding.bindingName)
    }

    fun testAnAnonymousImportBindsNoName() {
        val binding = PsiModuleImport(
            spec = ModuleImportSpec(modulePath = ModulePath("anonymous.module"), anonymous = true),
        ).bindingsInScope().single()

        assertFalse(binding.isReturnCapture)
        assertNull(binding.bindingName)
    }

    fun testAnInheritedImportBindsSuperWhateverItsAlias() {
        val binding = PsiModuleImport(
            spec = ModuleImportSpec(modulePath = ModulePath("inherited.module"), inheritsApis = true, configuredAlias = "js"),
        ).bindingsInScope().single()

        assertFalse(binding.isReturnCapture)
        assertEquals("_super", binding.bindingName)
        assertTrue(binding.inheritsApis)
    }

    fun testAddImportsBindsTheBasename() {
        val binding = PsiAddImport(
            modulePath = ModulePath("core.base.json"),
            targetDomainType = ConfigurationDomainType.TARGET,
        ).bindingsInScope().single()

        assertEquals(ModulePath("core.base.json"), binding.modulePath)
        assertEquals("json", binding.bindingName)
        assertFalse(binding.isReturnCapture)
        assertTrue(binding.noLocal)
        assertFalse(binding.inheritsApis)
    }
}
