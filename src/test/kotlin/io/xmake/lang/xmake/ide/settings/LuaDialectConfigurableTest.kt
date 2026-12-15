package io.xmake.lang.xmake.ide.settings

import com.intellij.ui.ComponentUtil
import com.intellij.ui.components.JBLabel
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.dialect.LuaDialect
import io.xmake.lang.xmake.language.ProjectLuaDialect
import io.xmake.lang.xmake.language.luaDialect
import javax.swing.JComboBox
import javax.swing.JComponent

/** The page follows the project's xmake by default, stores the dialect chosen, and names the
 *  dialect in use. */
class LuaDialectConfigurableTest : XMakeTestCase() {

    fun testThePageFollowsXmakeUntilAFixedDialectIsStored() {
        val configurable = LuaDialectConfigurable(project)
        try {
            assertNull(dialectChoiceOf(configurable.createComponent()).selectedItem)
            assertFalse(configurable.isModified)
        } finally {
            configurable.disposeUIResources()
        }
    }

    /** The page stores the chosen dialect, and names the dialect in use once more after it
     *  applied the choice. */
    fun testThePageStoresTheChosenDialect() {
        val configurable = LuaDialectConfigurable(project)
        try {
            val component = configurable.createComponent()
            val choice = dialectChoiceOf(component)

            choice.selectedItem = LuaDialect.LUA_5_4
            assertTrue(configurable.isModified)
            configurable.apply()

            assertEquals(LuaDialect.LUA_5_4, project.luaDialect.state.luaDialect)
            assertEquals("In use: Lua 5.4, fixed here", inUseLabels(component).single())
        } finally {
            configurable.disposeUIResources()
        }
    }

    /** A page opened after a change shows that change, and names the dialect in use. */
    fun testThePageShowsTheStoredDialectAndTheOneInUse() {
        project.luaDialect.loadState(ProjectLuaDialect.State(luaDialect = LuaDialect.LUAJIT))
        val configurable = LuaDialectConfigurable(project)
        try {
            val component = configurable.createComponent()

            assertEquals(LuaDialect.LUAJIT, dialectChoiceOf(component).selectedItem)
            assertFalse(configurable.isModified)
            assertEquals("In use: LuaJIT, fixed here", inUseLabels(component).single())
        } finally {
            configurable.disposeUIResources()
        }
    }

    /** The page's one list of choices that offers the Lua dialects behind "follow xmake". */
    private fun dialectChoiceOf(component: JComponent): JComboBox<*> =
        ComponentUtil.findComponentsOfType(component, JComboBox::class.java)
            .single { box -> (0 until box.itemCount).map(box::getItemAt) == FOLLOW_XMAKE_LIST }

    private fun inUseLabels(component: JComponent): List<String> =
        ComponentUtil.findComponentsOfType(component, JBLabel::class.java)
            .map { it.text }
            .filter { it.startsWith("In use: ") }

    private companion object {
        /** No item of its own is "follow xmake". */
        val FOLLOW_XMAKE_LIST: List<LuaDialect?> = listOf(null) + LuaDialect.entries
    }
}
