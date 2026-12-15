package io.xmake.lang.xmake.ide.reference

import com.intellij.pom.PomDeclarationSearcher
import com.intellij.pom.PomTarget
import com.intellij.psi.ManipulatableTarget
import com.intellij.psi.PsiElement
import com.intellij.util.Consumer
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclaredNames

/** Declares to the platform the name a declaring call writes, `target("core")`: the caret is on
 *  that name when the IDE renames it, though the content of a string is no named element. */
class XMakeDeclaredNameDeclarationSearcher : PomDeclarationSearcher() {

    override fun findDeclarationsAt(element: PsiElement, offsetInElement: Int, consumer: Consumer<in PomTarget>) {
        XMakeDeclaredNames.declarationNameAround(element)?.let { consumer.consume(ManipulatableTarget(it)) }
    }
}
