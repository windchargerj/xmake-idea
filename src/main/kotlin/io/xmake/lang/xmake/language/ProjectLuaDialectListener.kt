package io.xmake.lang.xmake.language

import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.catalog.XMakeEngineListener

/** Carries the catalog's word of another Lua engine to the Lua dialect of the project; the
 *  plugin descriptor registers it under the catalog's port. */
class ProjectLuaDialectListener(private val project: Project) : XMakeEngineListener {
    override fun luaEngineChanged() = project.luaDialect.luaEngineChanged()
}
