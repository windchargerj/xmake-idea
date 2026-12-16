package io.xmake.lang.xmake.ide.settings

import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.options.SearchableConfigurable
import com.intellij.openapi.ui.DialogPanel
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.panel
import io.xmake.lang.xmake.analysis.arguments.DocumentedSignatures
import io.xmake.lang.xmake.language.XMakeExperimentalSettings

/** What is tried out before xmake itself supports it: one switch for each source whose answer is
 *  not a contract xmake publishes. The call shapes transcribed from xmake-docs, and the
 *  parameter names the running xmake reflects. */
class XMakeExperimentalConfigurable : BoundConfigurable("Experimental"), SearchableConfigurable {

    private val settings = XMakeExperimentalSettings.getInstance()

    override fun getId(): String = "XMakeExperimentalSettings"

    override fun createPanel(): DialogPanel = panel {
        group("Call shapes from documentation") {
            row {
                checkBox("Show parameter names, types, documented values and option keys")
                    .bindSelected(
                        { settings.documentedCalls },
                        { settings.documentedCalls(it) },
                    )
                    .comment(documentedCallsComment())
            }
        }
        group("Parameters from the running xmake") {
            row {
                checkBox("Show parameter names of instance methods and builtin modules")
                    .bindSelected(
                        { settings.reflectedParameters },
                        { settings.reflectedParameters(it) },
                    )
                    .comment(reflectedParametersComment())
            }
        }
    }

    private fun reflectedParametersComment(): String =
        "Experimental. For an instance method such as target:fileconfig, and for a function of " +
            "a builtin module such as io.open, the names and the count of its parameters are what " +
            "the xmake in use answers about its own functions. xmake declares no interface for " +
            "that, so the answer can be missing after an xmake update; the call then shows what " +
            "it showed before. A name that only stands for the argument (p, t) is never shown."

    private fun documentedCallsComment(): String {
        val baseline = DocumentedSignatures.baselineVersion?.let { " Its baseline is xmake $it." }.orEmpty()
        return "Experimental. xmake publishes no parameter metadata of its own, so an API's parameters " +
            "come from the xmake-docs snapshot bundled with the plugin.$baseline " +
            "Switched off, an API shows only what xmake itself answers: its name, where it may be called, " +
            "and the values its own checkers accept. Quick documentation keeps its text."
    }
}
