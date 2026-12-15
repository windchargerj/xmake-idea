package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.editor.completion.LuaCompletionCandidateSource
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.language.XMakeFile

internal object XMakeCompletionCandidateCollector {

    fun importPathCompletions(
        project: Project,
        rawPrefix: String,
        position: PsiElement
    ): List<XMakeCompletionCandidate.ModulePath> =
        XMakeModuleCompletionSource.importPathCompletions(project, rawPrefix, position)

    fun enumValueCompletions(value: String, paramName: String): List<XMakeCompletionCandidate> =
        listOf(XMakeCompletionCandidate.EnumValue(value, paramName))

    fun policyNameCompletions(
        project: Project,
        prefix: String
    ): List<XMakeCompletionCandidate.PolicyName> =
        XMakePolicyCompletionSource.policyNameCompletions(project, prefix)

    fun nestedModuleCompletions(
        project: Project,
        memberAccess: CompletionContext.MemberAccess,
        apiContext: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement? = null
    ): List<XMakeCompletionCandidate> {
        val receiverPath = memberAccess.receiverPath
        if (receiverPath.isBlank()) {
            return emptyList()
        }

        return XMakeModuleCompletionSource.nestedModuleCompletions(
            project = project,
            memberAccess = memberAccess,
            apiContext = apiContext,
            file = file,
            place = place,
        )
    }

    fun instanceMethodCompletions(
        project: Project,
        instanceType: String,
        context: ApiLookupView
    ): List<XMakeCompletionCandidate> =
        XMakeApiCompletionSource.instanceMethodCompletions(
            project = project,
            instanceType = instanceType,
            context = XMakeApiCompletionSource.instanceCompletionView(context)
        )

    fun normalCompletions(
        project: Project,
        apiContext: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement? = null,
        structuralEntryPrefix: String = ""
    ): List<XMakeCompletionCandidate> {
        val seenNames = linkedSetOf<String>()
        val candidates = mutableListOf<XMakeCompletionCandidate>()

        candidates += visibleDeclarationCompletions(file, place, seenNames)
        candidates += XMakeModuleCompletionSource.visibleBuiltinModulePathCompletions(project, apiContext, seenNames)

        if (apiContext.isScript) {
            candidates += XMakeModuleCompletionSource.importedReceiverCompletions(project, file, place, seenNames)
        }

        candidates += XMakeApiCompletionSource.topLevelCallableCompletions(project, apiContext, seenNames)

        if (XMakeDomainStructuralCompletionSource.shouldIncludeSiblingStructuralEntries(project, apiContext, structuralEntryPrefix) &&
            apiContext.isConfiguration
        ) {
            candidates += XMakeDomainStructuralCompletionSource.siblingStructuralEntryCompletions(project, seenNames)
        }

        candidates += XMakeApiCompletionSource.inheritedCallableCompletions(project, file, place, seenNames)
        candidates += keywordCompletions(seenNames)
        return candidates
    }

    fun luaKeywordCompletions(): List<XMakeCompletionCandidate> =
        LuaCompletionCandidateSource.keywords().map(XMakeCompletionCandidate::Keyword)

    private fun visibleDeclarationCompletions(
        file: XMakeFile?,
        place: PsiElement?,
        seenNames: MutableSet<String>
    ): List<XMakeCompletionCandidate.VisibleDeclaration> =
        LuaCompletionCandidateSource.visibleDeclarations(file, place).mapNotNull { declaration ->
            if (!seenNames.add(declaration.name)) {
                return@mapNotNull null
            }
            XMakeCompletionCandidate.VisibleDeclaration(declaration)
        }

    private fun keywordCompletions(
        seenNames: MutableSet<String>
    ): List<XMakeCompletionCandidate.Keyword> =
        LuaCompletionCandidateSource.keywords().mapNotNull { keyword ->
            if (!seenNames.add(keyword)) {
                return@mapNotNull null
            }
            XMakeCompletionCandidate.Keyword(keyword)
        }
}
