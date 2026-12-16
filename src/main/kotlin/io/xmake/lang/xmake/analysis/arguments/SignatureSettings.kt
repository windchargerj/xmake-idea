package io.xmake.lang.xmake.analysis.arguments

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.serviceOrNull
import io.xmake.lang.xmake.language.XMakeExperimentalSettings

/** Both sources default to enabled when no IDE settings service is available. */
internal object SignatureSettings {

    val documentedCalls: Boolean
        get() = settings()?.documentedCalls ?: true

    val reflectedParameters: Boolean
        get() = settings()?.reflectedParameters ?: true

    private fun settings(): XMakeExperimentalSettings? =
        ApplicationManager.getApplication()?.serviceOrNull<XMakeExperimentalSettings>()
}
