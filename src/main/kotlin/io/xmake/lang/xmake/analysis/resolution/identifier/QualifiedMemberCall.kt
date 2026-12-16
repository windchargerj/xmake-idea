package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.lua.analysis.calls.LuaCallSyntax
import io.xmake.lang.lua.analysis.calls.LuaIncompleteMemberAccess
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.inference.receiver.MemberReceiverTypeInference
import io.xmake.lang.xmake.analysis.lookup.ImportedModuleBinding
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.lookup.ResolvedApi
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.resolution.MemberReceiver
import io.xmake.lang.xmake.analysis.resolution.memberReceiver
import io.xmake.lang.xmake.analysis.resolution.toMemberAccess
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.isModuleLike

/** A member call remains a member call even if its receiver or its API is unknown. */
internal class QualifiedMemberCall private constructor(
    private val identifier: LuaIdentifier,
    private val context: ApiLookupView,
    path: String?,
    root: VisibleSymbol?,
    access: MemberAccess,
) {
    private val catalog = identifier.project.xmakeAnalysis.catalog

    val receiver = if (path == null || root == null) {
        MemberReceiver.Unknown
    } else {
        root.memberReceiver(path, access, catalog, context)
    }

    val resolvedApi: ResolvedApi? by lazy(LazyThreadSafetyMode.NONE) {
        val selector = when (receiver) {
            is MemberReceiver.Instance -> QualifiedApiSelector.InstanceMethod(receiver.type, identifier.name)
            is MemberReceiver.Module -> {
                val binding = receiver.exactBinding
                if (binding != null) return@lazy binding.resolveMember(identifier.name, catalog, context)
                QualifiedApiSelector.ModuleFunction(receiver.path, identifier.name)
            }
            is MemberReceiver.Incompatible, MemberReceiver.Unknown -> return@lazy null
        }
        catalog.resolveQualifiedSelector(selector, context)?.let { ResolvedApi(it) }
    }

    /** A missing API is conclusive only for a receiver whose members we know. */
    fun isUnresolved(): Boolean {
        if (resolvedApi != null) return false
        val value = when (receiver) {
            MemberReceiver.Unknown -> return false
            is MemberReceiver.Instance -> return true
            is MemberReceiver.Module -> receiver.value
            is MemberReceiver.Incompatible -> receiver.value
        }
        return when (val type = value.type) {
            is XMakeType.Module -> !type.hasUnknownMembers
            is XMakeType.Instance, XMakeType.Function -> true
            XMakeType.Unknown -> {
                // Installed directories can expose a catalog tree despite having no Lua type.
                val binding = value.importedModule ?: return false
                binding.kind == ImportedObjectKind.DIRECTORY && !binding.isLocal &&
                    catalog.hasExtensionModuleOrChildren(binding.modulePath.value)
            }
        }
    }

    companion object {
        fun fromPsi(
            name: LuaIdentifier,
            syntax: LuaCallSyntax.MemberCall,
            context: ApiLookupView,
        ): QualifiedMemberCall {
            val receiver = syntax.receiver
            val root = receiver?.let { MemberReceiverTypeInference.receiverSymbol(it.root, context) }
            return QualifiedMemberCall(name, context, receiver?.path, root, syntax.separator.toMemberAccess())
        }

        fun recovered(name: LuaIdentifier, access: LuaIncompleteMemberAccess, context: ApiLookupView): QualifiedMemberCall {
            // In a.b.c the recovered PSI immediately before the separator may be b, not the binding a.
            val path = access.receiverPath
            val root = access.receiver?.takeIf { it.name == path }
            val symbol = if (root != null) {
                MemberReceiverTypeInference.receiverSymbol(root, context)
            } else {
                MemberReceiverTypeInference.receiverSymbol(name, path.substringBefore('.'), access.receiverEndOffset, context)
            }
            return QualifiedMemberCall(name, context, path, symbol, access.separator.toMemberAccess())
        }
    }
}

internal fun ImportedModuleBinding.resolveMember(
    name: String,
    catalog: ProjectApiCatalog,
    context: ApiLookupView,
): ResolvedApi? {
    if (!context.hasScriptScope || !kind.isModuleLike) return null
    if (isCatalogNamespace) {
        val selector = QualifiedApiSelector.ModuleFunction(modulePath, name)
        return catalog.resolveQualifiedSelector(selector, context)?.let { ResolvedApi(it) }
    }

    val declaration = memberDeclarations.firstOrNull { it.name == name }
    val api = apis.firstOrNull { it.name == name }
        ?: declaration?.let { ApiModel.luaModuleExport(modulePath, name) }
        ?: return null
    return ResolvedApi(api, declaration)
}
