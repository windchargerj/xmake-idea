package io.xmake.lang.xmake.analysis.project

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.project.language.XMakeApis

/**
 * The conservative object typing boundary: a name resolves to a module type only when the
 * catalog knows a builtin module of that name. Instance method names are proven by
 * `xmake show -l apis`, their return types are not, so none are synthesized here.
 */
class ProjectApiTypeResolutionTest : XMakeTestCase() {

    fun testDoesNotExposeScriptOnlyModuleInDescriptionDomain() {
        assertNull(project.xmakeAnalysis.catalog.resolveType("io", ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertNotNull(project.xmakeAnalysis.catalog.resolveType("io", ApiLookupView.SCRIPT_GLOBAL_ROOT))
    }

    fun testDoesNotInferBareXMakeInstanceWithoutLuaBinding() {
        assertNull(project.xmakeAnalysis.catalog.resolveType("target", ApiLookupView.SCRIPT_GLOBAL_ROOT))
        assertNull(project.xmakeAnalysis.catalog.resolveType("package", ApiLookupView.SCRIPT_GLOBAL_ROOT))
    }

    fun testRefreshesAfterApiReload() {
        assertNotNull(project.xmakeAnalysis.catalog.resolveType("os", ApiLookupView.SCRIPT_GLOBAL_ROOT))

        publishXMakeApis(XMakeApis(
            scriptBuiltinModuleApis = listOf("freshmod.call")
        ))

        assertNull(project.xmakeAnalysis.catalog.resolveType("os", ApiLookupView.SCRIPT_GLOBAL_ROOT))
        val refreshedType = project.xmakeAnalysis.catalog.resolveType("freshmod", ApiLookupView.SCRIPT_GLOBAL_ROOT) as? XMakeType.Module
        assertNotNull(refreshedType)
        assertEquals("freshmod", refreshedType?.path?.value)
    }
}
