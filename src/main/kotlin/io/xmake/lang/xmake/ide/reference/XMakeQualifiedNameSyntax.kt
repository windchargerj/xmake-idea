package io.xmake.lang.xmake.ide.reference

import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.xmake.analysis.description.project.qualifiedNameOrNull

/** The syntax a declared-name string must satisfy before the IDE treats its last segment as a
 *  short name. `a::b` is qualified; empty segments such as `::b` and `a::` name nothing. */
internal object XMakeQualifiedNameSyntax {

    fun isValidShortName(name: String): Boolean =
        name.isNotBlank() && !name.contains("::")

    fun isValid(content: String): Boolean = qualifiedNameOrNull(content) != null

    fun contentOf(string: LuaString): String? =
        LuaStaticStringLiterals.exactUnescapedStaticContentText(string)
            ?.takeIf(::isValid)
}
