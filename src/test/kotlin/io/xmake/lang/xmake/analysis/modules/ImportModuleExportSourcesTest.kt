package io.xmake.lang.xmake.analysis.modules

import com.intellij.testFramework.LightVirtualFile
import io.xmake.lang.xmake.language.XMakeLanguage
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class ImportModuleExportSourcesTest : TestCase() {

    fun testIndexedLookupPreservesPathAndNullableAggregate() {
        val expected = aggregate("core.base.json")
        var receivedPath: String? = null
        val lookup = IndexedModuleExportsLookup { modulePath ->
            receivedPath = modulePath
            expected
        }

        assertSame(expected, lookup.indexedExports("core.base.json"))
        assertEquals("core.base.json", receivedPath)
        assertNull(IndexedModuleExportsLookup { null }.indexedExports("missing"))
    }

    fun testModuleFileLookupPreservesTheBindingAndNullableResult() {
        val expected = ResolvedModuleFile(
            file = LightVirtualFile("module.lua", XMakeLanguage, ""),
            kind = ModuleFileKind.LUA_FILE,
            source = ModuleFileSource.LOCAL,
            searchRootSource = ModuleSearchRootSource.SCRIPT_DIRECTORY,
        )
        var received: ImportBinding? = null
        val lookup = ImportedModuleFileLookup { binding ->
            received = binding
            expected
        }
        val binding = ImportBinding(modulePath = ModulePath("modules.demo"), rootDir = "vendor", noLocal = true)

        assertSame(expected, lookup.resolveModuleFile(binding))
        assertSame(binding, received)
        assertNull(ImportedModuleFileLookup { null }.resolveModuleFile(binding))
    }

    fun testLocalExtractionPreservesVirtualFileIdentityAndPath() {
        val file = LightVirtualFile("module.lua", XMakeLanguage, "")
        val expected = aggregate("modules.demo")
        var receivedFile: com.intellij.openapi.vfs.VirtualFile? = null
        var receivedPath: String? = null
        val resolved = ResolvedModuleFile(file, ModuleFileKind.LUA_FILE, ModuleFileSource.LOCAL, ModuleSearchRootSource.SCRIPT_DIRECTORY)
        var receivedModule: ResolvedModuleFile? = null
        val extraction = LocalModuleExportsExtraction { module, modulePath ->
            receivedModule = module
            receivedPath = modulePath
            expected
        }

        assertSame(expected, extraction.extractLocalModuleExports(resolved, "modules.demo"))
        assertSame(resolved, receivedModule)
        assertEquals("modules.demo", receivedPath)
    }

    private fun aggregate(identifier: String): ResolvedImportedModuleExports =
        ResolvedImportedModuleExports(
            identifier = identifier,
            apis = emptyList(),
            kind = ImportedObjectKind.MODULE,
        )
}
