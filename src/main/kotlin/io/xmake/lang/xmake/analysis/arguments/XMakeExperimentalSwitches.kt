package io.xmake.lang.xmake.analysis.arguments

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.serviceOrNull
import io.xmake.lang.xmake.language.XMakeExperimentalSettings

/** The switches for the two sources of call answers that are tried out before xmake publishes
 *  parameter metadata of its own: the call shapes transcribed from xmake-docs, and the
 *  parameter names the running xmake reflects. On where no application holds the switch, as
 *  in a test with no IDE: that is the default. */
internal object XMakeExperimentalSwitches {

    val documentedCalls: Boolean
        get() = settings()?.documentedCalls ?: true

    val reflectedParameters: Boolean
        get() = settings()?.reflectedParameters ?: true

    private fun settings(): XMakeExperimentalSettings? =
        ApplicationManager.getApplication()?.serviceOrNull<XMakeExperimentalSettings>()
}
