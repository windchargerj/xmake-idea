package io.xmake.lang.xmake.script.modules

import junit.framework.TestCase

class ModulePathHelpersTest : TestCase() {

    fun testModulePathUtilsReturnsDirectChildren() {
        val modules = setOf(
            "core.base.json",
            "core.base.option",
            "core.project",
            "private"
        )

        assertEquals(listOf("base", "project"), ModulePathUtils.childModules(modules, "core"))
        assertEquals(listOf("json", "option"), ModulePathUtils.childModules(modules, "core.base"))
        assertEquals(listOf("core", "private"), ModulePathUtils.childModules(modules, ""))
    }

    fun testChildModulesMatchWholeSegmentsWithOrWithoutATrailingDot() {
        val modules = setOf("core.base64", "core.base.zeta", "core.base.alpha.sub", "core.base.alpha", "core.base")
        val expected = listOf("alpha", "zeta")
        assertEquals(expected, ModulePathUtils.childModules(modules, "core.base"))
        assertEquals(expected, ModulePathUtils.childModules(modules, "core.base."))
    }

    fun testModulePathUtilsIgnoresEmptySegmentChildren() {
        val modules = setOf("core.", ".hidden", "core.base")

        assertEquals(listOf("base"), ModulePathUtils.childModules(modules, "core"))
        assertEquals(listOf("core"), ModulePathUtils.childModules(modules, ""))
    }

    fun testModulePathUtilsConvertsDottedModulePathToSubpath() {
        assertEquals("core/base/option", ModulePathUtils.moduleSubpath("core.base.option"))
    }

    fun testModulePathUtilsPreservesLeadingParentSegmentsInSubpath() {
        assertEquals("../../utils", ModulePathUtils.moduleSubpath("..utils"))
        assertEquals("../../../config", ModulePathUtils.moduleSubpath("...config"))
        assertEquals("../../core/base", ModulePathUtils.moduleSubpath("..core.base"))
    }

    fun testModulePathUtilsTrimsTrailingDirectorySeparatorInSubpath() {
        assertEquals("core/base", ModulePathUtils.moduleSubpath("core.base."))
    }

    fun testApiNameSplitHelpersReturnContainerAndMember() {
        assertEquals("target" to "set_kind", "target.set_kind".splitByDot())
        assertEquals("core" to "base.json", "core.base.json".splitByDot())
        assertEquals("core.base" to "json", "core.base.json".splitByLastDot())
        assertEquals("target" to "name", "target:name".splitByColon())
    }

    fun testApiNameSplitHelpersTreatMissingContainerAsTopLevel() {
        assertEquals(null to "set_project", "set_project".splitByDot())
        assertEquals(null to "set_project", "set_project".splitByLastDot())
        assertEquals(null to "set_project", "set_project".splitByColon())
    }
}
