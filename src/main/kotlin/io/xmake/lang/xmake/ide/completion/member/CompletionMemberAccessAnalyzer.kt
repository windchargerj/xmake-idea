package io.xmake.lang.xmake.ide.completion.member

import io.xmake.lang.xmake.analysis.lookup.ImportedModuleBinding
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.resolution.member.MemberCallClassifier
import io.xmake.lang.xmake.analysis.resolution.member.MemberReceiver
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.site.CompletionSite
import io.xmake.lang.xmake.ide.completion.site.MemberAccessSyntax
import io.xmake.lang.xmake.script.modules.ImportedObjectKind

internal object CompletionMemberAccessAnalyzer {

    fun detect(site: CompletionSite): CompletionContext.MemberAccess? {
        val syntax = site.memberAccess ?: return null
        val receiver = CompletionReceiverResolver.inferReceiver(
            syntax, site.position, site.originalXMakeFile, site.completionView,
        )
        if (receiver != null) return membersOf(receiver.type, syntax, receiver.importedModule)

        // Only an unbound dotted receiver may fall back to a visible module by name.
        if (syntax.separator != MemberAccess.DOT || syntax.receiverPath.isBlank()) return null
        if (!isVisibleModule(site, syntax.receiverPath)) return null
        return CompletionContext.MemberAccess.Module(syntax.receiverPath)
    }

    // A binding with an unknown type still shadows modules of the same name.
    internal fun membersOf(
        type: XMakeType,
        syntax: MemberAccessSyntax,
        binding: ImportedModuleBinding? = null,
    ): CompletionContext.MemberAccess? {
        if (binding?.kind == ImportedObjectKind.DIRECTORY && syntax.separator == MemberAccess.DOT) {
            return CompletionContext.MemberAccess.Module(syntax.expandBinding(binding.modulePath.value), binding = binding)
        }
        return when (val receiver = MemberCallClassifier.classifyReceiver(type, syntax.separator)) {
            is MemberReceiver.Module -> CompletionContext.MemberAccess.Module(
                modulePath = syntax.expandBinding(receiver.path.value),
                hasUnknownMembers = type is XMakeType.Module && type.hasUnknownMembers,
                binding = binding,
            )
            is MemberReceiver.Instance -> CompletionContext.MemberAccess.Instance(receiver.type)
            MemberReceiver.Incompatible, MemberReceiver.Unknown -> null
        }
    }

    fun isVisibleModule(site: CompletionSite, moduleName: String): Boolean =
        site.project.xmakeAnalysis.modules.isVisiblePath(moduleName, site.completionView, site.moduleLookupFile, site.position)
}
