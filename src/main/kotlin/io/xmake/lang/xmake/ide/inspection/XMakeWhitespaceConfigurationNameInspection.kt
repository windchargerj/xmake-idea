package io.xmake.lang.xmake.ide.inspection

import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.analysis.validation.identifier.blankConfigurationName

class XMakeWhitespaceConfigurationNameInspection : LocalInspectionTool() {
    override fun buildVisitor(holder: ProblemsHolder, isOnTheFly: Boolean): PsiElementVisitor =
        object : PsiElementVisitor() {
            override fun visitElement(element: PsiElement) {
                val name = (element as? LuaStatement)?.blankConfigurationName() ?: return
                holder.registerProblem(name, "Use a visible configuration name")
            }
        }
}
