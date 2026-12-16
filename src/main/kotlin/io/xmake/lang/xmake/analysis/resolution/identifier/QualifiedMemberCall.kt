package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.lua.analysis.calls.LuaCallSyntax
import io.xmake.lang.lua.analysis.calls.LuaIncompleteMemberAccess
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.inference.receiver.MemberReceiverTypeInference
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.lookup.ResolvedApi
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.resolution.MemberReceiver
import io.xmake.lang.xmake.analysis.resolution.memberReceiver
import io.xmake.lang.xmake.analysis.resolution.receiverValue
import io.xmake.lang.xmake.analysis.resolution.toMemberAccess
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.language.XMakeFile

/** A member call remains a member call even if its receiver or its API is unknown. */
internal class QualifiedMemberCall private constructor(
    private val identifier: LuaIdentifier,
    private val context: ApiLookupView,
    private val receiverPath: String?,
    private val receiverSymbol: VisibleSymbol?,
    access: MemberAccess,
) {
    private val analysis = identifier.project.xmakeAnalysis
    val receiver: MemberReceiver = resolveReceiver(access)

    private fun resolveReceiver(access: MemberAccess): MemberReceiver {
        if (receiverPath == null) return MemberReceiver.Unknown
        val value = receiverSymbol?.receiverValue(receiverPath)
        if (value != null) return value.memberReceiver(receiverPath, access)
        if (access != MemberAccess.DOT) return MemberReceiver.Unknown
        val file = identifier.containingFile as? XMakeFile
        return analysis.modules.resolveReceiver(receiverPath, context, file, identifier) ?: MemberReceiver.Unknown
    }

    val resolvedApi: ResolvedApi? by lazy(LazyThreadSafetyMode.NONE) {
        val selector = when (receiver) {
            is MemberReceiver.Instance -> QualifiedApiSelector.InstanceMethod(receiver.type, identifier.name)
            is MemberReceiver.Module -> {
                val binding = receiver.exactBinding
                if (binding != null) return@lazy analysis.imports.resolveMember(binding, identifier.name, context)
                QualifiedApiSelector.ModuleFunction(receiver.path, identifier.name)
            }
            is MemberReceiver.Incompatible, MemberReceiver.Unknown -> return@lazy null
        }
        analysis.catalog.resolveQualifiedSelector(selector, context)?.let { ResolvedApi(it) }
    }

    /** A missing API is conclusive only for a receiver whose members we know. */
    fun isUnresolved(): Boolean {
        if (receiverPath == null || resolvedApi != null) return false
        return when (val type = receiverSymbol?.inferredType) {
            is XMakeType.Module -> !type.hasUnknownMembers
            null, XMakeType.Unknown -> hasVisibleModulePrefix(receiverPath)
            else -> true
        }
    }

    private fun hasVisibleModulePrefix(path: String): Boolean {
        if (receiverSymbol is VisibleSymbol.LuaBinding) return false
        val file = identifier.containingFile as? XMakeFile ?: return false
        return path.split('.').runningFold("") { prefix, segment ->
            if (prefix.isEmpty()) segment else "$prefix.$segment"
        }.drop(1).any { analysis.modules.isVisible(it, context, file, identifier) }
    }

    companion object {
        fun fromPsi(
            name: LuaIdentifier,
            syntax: LuaCallSyntax.MemberCall,
            context: ApiLookupView,
        ): QualifiedMemberCall {
            val receiver = syntax.receiver
            val symbol = receiver?.let { MemberReceiverTypeInference.receiverSymbol(it.root, context) }
            return QualifiedMemberCall(name, context, receiver?.path, symbol, syntax.separator.toMemberAccess())
        }

        fun recovered(name: LuaIdentifier, access: LuaIncompleteMemberAccess, context: ApiLookupView): QualifiedMemberCall {
            // In a.b.c the recovered PSI immediately before the separator may be b, not the binding a.
            val path = access.receiverPath
            val root = access.receiver?.takeIf { it.name == path }
            val symbol = root?.let { MemberReceiverTypeInference.receiverSymbol(it, context) }
                ?: MemberReceiverTypeInference.receiverSymbol(name, path.substringBefore('.'), access.receiverEndOffset, context)
            return QualifiedMemberCall(name, context, path, symbol, access.separator.toMemberAccess())
        }
    }
}
