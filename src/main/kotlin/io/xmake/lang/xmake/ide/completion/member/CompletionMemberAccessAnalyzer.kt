package io.xmake.lang.xmake.ide.completion.member

import io.xmake.lang.xmake.analysis.inference.receiver.MemberReceiverTypeInference
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.MemberReceiver
import io.xmake.lang.xmake.analysis.resolution.memberReceiver
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.site.CompletionSite

internal object CompletionMemberAccessAnalyzer {

    fun detect(site: CompletionSite): CompletionContext.MemberAccess? {
        val syntax = site.memberAccess ?: return null
        val root = MemberReceiverTypeInference.receiverSymbol(
            site.receiverPosition, syntax.bindingName, context = site.memberView,
        ) ?: return null
        val receiver = root.memberReceiver(
            syntax.receiverPath, syntax.separator, site.project.xmakeAnalysis.catalog, site.memberView,
        )
        return membersOf(receiver)
    }

    internal fun membersOf(receiver: MemberReceiver): CompletionContext.MemberAccess? =
        when (receiver) {
            is MemberReceiver.Module -> CompletionContext.MemberAccess.Module(receiver)
            is MemberReceiver.Instance -> CompletionContext.MemberAccess.Instance(receiver.type)
            is MemberReceiver.Incompatible, MemberReceiver.Unknown -> null
        }
}
