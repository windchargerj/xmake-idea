package io.xmake.lang.xmake.ide.annotation.policy

import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.HighlightSeverity
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.xmake.analysis.description.policy.PsiDescriptionPolicyNameExtractor
import io.xmake.lang.xmake.catalog.knownPolicyNames
import io.xmake.lang.xmake.language.xmakeCatalogSource

object XMakePolicyAnnotationStage {

    fun annotate(element: LuaString, holder: AnnotationHolder) {
        val policyName = PsiDescriptionPolicyNameExtractor.staticPolicyName(element) ?: return
        val knownPolicies = element.project.xmakeCatalogSource.knownPolicyNames() ?: return
        if (policyName in knownPolicies) {
            return
        }

        holder.newAnnotation(HighlightSeverity.WARNING, "Unknown Xmake policy '$policyName'")
            .range(element.textRange)
            .create()
    }
}
