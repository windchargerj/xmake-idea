package io.xmake.lang.xmake.analysis.project

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.context.ApiLookupView

class XMakeProjectSemanticsUnqualifiedApiLookupTest : XMakeTestCase() {

    fun testBareScriptInstanceMethodIsNotResolvedAsUnqualifiedApi() {
        val api = project.xmakeApi

        assertNull(api.findUnqualifiedApi("name", ApiLookupView.SCRIPT_GLOBAL_ROOT))
    }

    fun testInheritedApiVisibleOnlyInScriptDomain() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {inherit = true})
                    encode({})
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val encodeIdentifier = identifiers("encode").first()
            val api = project.xmakeApi

            assertNotNull(api.findUnqualifiedApi("encode", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile, encodeIdentifier))
            assertNull(api.findUnqualifiedApi("encode", ApiLookupView.DESCRIPTION_GLOBAL_ROOT, xmakeFile, encodeIdentifier))
        }
    }

    fun testInheritedApiDoesNotLeakAcrossSiblingHooks() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.option", {inherit = true})
                end)
                on_config(function (target)
                    show_logo("demo")
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val showLogoIdentifier = identifiers("show_logo").first()
            val api = project.xmakeApi

            assertNull(api.findUnqualifiedApi("show_logo", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile, showLogoIdentifier))
        }
    }

    fun testInheritedApiRequiresFileContextForImportAwareLookup() {
        code {
            """
            target("demo")
                on_load(function (target)
                    import("core.base.option", {inherit = true})
                    show_logo("demo")
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val showLogoIdentifier = identifiers("show_logo").first()
            val api = project.xmakeApi

            assertNull(api.findUnqualifiedApi("show_logo", ApiLookupView.SCRIPT_GLOBAL_ROOT))
            assertNull(api.findUnqualifiedApi("show_logo", ApiLookupView.SCRIPT_GLOBAL_ROOT, place = showLogoIdentifier))
            assertNotNull(api.findUnqualifiedApi("show_logo", ApiLookupView.SCRIPT_GLOBAL_ROOT, xmakeFile, showLogoIdentifier))
        }
    }
}
