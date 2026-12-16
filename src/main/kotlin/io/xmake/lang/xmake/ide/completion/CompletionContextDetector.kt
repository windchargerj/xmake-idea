package io.xmake.lang.xmake.ide.completion

import io.xmake.lang.lua.editor.completion.LuaCompletionCandidateSource
import io.xmake.lang.xmake.ide.completion.context.ArgumentContextDetector
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.context.CompletionSyntaxContext
import io.xmake.lang.xmake.ide.completion.member.CompletionMemberAccessAnalyzer
import io.xmake.lang.xmake.ide.completion.site.CompletionSite

internal object CompletionContextDetector {

    fun detect(site: CompletionSite): CompletionContext {
        val position = site.position
        LuaCompletionCandidateSource.labelsAfterGoto(position)?.let { return CompletionContext.GotoLabel(it) }

        val argument = ArgumentContextDetector(site).detect()
        if (argument is CompletionContext.ArgumentValue) return argument
        if (CompletionSyntaxContext.isInsideStringLiteral(position)) return CompletionContext.Unknown
        if (argument != null) return argument

        CompletionMemberAccessAnalyzer.detect(site)?.let { return it }
        // An incomplete or unsupported receiver must never fall through to global names.
        if (site.hasMemberSeparator || !CompletionSyntaxContext.allowsIdentifierCompletion(position)) {
            return CompletionContext.Unknown
        }
        return CompletionContext.Identifier
    }
}
