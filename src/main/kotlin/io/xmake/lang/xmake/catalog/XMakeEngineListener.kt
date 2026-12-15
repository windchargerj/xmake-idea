package io.xmake.lang.xmake.catalog

/** Wants to know when the xmake in use reports another Lua engine than it did. The language
 *  support answers, since its files parse by that engine. */
fun interface XMakeEngineListener {
    fun luaEngineChanged()
}
