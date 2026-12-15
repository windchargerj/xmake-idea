package io.xmake.lang.xmake.ide.settings

import com.intellij.ui.ComponentUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.language.XMakeExperimentalSettings
import javax.swing.JCheckBox
import javax.swing.JComponent

/** The Experimental page holds one switch for each source that is not a contract xmake
 *  publishes, and stores what each is set to. */
class XMakeExperimentalConfigurableTest : XMakeTestCase() {

    // JUnit builds the test before setUp() starts the IDE; the service exists only then.
    private lateinit var settings: XMakeExperimentalSettings

    override fun setUp() {
        super.setUp()
        settings = XMakeExperimentalSettings.getInstance()
    }

    override fun tearDown() {
        try {
            settings.loadState(XMakeExperimentalSettings.State())
        } finally {
            super.tearDown()
        }
    }

    fun testThePageStoresTheSwitchAndSaysWhyItExists() {
        val configurable = XMakeExperimentalConfigurable()
        try {
            val component = configurable.createComponent()
            val switch = switches(component).getValue(DOCUMENTED_CALLS)

            assertTrue(switch.isSelected)
            assertFalse(configurable.isModified)
            assertEquals("XMakeExperimentalSettings", configurable.id)

            switch.isSelected = false
            assertTrue(configurable.isModified)
            configurable.apply()
            assertFalse(settings.documentedCalls)

            configurable.reset()
            assertFalse(switch.isSelected)
            assertFalse(configurable.isModified)
        } finally {
            configurable.disposeUIResources()
        }
    }

    /** A page opened after a change shows that change. */
    fun testThePageShowsTheStoredSwitch() {
        settings.loadState(XMakeExperimentalSettings.State(documentedCalls = false))
        val configurable = XMakeExperimentalConfigurable()
        try {
            val component = configurable.createComponent()

            assertFalse(switches(component).getValue(DOCUMENTED_CALLS).isSelected)
            assertFalse(configurable.isModified)
        } finally {
            configurable.disposeUIResources()
        }
    }

    /** The two switches are stored one without the other. */
    fun testTheSecondSwitchIsStoredOnItsOwn() {
        val configurable = XMakeExperimentalConfigurable()
        try {
            val component = configurable.createComponent()
            val switch = switches(component).getValue(REFLECTED_PARAMETERS)

            assertTrue(switch.isSelected)
            switch.isSelected = false
            configurable.apply()

            assertTrue(settings.documentedCalls)
            assertFalse(settings.reflectedParameters)

            settings.loadState(XMakeExperimentalSettings.State())
            configurable.reset()
            assertTrue(switch.isSelected)
            assertFalse(configurable.isModified)
        } finally {
            configurable.disposeUIResources()
        }
    }

    private fun switches(component: JComponent): Map<String, JCheckBox> =
        ComponentUtil.findComponentsOfType(component, JCheckBox::class.java).associateBy { it.text }

    private companion object {
        const val DOCUMENTED_CALLS = "Show parameter names, types, documented values and option keys"
        const val REFLECTED_PARAMETERS = "Show parameter names of instance methods and builtin modules"
    }
}
