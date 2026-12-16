package io.xmake.lang.xmake.analysis.arguments

import org.junit.Assert.assertEquals
import org.junit.Test

class XMakeDeclaredNameArgumentsTest {

    @Test
    fun fixedNameApisKeepTheirKindAcrossAllArguments() {
        val roles = mapOf(
            "add_options" to ArgumentRole.OPTION_NAME,
            "set_options" to ArgumentRole.OPTION_NAME,
            "add_rules" to ArgumentRole.RULE_NAME,
            "set_rules" to ArgumentRole.RULE_NAME,
            "add_packages" to ArgumentRole.PACKAGE_NAME,
            "add_requires" to ArgumentRole.PACKAGE_NAME,
            "add_requireconfs" to ArgumentRole.PACKAGE_NAME,
        )
        for ((api, role) in roles) {
            for (position in 0..2) {
                assertEquals("$api at $position", role, ArgumentRoles.roleAt(api, position, "target"))
            }
        }
    }

    @Test
    fun laterDependenciesStillUseTheEnclosingKind() {
        assertEquals(ArgumentRole.TARGET_NAME, ArgumentRoles.roleAt("add_deps", 1, "target"))
        assertEquals(ArgumentRole.OPTION_NAME, ArgumentRoles.roleAt("add_deps", 1, "option"))
        assertEquals(ArgumentRole.RULE_NAME, ArgumentRoles.roleAt("add_deps", 1, "rule"))
        assertEquals(ArgumentRole.PACKAGE_NAME, ArgumentRoles.roleAt("add_deps", 1, "package"))
        assertEquals(ArgumentRole.NONE, ArgumentRoles.roleAt("add_deps", 1))
    }
}
