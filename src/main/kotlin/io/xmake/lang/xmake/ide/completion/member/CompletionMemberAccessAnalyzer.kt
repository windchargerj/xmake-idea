package io.xmake.lang.xmake.ide.completion.member

import io.xmake.lang.xmake.analysis.lookup.InferredValue
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.resolution.MemberReceiver
import io.xmake.lang.xmake.analysis.resolution.memberReceiver
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.site.CompletionSite
import io.xmake.lang.xmake.ide.completion.site.MemberAccessSyntax

internal object CompletionMemberAccessAnalyzer {

    fun detect(site: CompletionSite): CompletionContext.MemberAccess? {
        val syntax = site.memberAccess ?: return null
        val receiver = CompletionReceiverResolver.inferReceiver(
            syntax, site.position, site.originalXMakeFile, site.completionView,
        )
        if (receiver != null) return membersOf(receiver, syntax)

        // Only an unbound dotted receiver may fall back to a visible module by name.
        if (syntax.separator != MemberAccess.DOT || syntax.receiverPath.isBlank()) return null
        if (!isVisibleModule(site, syntax.receiverPath)) return null
        return CompletionContext.MemberAccess.Module(syntax.receiverPath)
    }

    // A binding with an unknown type still shadows modules of the same name.
    internal fun membersOf(value: InferredValue, syntax: MemberAccessSyntax): CompletionContext.MemberAccess? =
        when (val receiver = value.memberReceiver(syntax.receiverPath, syntax.separator)) {
            is MemberReceiver.Module -> CompletionContext.MemberAccess.Module(syntax.receiverPath, receiver)
            is MemberReceiver.Instance -> CompletionContext.MemberAccess.Instance(receiver.type)
            is MemberReceiver.Incompatible, MemberReceiver.Unknown -> null
        }

    fun isVisibleModule(site: CompletionSite, moduleName: String): Boolean =
        site.project.xmakeAnalysis.modules.isVisiblePath(moduleName, site.completionView, site.moduleLookupFile, site.position)
}
