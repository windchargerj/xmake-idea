package io.xmake.lang.xmake.analysis.project

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView

class UnqualifiedApiLookupTest : XMakeTestCase() {

    fun testBareScriptInstanceMethodIsNotResolvedAsUnqualifiedApi() {
        val method = identifierAtCaret("na<caret>me()")
        assertNull(VisibleSymbolResolver.resolve(method, ApiLookupView.SCRIPT_GLOBAL_ROOT))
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
            val symbol = VisibleSymbolResolver.resolve(encodeIdentifier, ApiLookupView.SCRIPT_GLOBAL_ROOT)
            assertEquals("core.base.json.encode", (symbol as VisibleSymbol.InheritedApi).api.fullName)
            assertNull(VisibleSymbolResolver.resolve(encodeIdentifier, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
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
            assertNull(VisibleSymbolResolver.resolve(showLogoIdentifier, ApiLookupView.SCRIPT_GLOBAL_ROOT))
        }
    }

    fun testInheritedApiIsVisibleOnlyAfterTheImport() {
        code {
            targetHook(body = """
                show_logo("before")
                import("core.base.option", {inherit = true})
                show_logo("after")
            """)
        }.editor {
            val (before, after) = identifiers("show_logo")
            val script = ApiLookupView.SCRIPT_GLOBAL_ROOT
            assertNull(VisibleSymbolResolver.resolve(before, script))
            val inherited = VisibleSymbolResolver.resolve(after, script) as VisibleSymbol.InheritedApi
            assertEquals("core.base.option.show_logo", inherited.api.fullName)
        }
    }
}
