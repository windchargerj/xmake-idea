package io.xmake.lang.xmake.analysis.imports.lookup.path

import io.xmake.lang.XMakeTestCase

/**
 * Import-path lookup coverage for caret-sensitive module child completion.
 */
class ImportPathLookupTest : XMakeTestCase() {

    fun testShadowedImportCallRootDirIsNotUsedForChildModules() {
        code {
            file("modules/shadowed_child.lua", "")
            file("project_child.lua", "")
            targetHook(
                body = """
                    import("core.base.", {rootdir = "modules"})
                    local function import() end
                    import("core.base.<caret>", {rootdir = "modules"})
                """
            )
        }.editor {
            val firstCall = identifiers("import").first()
            assertEquals(listOf("shadowed_child"), importChildren("", firstCall) { emptyList() })
            val children = importChildren("", position) { emptyList() }
            assertTrue("project_child" in children)
            assertFalse("shadowed_child" in children)
        }
    }

    fun testNoLocalSuppressesRootDirButKeepsNormalizedExtensionChildren() {
        code {
            file("modules/core/base/local_child.lua", "")
            file("core/base/script_child.lua", "")
            targetHook(body = """import("core.base.<caret>", {rootdir = "modules", nolocal = true})""")
        }.editor {
            val children = importChildren(" core.base. ", position) { parent ->
                assertEquals("core.base", parent)
                listOf("option", "json", "option")
            }
            assertEquals(listOf("json", "option"), children)
        }
    }
}
