package io.xmake.lang.xmake.ide.completion

import com.intellij.codeInsight.completion.CompletionContributor
import com.intellij.codeInsight.completion.CompletionType
import com.intellij.openapi.project.DumbAware
import com.intellij.patterns.PlatformPatterns
import io.xmake.lang.xmake.language.XMakeLanguage

class XMakeCompletionContributor : CompletionContributor(), DumbAware {

    init {
        val basePattern = PlatformPatterns.psiElement()
            .withLanguage(XMakeLanguage.INSTANCE)

        extend(CompletionType.BASIC, basePattern, XMakeCompletionProvider())
    }
}
