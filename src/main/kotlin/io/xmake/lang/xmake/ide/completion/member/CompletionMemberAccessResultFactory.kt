package io.xmake.lang.xmake.ide.completion.member

import io.xmake.lang.xmake.analysis.resolution.MemberCallKind
import io.xmake.lang.xmake.ide.completion.context.CompletionContext

internal object CompletionMemberAccessResultFactory {

    /** A receiver that is a module by its path: member completion lists the module's
     *  own functions. */
    fun moduleMemberAccessResult(receiverPath: String) =
        CompletionContext.MemberAccess(
            receiverPath = receiverPath,
            memberCallKind = MemberCallKind.MODULE_MEMBER,
        )

    /** A receiver resolved through an imported alias: the module's APIs may live behind
     *  the import, and member completion falls back to them. */
    fun importedModuleMemberAccessResult(receiverPath: String) =
        CompletionContext.MemberAccess(
            receiverPath = receiverPath,
            memberCallKind = MemberCallKind.MODULE_MEMBER,
            allowImportedModuleApiFallback = true,
        )

    fun instanceMethodAccessResult(receiverPath: String) =
        CompletionContext.MemberAccess(
            receiverPath = receiverPath,
            memberCallKind = MemberCallKind.INSTANCE_METHOD
        )
}
