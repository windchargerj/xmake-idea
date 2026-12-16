package io.xmake.lang.xmake.catalog

/** A change of Lua engine may require reparsing the project's files. */
fun interface XMakeEngineListener {
    fun luaEngineChanged()
}
