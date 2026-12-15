package io.xmake.lang.xmake.analysis.modules

import com.intellij.testFramework.LightVirtualFile
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.language.XMakeLanguage
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath

/**
 * Imported-module resolution key coverage.
 */
class ImportModuleExportResolutionKeyTest : XMakeTestCase() {

    fun testResolvedKeyPreservesEveryResolutionDimensionAndOptionalSuffix() {
        val file = LightVirtualFile("hello.lua", XMakeLanguage, "")
        val binding = ImportBinding(ModulePath("hello"), rootDir = "mods/a", noLocal = true)
        val resolvedFile = ResolvedModuleFile(
            file = file,
            kind = ModuleFileKind.LUA_FILE,
            source = ModuleFileSource.XMAKE,
            searchRootSource = ModuleSearchRootSource.ROOTDIR_RELATIVE_VIRTUAL,
        )
        val prefix = "resolved|hello|${file.url}|LUA_FILE|XMAKE|ROOTDIR_RELATIVE_VIRTUAL|nolocal=true"

        assertEquals(prefix, binding.resolutionKeyFor(resolvedFile))
        assertEquals("$prefix|callable", binding.resolutionKeyFor(resolvedFile, "callable"))
    }

    fun testIndexedAndAggregateKeysPreserveModuleIdentity() {
        val binding = ImportBinding(ModulePath("core.base.json"))
        val aggregate = ResolvedImportedModuleExports(
            identifier = "core.base.json",
            apis = emptyList(),
            kind = ImportedObjectKind.MODULE,
        )

        assertEquals("indexed|core.base.json", binding.indexedResolutionKey())
        val keyed = aggregate.withResolutionKey("resolved|core.base.json|sentinel")
        assertEquals("resolved|core.base.json|sentinel", keyed.resolutionKey)
        assertEquals(aggregate.identifier, keyed.identifier)
        assertEquals(aggregate.kind, keyed.kind)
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
