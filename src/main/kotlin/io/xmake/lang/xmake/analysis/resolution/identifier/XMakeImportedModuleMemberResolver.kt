package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.analysis.resolution.ApiResolutionResult
import io.xmake.lang.xmake.analysis.resolution.ImportedMemberCall
import io.xmake.lang.xmake.analysis.resolution.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ModulePath

internal object XMakeImportedModuleMemberResolver {

    fun resolveImportedModuleMember(
        api: XMakeProjectSemantics,
        identifier: LuaIdentifier,
        context: ApiLookupView
    ): ApiResolutionResult? {
        val file = identifier.containingFile as? XMakeFile ?: return null
        if (!context.isScript) {
            return null
        }
        val call = identifier.qualifiedMemberCall(context) ?: return null
        val member = ImportedMemberCall(
            file = file,
            receiverPath = call.receiverPath,
            memberName = call.memberName,
            context = context,
            place = identifier,
        )

        val localReceiver = call.receiverSymbol as? VisibleSymbol.Local
        if (localReceiver != null) {
            return api.resolveReturnCaptureImportedMember(member, returnCaptureName = localReceiver.declaration.text)
        }

        val importedResolution = api.resolveImportedReceiverMember(member)
        if (importedResolution != null) {
            return importedResolution
        }

        val suffix = call.receiverPath.substringAfter('.', "")
        val syntheticModulePath = (call.receiverSymbol as? VisibleSymbol.ImportedModule)?.let { module ->
            if (suffix.isEmpty()) module.modulePath.value else "${module.modulePath}.$suffix"
        }
        val visibleModulePath = syntheticModulePath
            ?: api.resolveVisibleModulePath(call.receiverPath, context, file, identifier)
            ?: return null

        return api.resolveQualifiedSelector(
            QualifiedApiSelector.ModuleFunction(
                modulePath = ModulePath(visibleModulePath),
                functionName = call.memberName
            ),
            context
        )
    }
}
