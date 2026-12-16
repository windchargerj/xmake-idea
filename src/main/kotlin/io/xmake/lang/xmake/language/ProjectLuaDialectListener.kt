package io.xmake.lang.xmake.language

import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.catalog.XMakeEngineListener

class ProjectLuaDialectListener(private val project: Project) : XMakeEngineListener {
    override fun luaEngineChanged() = project.luaDialect.luaEngineChanged()
}
