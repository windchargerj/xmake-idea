package io.xmake.lang.xmake.analysis.modules

import com.intellij.testFramework.LightVirtualFile
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.language.XMakeLanguage
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath

class ImportModuleExportResolutionKeyTest : XMakeTestCase() {

    fun testFileAndMemberKeysKeepTheSearchRootAndNoLocalOption() {
        val file = LightVirtualFile("hello.lua", XMakeLanguage, "")
        val binding = ImportBinding(ModulePath("hello"), rootDir = "mods/a", noLocal = true)
        val resolvedFile = ResolvedModuleFile(
            file = file,
            kind = ModuleFileKind.LUA_FILE,
            source = ModuleFileSource.XMAKE,
            searchRootSource = ModuleSearchRootSource.ROOTDIR_RELATIVE_VIRTUAL,
        )
        val resolver = ModuleExportResolver(
            findModuleFile = { if (it == binding) resolvedFile else null },
            findIndexedExports = { null },
            luaModules = { _, path ->
                ModuleExports(
                    modulePathText = path,
                    apis = emptyList(),
                    memberDeclarations = listOf(PsiModuleExport.detached("callable")),
                    kind = ImportedObjectKind.MODULE,
                )
            },
        )

        val module = requireNotNull(resolver.resolve(binding))
        val member = requireNotNull(resolver.resolve(binding.copy(modulePath = ModulePath("hello.callable"))))

        val fileIdentity = "${file.url}|LUA_FILE|XMAKE|ROOTDIR_RELATIVE_VIRTUAL|nolocal=true"
        assertEquals("resolved|hello|$fileIdentity", module.resolutionKey)
        assertEquals("resolved|hello.callable|$fileIdentity|callable", member.resolutionKey)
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
            val fromA = visibleModule("ha").exposesApis("from_a")
            val fromB = visibleModule("hb").exposesApis("from_b")

            fromA.hasDifferentResolutionKeyFrom(fromB)
        }
    }
}
