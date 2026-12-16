package io.xmake.project

import com.intellij.openapi.components.service
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.ComponentUtil
import com.intellij.ui.components.JBLabel
import com.intellij.util.xmlb.XmlSerializer
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.project.language.XMakeApis
import io.xmake.project.language.XMakeRuntimeCatalogService
import io.xmake.project.profile.XMakeBuildProfile
import io.xmake.project.profile.xmakeBuildProfiles
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JComponent

class XMakeSettingsTest : BasePlatformTestCase() {

    fun testTheTriggerDefaultsToEveryChange() {
        assertEquals(XMakeCatalogRefreshTrigger.EVERY_CHANGE, XMakeSettings.State().catalogRefreshTrigger)
    }

    /** The stored form carries each property as a named option, the trigger by its name, and
     *  reads the whole state back. */
    fun testTheStateSurvivesItsStoredForm() {
        val state = XMakeSettings.State(
            compileCommandsPath = "build/cc.json",
            autoUpdateCompileCommands = false,
            autoLinkCompilationDatabase = false,
            catalogRefreshTrigger = EXCEPT,
        )

        val stored = XmlSerializer.serialize(state)
        val trigger = stored.getChildren("option").single { it.getAttributeValue("name") == "catalogRefreshTrigger" }
        assertEquals(EXCEPT.name, trigger.getAttributeValue("value"))
        assertEquals(state, XmlSerializer.deserialize(stored, XMakeSettings.State::class.java))
    }

    /** The settings page shows the trigger the project stores, and stores the one chosen. */
    fun testTheSettingsPageStoresTheChosenTrigger() {
        val settings = XMakeSettings.getInstance(project)
        settings.loadState(XMakeSettings.State())
        val configurable = XMakeSettingsConfigurable(project)
        try {
            val trigger = triggerChoiceOf(configurable.createComponent())
            assertEquals(EVERY_CHANGE, trigger.selectedItem)
            assertFalse(configurable.isModified)

            trigger.selectedItem = EXCEPT
            assertTrue(configurable.isModified)
            configurable.apply()
            assertEquals(EXCEPT, settings.state.catalogRefreshTrigger)
        } finally {
            configurable.disposeUIResources()
        }
    }

    /** A page opened after a change shows that change, not the default. */
    fun testTheSettingsPageShowsWhatTheProjectStores() {
        val settings = XMakeSettings.getInstance(project)
        settings.loadState(XMakeSettings.State(catalogRefreshTrigger = EXCEPT))
        val configurable = XMakeSettingsConfigurable(project)
        try {
            assertEquals(EXCEPT, triggerChoiceOf(configurable.createComponent()).selectedItem)
            assertFalse(configurable.isModified)
        } finally {
            configurable.disposeUIResources()
        }
    }

    /** The page tells the result of the last refresh, says a refresh is on its way as soon
     *  as it is asked for, and tells the new outcome once it is in. The refresh asked for
     *  here is waited for: one still on its way when the test ends would run in the next. */
    fun testTheSettingsPageTellsTheResultOfTheLastRefresh() {
        val service = project.service<XMakeCatalogSource>() as XMakeRuntimeCatalogService
        val profiles = project.xmakeBuildProfiles
        val original = profiles.profiles
        val configurable = XMakeSettingsConfigurable(project)
        try {
            // Establish the same command context for the recorded answer and the retry.
            profiles.replaceProfiles(listOf(XMakeBuildProfile(id = "settings")))
            service.requestRefresh()
            val initialDeadline = System.currentTimeMillis() + 10_000
            while (service.refreshPending && System.currentTimeMillis() < initialDeadline) {
                PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
                Thread.sleep(20)
            }
            assertFalse("initial refresh did not finish", service.refreshPending)
            assertTrue(service.editorsShowNoXmake())
            service.recordApiSuccess(service.nextApiGeneration(), XMakeApis(xmakeVersion = "xmake v3.1.2+"))
            val catalog = service.apiCatalog()
            val component = configurable.createComponent()

            assertEquals("Last refresh: OK, xmake v3.1.2+.", refreshResultOf(component).text)

            refreshNowButtonOf(component).doClick()
            assertEquals("Refreshing...", refreshResultOf(component).text)

            val settled =
                "Last refresh failed (no build profile selects an xmake); the previous answer is still in use."
            val deadline = System.currentTimeMillis() + 10_000
            while (refreshResultOf(component).text != settled && System.currentTimeMillis() < deadline) {
                PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
                Thread.sleep(20)
            }

            assertEquals(settled, refreshResultOf(component).text)
            assertSame(catalog, service.apiCatalog())
        } finally {
            configurable.disposeUIResources()
            profiles.replaceProfiles(original)
        }
    }

    /** The page's one list of choices that offers exactly the triggers. */
    private fun triggerChoiceOf(component: JComponent?): JComboBox<*> =
        ComponentUtil.findComponentsOfType(component, JComboBox::class.java)
            .single { box -> (0 until box.itemCount).map(box::getItemAt) == XMakeCatalogRefreshTrigger.entries.toList() }

    private fun refreshNowButtonOf(component: JComponent): JButton =
        ComponentUtil.findComponentsOfType(component, JButton::class.java).single { it.text == "Refresh now" }

    /** The page's one line that tells of a refresh, whichever it tells of. */
    private fun refreshResultOf(component: JComponent): JBLabel =
        ComponentUtil.findComponentsOfType(component, JBLabel::class.java).single { label ->
            label.text.startsWith("Last refresh") ||
                label.text.startsWith("Not refreshed") ||
                label.text.startsWith("Waiting for") ||
                label.text == "Refreshing..."
        }

    private companion object {
        val EVERY_CHANGE = XMakeCatalogRefreshTrigger.EVERY_CHANGE
        val EXCEPT = XMakeCatalogRefreshTrigger.EXCEPT_SCRIPT_CHANGES
    }
}
