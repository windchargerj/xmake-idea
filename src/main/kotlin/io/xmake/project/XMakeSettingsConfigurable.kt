/*!A Xmake integration in IntelliJ IDEA/Clion
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Copyright (C) 2015-present, Xmake Open Source Community.
 */

package io.xmake.project

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.options.SearchableConfigurable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogPanel
import com.intellij.openapi.ui.Messages
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.ToolbarDecorator
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.dsl.builder.Align
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.Panel
import com.intellij.ui.dsl.builder.bindItem
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.panel
import io.xmake.native.hasNativeModel
import io.xmake.project.directory.ui.XMakeProjectDirectoryPanel
import io.xmake.project.language.XMakeCatalogRefreshed
import io.xmake.project.language.xmakeCatalogRefreshControl
import io.xmake.project.toolkit.ToolkitListener
import io.xmake.project.toolkit.ToolkitManager
import io.xmake.project.toolkit.ui.ToolkitListItem
import javax.swing.DefaultListModel
import javax.swing.JComponent
import javax.swing.JList

class XMakeSettingsConfigurable(private val project: Project) :
    BoundConfigurable("XMake"), SearchableConfigurable {

    private val settings = XMakeSettings.getInstance(project)
    private var projectDirectoryPanel: XMakeProjectDirectoryPanel? = null
    private val toolkitManager = ToolkitManager.getInstance()
    private val toolkitListModel = DefaultListModel<ToolkitListItem>()
    private var toolkitList: JBList<ToolkitListItem>? = null

    private val pendingToolkitRemovals = mutableSetOf<String>()

    private var lastRefreshResult: JBLabel? = null

    override fun getId(): String = "XMakeSettings"

    override fun createPanel(): DialogPanel {
        val toolkitList = toolkitListComponent()
        this.toolkitList = toolkitList
        refreshToolkitList()

        val projectDirectoryPanel = XMakeProjectDirectoryPanel(project)
        this.projectDirectoryPanel = projectDirectoryPanel

        addToolkitAndCatalogListeners(projectDirectoryPanel)
        val decoratedToolkitList = decoratedToolkitList(toolkitList)

        return panel {
            nativeModelGroup()
            groupRowsRange("Project Directory") {
                projectDirectoryPanel.attachTo(this)
            }
            intelliSenseGroup()
            groupRowsRange("Toolkit", indent = false) {
                row {
                    cell(decoratedToolkitList).align(Align.FILL)
                }.resizableRow()
            }
        }
    }

    /** The one list of registered toolkits, each row named, its kinds grayed. */
    private fun toolkitListComponent(): JBList<ToolkitListItem> =
        JBList(toolkitListModel).apply {
            cellRenderer = object : ColoredListCellRenderer<ToolkitListItem>() {
                override fun customizeCellRenderer(
                    list: JList<out ToolkitListItem>,
                    value: ToolkitListItem?,
                    index: Int,
                    selected: Boolean,
                    hasFocus: Boolean,
                ) {
                    isOpaque = false
                    icon = value?.icon
                    val text = value?.text.orEmpty()
                    val secondaryText = value?.secondaryText
                    val tertiaryText = value?.tertiaryText

                    append(text, SimpleTextAttributes.REGULAR_ATTRIBUTES)
                    if (secondaryText != null)
                        append(" - $secondaryText ", SimpleTextAttributes.REGULAR_ITALIC_ATTRIBUTES)
                    if (tertiaryText != null)
                        append(" $tertiaryText", SimpleTextAttributes.GRAYED_ATTRIBUTES)
                }
            }
        }

    /** The toolkits and the catalog refreshes announce themselves while the page is open. */
    private fun addToolkitAndCatalogListeners(projectDirectoryPanel: XMakeProjectDirectoryPanel) {
        project.messageBus.connect(disposable!!).subscribe(
            ToolkitListener.TOPIC,
            ToolkitListener {
                ApplicationManager.getApplication().invokeLater({
                    if (project.isDisposed) return@invokeLater
                    refreshToolkitList()
                    projectDirectoryPanel.refreshToolkits()
                }, ModalityState.any())
            },
        )
        project.messageBus.connect(disposable!!).subscribe(
            XMakeCatalogRefreshed.TOPIC,
            XMakeCatalogRefreshed.Listener { showLastRefreshResult() },
        )
    }

    /** The toolkit list with the remove action; removing waits for the page's apply. */
    private fun decoratedToolkitList(toolkitList: JBList<ToolkitListItem>): JComponent =
        ToolbarDecorator.createDecorator(toolkitList).apply {
            setRemoveAction {
                val toolkit = (toolkitList.selectedValue as? ToolkitListItem.Entry)?.toolkit
                    ?: return@setRemoveAction
                if (Messages.showYesNoDialog(
                        project,
                        "Unregister '${toolkit.name}'?",
                        "Unregister Toolkit",
                        Messages.getQuestionIcon()
                    ) == Messages.YES
                ) {
                    pendingToolkitRemovals += toolkit.id
                    toolkitListModel.removeElement(toolkitList.selectedValue)
                }
            }
        }.createPanel()

    /** Whether the native XMake project model owns the C/C++ resolve model. */
    private fun Panel.nativeModelGroup() {
        groupRowsRange("Native Project Model") {
            val linked = project.hasNativeModel
            row {
                label(
                    if (linked) {
                        "Linked: the native XMake project model owns the C/C++ resolve model."
                    } else {
                        "Not linked: the compilation database is the active C/C++ model."
                    },
                )
            }
            row {
                label(
                    if (linked) {
                        "<html><span style='color:gray'>Use Tools | Reload/Unlink XMake Project to manage it.</span></html>"
                    } else {
                        "<html><span style='color:gray'>Use Tools | Link XMake Project (or the link banner) to activate it.</span></html>"
                    },
                )
            }
        }
    }

    private fun Panel.intelliSenseGroup() {
        groupRowsRange("IntelliSense") {
            row("Refresh the xmake API catalog:") {
                comboBox(XMakeCatalogRefreshTrigger.entries)
                    .applyToComponent {
                        renderer = object : ColoredListCellRenderer<XMakeCatalogRefreshTrigger>() {
                            override fun customizeCellRenderer(
                                list: JList<out XMakeCatalogRefreshTrigger>,
                                value: XMakeCatalogRefreshTrigger?,
                                index: Int,
                                isSelected: Boolean,
                                cellHasFocus: Boolean,
                            ) {
                                append(value?.optionLabel().orEmpty())
                            }
                        }
                    }
                    .bindItem(
                        { settings.state.catalogRefreshTrigger },
                        { settings.catalogRefreshTrigger(requireNotNull(it)) },
                    )
            }
            row {
                button("Refresh now") {
                    val control = project.xmakeCatalogRefreshControl ?: return@button
                    lastRefreshResult?.text = "Refreshing..."
                    control.requestRefresh()
                }.enabled(project.xmakeCatalogRefreshControl != null)
            }
            row {
                cell(JBLabel().also { lastRefreshResult = it })
                showLastRefreshResult()
            }
            row("Compile commands directory:") {
                textField()
                    .bindText({ settings.state.compileCommandsPath }, { settings.compileCommandsPath(it) })
                    .align(AlignX.FILL)
                    .comment("Directory for the generated compile_commands.json, relative to the project directory.")
            }
            row {
                checkBox("Auto-update compile_commands.json after build")
                    .bindSelected({ settings.state.autoUpdateCompileCommands }, { settings.autoUpdateCompileCommands(it) })
                    .comment(
                        "Ignored while the native XMake project model is linked; " +
                            "use Tools | Update Compile Commands to generate it explicitly.",
                    )
            }
            row {
                checkBox("Link the compilation database automatically")
                    .bindSelected({ settings.state.autoLinkCompilationDatabase }, { settings.autoLinkCompilationDatabase(it) })
            }
        }
    }

    private fun XMakeCatalogRefreshTrigger.optionLabel(): String =
        when (this) {
            XMakeCatalogRefreshTrigger.EVERY_CHANGE -> "On every change"
            XMakeCatalogRefreshTrigger.EXCEPT_SCRIPT_CHANGES -> "On every change except changes to the description"
        }

    override fun getPreferredFocusedComponent(): JComponent? =
        projectDirectoryPanel?.focusableComponent ?: super<BoundConfigurable>.getPreferredFocusedComponent()

    private fun refreshToolkitList() {
        val selectedId = (toolkitList?.selectedValue as? ToolkitListItem.Entry)?.id
        toolkitListModel.clear()
        toolkitManager.registeredToolkits(project)
            .filter { toolkit -> toolkit.id !in pendingToolkitRemovals }
            .forEach { toolkit ->
                toolkitListModel.addElement(ToolkitListItem.Entry(toolkit))
            }
        if (selectedId != null) {
            val selectedIndex = (0 until toolkitListModel.size)
                .firstOrNull { index -> toolkitListModel.getElementAt(index).id == selectedId }
            if (selectedIndex != null) toolkitList?.selectedIndex = selectedIndex
        }
    }

    override fun disposeUIResources() {
        toolkitList = null
        projectDirectoryPanel = null
        lastRefreshResult = null
        super<BoundConfigurable>.disposeUIResources()
    }

    override fun isModified(): Boolean =
        pendingToolkitRemovals.isNotEmpty() ||
                projectDirectoryPanel?.isModified == true ||
                super<BoundConfigurable>.isModified()

    override fun apply() {
        projectDirectoryPanel?.apply()
        super.apply()
        pendingToolkitRemovals.forEach(toolkitManager::unregister)
        pendingToolkitRemovals.clear()
    }

    override fun reset() {
        pendingToolkitRemovals.clear()
        refreshToolkitList()
        projectDirectoryPanel?.reset()
        super<BoundConfigurable>.reset()
        showLastRefreshResult()
    }

    private fun showLastRefreshResult() {
        lastRefreshResult?.text = project.xmakeCatalogRefreshControl?.lastRefreshResult().orEmpty()
    }

    override fun cancel() {
        // Cancelling a modified page does not run reset on this platform.
        pendingToolkitRemovals.clear()
        refreshToolkitList()
    }
}
