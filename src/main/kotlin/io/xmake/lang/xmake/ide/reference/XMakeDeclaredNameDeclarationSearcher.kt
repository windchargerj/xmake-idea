package io.xmake.lang.xmake.ide.reference

import com.intellij.pom.PomDeclarationSearcher
import com.intellij.pom.PomTarget
import com.intellij.psi.ManipulatableTarget
import com.intellij.psi.PsiElement
import com.intellij.util.Consumer
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations

/** Exposes the name string in calls such as `target("core")` as a rename target. */
class XMakeDeclaredNameDeclarationSearcher : PomDeclarationSearcher() {

    override fun findDeclarationsAt(element: PsiElement, offsetInElement: Int, consumer: Consumer<in PomTarget>) {
        XMakeDeclarations.declarationStringAt(element)?.let { consumer.consume(ManipulatableTarget(it)) }
    }
}
