package io.xmake.lang.xmake.analysis.modules

import com.intellij.testFramework.LightVirtualFile
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.language.XMakeLanguage
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import org.junit.Assert.assertNotEquals

class ImportModuleExportResolutionKeyTest : XMakeTestCase() {

    fun testModuleAndCallableAreDistinctAcrossSearchOptionsAndSources() {
        val file = ResolvedModuleFile(
            file = LightVirtualFile("hello.lua", XMakeLanguage, ""),
            kind = ModuleFileKind.LUA_FILE,
            source = ModuleFileSource.XMAKE,
            searchRootSource = ModuleSearchRootSource.ROOTDIR_RELATIVE_VIRTUAL,
        )
        val binding = ImportBinding(ModulePath("hello"), rootDir = "mods/a", noLocal = true)
        val module = resolve(binding, file)
        val callable = resolve(binding.copy(modulePath = ModulePath("hello.callable")), file)
        assertEquals(ImportedObjectKind.MODULE, module.kind)
        assertEquals(ImportedObjectKind.CALLABLE, callable.kind)
        assertNotEquals(module.resolutionKey, callable.resolutionKey)

        for (path in listOf("hello", "hello.callable")) {
            val request = binding.copy(modulePath = ModulePath(path))
            val key = resolve(request, file).resolutionKey
            assertEquals(key, resolve(request.copy(receiverName = "alias"), file).resolutionKey)
            assertNotEquals(key, resolve(request.copy(noLocal = false), file).resolutionKey)
            assertNotEquals(key, resolve(request, file.copy(source = ModuleFileSource.LOCAL)).resolutionKey)
            val otherRoot = file.copy(searchRootSource = ModuleSearchRootSource.ROOTDIR_ABSOLUTE)
            assertNotEquals(key, resolve(request, otherRoot).resolutionKey)
            val otherFile = file.copy(file = LightVirtualFile("other.lua", XMakeLanguage, ""))
            assertNotEquals(key, resolve(request, otherFile).resolutionKey)
        }
    }

    fun testIndexedAndFileExportsOfTheSamePathStayDistinct() {
        val binding = ImportBinding(ModulePath("hello"))
        val file = LightVirtualFile("hello.lua", XMakeLanguage, "")
        val indexed = resolve(binding, null)
        val files = ModuleFileKind.entries.map { kind ->
            val resolved = ResolvedModuleFile(file, kind, ModuleFileSource.XMAKE, ModuleSearchRootSource.XMAKE_MODULES)
            resolve(binding, resolved)
        }

        val keys = (files + indexed).map { it.resolutionKey }
        assertEquals(keys.size, keys.distinct().size)
    }

    private fun resolve(binding: ImportBinding, file: ResolvedModuleFile?): ModuleExports {
        val exports = ModuleExports(
            modulePathText = "hello",
            apis = emptyList(),
            memberDeclarations = listOf(PsiModuleExport.detached("callable")),
            kind = ImportedObjectKind.MODULE,
        )
        val resolver = ModuleExportResolver(
            findModuleFile = { if (it.modulePath.value == "hello") file else null },
            findIndexedExports = { if (it == "hello") exports else null },
            luaModules = { _, _ -> exports },
        )
        return requireNotNull(resolver.resolve(binding))
    }

    fun testSameModulePathWithDifferentRootDirsKeepsSeparateResolutionKeys() {
        code {
            file("mods/a/hello.lua", luaModule("from_a"))
            file("mods/b/hello.lua", luaModule("from_b"))

            """
            target("demo")
                on_load(function (target)
                    import("hello", {rootdir = "mods/a", alias = "ha"})
                    import("hello", {rootdir = "mods/b", alias = "hb"})
                end)
            target_end()
            """.trimIndent()
        }.imports {
            val fromA = visibleModule("ha").exposesApis("from_a").hasReceiverNames("ha")
            val fromB = visibleModule("hb").exposesApis("from_b").hasReceiverNames("hb")

            fromA.hasDifferentResolutionKeyFrom(fromB)
        }
    }
}
