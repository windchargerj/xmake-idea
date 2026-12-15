package io.xmake.lang.xmake.analysis.project

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.project.language.XMakeApis

/**
 * The conservative object typing boundary: a name resolves to a module type only when the
 * catalog knows a builtin module of that name. Instance method names are proven by
 * `xmake show -l apis`, their return types are not, so none are synthesized here.
 */
class XMakeProjectSemanticsResolveTypeTest : XMakeTestCase() {

    fun testDoesNotExposeScriptOnlyModuleInDescriptionDomain() {
        assertNull(project.xmakeApi.resolveType("io", ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertNotNull(project.xmakeApi.resolveType("io", ApiLookupView.SCRIPT_GLOBAL_ROOT))
    }

    fun testDoesNotInferBareXMakeInstanceWithoutLuaBinding() {
        assertNull(project.xmakeApi.resolveType("target", ApiLookupView.SCRIPT_GLOBAL_ROOT))
        assertNull(project.xmakeApi.resolveType("package", ApiLookupView.SCRIPT_GLOBAL_ROOT))
    }

    fun testRefreshesAfterApiReload() {
        assertNotNull(project.xmakeApi.resolveType("os", ApiLookupView.SCRIPT_GLOBAL_ROOT))

        publishXMakeApis(XMakeApis(
            scriptBuiltinModuleApis = listOf("freshmod.call")
        ))

        assertNull(project.xmakeApi.resolveType("os", ApiLookupView.SCRIPT_GLOBAL_ROOT))
        val refreshedType = project.xmakeApi.resolveType("freshmod", ApiLookupView.SCRIPT_GLOBAL_ROOT) as? XMakeType.Module
        assertNotNull(refreshedType)
        assertEquals("freshmod", refreshedType?.path?.value)
    }
}
