package io.xmake.lang.xmake.ide.settings

import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.options.SearchableConfigurable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogPanel
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.components.JBLabel
import com.intellij.ui.dsl.builder.bindItem
import com.intellij.ui.dsl.builder.panel
import io.xmake.lang.lua.dialect.LuaDialect
import io.xmake.lang.xmake.language.luaDialect
import javax.swing.JList

/** The page that fixes the Lua dialect a project's files are parsed as, or follows its xmake. */
class LuaDialectConfigurable(private val project: Project) : BoundConfigurable("Lua"), SearchableConfigurable {

    private val dialect = project.luaDialect
    private var dialectInUse: JBLabel? = null

    override fun getId(): String = "XMakeLuaDialectSettings"

    override fun createPanel(): DialogPanel = panel {
        row("Lua dialect:") {
            comboBox(listOf<LuaDialect?>(null) + LuaDialect.entries)
                .applyToComponent {
                    renderer = object : ColoredListCellRenderer<LuaDialect?>() {
                        override fun customizeCellRenderer(
                            list: JList<out LuaDialect?>,
                            value: LuaDialect?,
                            index: Int,
                            isSelected: Boolean,
                            cellHasFocus: Boolean,
                        ) {
                            append(value?.label ?: FOLLOW_XMAKE)
                        }
                    }
                }
                .bindItem(
                    { dialect.state.luaDialect },
                    { dialect.fix(it) },
                )
        }
        row {
            cell(JBLabel(dialect.inUse()).also { dialectInUse = it })
        }
    }

    override fun apply() {
        super<BoundConfigurable>.apply()
        showLuaDialectInUse()
    }

    override fun reset() {
        super<BoundConfigurable>.reset()
        showLuaDialectInUse()
    }

    override fun disposeUIResources() {
        dialectInUse = null
        super<BoundConfigurable>.disposeUIResources()
    }

    private fun showLuaDialectInUse() {
        dialectInUse?.text = dialect.inUse()
    }

    private companion object {
        const val FOLLOW_XMAKE = "Follow xmake"
    }
}
