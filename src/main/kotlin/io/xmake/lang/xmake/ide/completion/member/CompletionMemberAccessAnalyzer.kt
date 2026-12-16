package io.xmake.lang.xmake.ide.completion.member

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.resolution.member.MemberCallClassifier
import io.xmake.lang.xmake.analysis.resolution.member.MemberReceiver
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.context.completionFileOf
import io.xmake.lang.xmake.language.XMakeFile

internal object CompletionMemberAccessAnalyzer {

    fun detectContext(
        position: PsiElement,
        typedAccess: MemberAccessSyntax?,
        originalFile: XMakeFile? = null,
        apiContext: ApiLookupView
    ): CompletionContext.MemberAccess? {
        val syntax = typedAccess ?: MemberAccessSyntaxDetector.fromPsi(position) ?: return null
        val type = CompletionReceiverResolver.inferReceiverType(syntax, position, originalFile, apiContext)
        if (type != null) return membersOf(type, syntax)

        // Only an unbound dotted receiver may fall back to a visible module by name.
        if (syntax.separator != MemberAccess.DOT || syntax.receiverPath.isBlank()) return null
        if (!isVisibleModule(syntax.receiverPath, position, originalFile, apiContext)) return null
        return CompletionContext.MemberAccess.Module(syntax.receiverPath)
    }

    // A binding with an unknown type still shadows modules of the same name.
    internal fun membersOf(
        type: XMakeType,
        syntax: MemberAccessSyntax,
    ): CompletionContext.MemberAccess? =
        when (val receiver = MemberCallClassifier.classifyReceiver(type, syntax.separator)) {
            is MemberReceiver.Module -> CompletionContext.MemberAccess.Module(
                modulePath = syntax.expandBinding(receiver.path.value),
                allowImportedModuleApiFallback = type is XMakeType.Module && type.hasUnknownMembers,
            )
            is MemberReceiver.Instance -> CompletionContext.MemberAccess.Instance(receiver.type)
            MemberReceiver.Incompatible, MemberReceiver.Unknown -> null
        }

    fun isVisibleModule(
        moduleName: String,
        position: PsiElement,
        originalFile: XMakeFile? = null,
        apiContext: ApiLookupView
    ): Boolean {
        val api = position.project.xmakeApi
        val file = originalFile ?: completionFileOf(position.project, position.containingFile)
        return api.isVisibleModulePath(moduleName, apiContext, file, position)
    }
}
