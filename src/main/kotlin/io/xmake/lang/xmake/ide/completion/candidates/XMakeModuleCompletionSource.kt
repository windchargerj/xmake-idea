package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.context.PsiApiLookupContext
import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionEntry
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionInsertKind
import io.xmake.lang.xmake.ide.completion.api.toApiCompletionEntry
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.language.XMakeFile

internal object XMakeModuleCompletionSource {

    private data class ImportPathState(
        val parentPath: String,
        val segmentPrefix: String
    )

    private data class ModuleCompletionData(
        val functions: List<ApiCompletionEntry>,
        val childModules: List<String>,
        val isValidModule: Boolean
    )

    fun importPathCompletions(
        project: Project,
        rawPrefix: String,
        position: PsiElement
    ): List<XMakeCompletionCandidate.ModulePath> {
        val importPathState = parseImportPathState(rawPrefix)
        val childModules = importChildModules(project, importPathState.parentPath, position)
        if (childModules.isEmpty()) {
            return emptyList()
        }

        return childModules
            .filter { moduleName ->
                importPathState.segmentPrefix.isBlank() ||
                    moduleName.startsWith(importPathState.segmentPrefix, ignoreCase = true)
            }
            .map { moduleName ->
                XMakeCompletionCandidate.ModulePath(moduleName)
            }
    }

    /** The still-untyped last segment of a dotted import path (`core.ba` -> `ba`);
     *  it is exactly the text the platform replaces when a segment is chosen. */
    fun importSegmentPrefix(rawPrefix: String): String = parseImportPathState(rawPrefix).segmentPrefix

    fun nestedModuleCompletions(
        project: Project,
        memberAccess: CompletionContext.MemberAccess,
        apiContext: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement? = null,
    ): List<XMakeCompletionCandidate> {
        val modulePath = memberAccess.receiverPath
        val api = project.xmakeApi
        var data = resolveModuleCompletionData(
            project,
            api,
            file,
            place,
            memberAccess,
            apiContext,
        )
        val canonicalModuleContext = when {
            apiContext.isScript -> apiContext
            else -> place
                ?.let { PsiApiLookupContext.at(it) }
                ?.takeIf { it.isScript }
        }

        if (data.isEmpty() &&
            canonicalModuleContext != null &&
            api.isExtensionModulePath(modulePath)
        ) {
            // The receiver may already be a canonical extension-module path resolved from
            // an alias such as import(...) or add_imports(). Reuse the current
            // place context instead of forcing script domain from the UI layer.
            data = resolveCanonicalExtensionModuleData(project, api, modulePath, canonicalModuleContext)
        }

        if (!data.hasCandidates()) {
            return emptyList()
        }

        return data.childModules.map { moduleName ->
            XMakeCompletionCandidate.Module(moduleName, modulePath)
        } + data.functions.map { entry ->
            XMakeCompletionCandidate.Api(entry)
        }
    }

    fun visibleBuiltinModulePathCompletions(
        project: Project,
        apiContext: ApiLookupView,
        seenNames: MutableSet<String>
    ): List<XMakeCompletionCandidate> =
        project.xmakeApi.visibleBuiltinModulePaths(apiContext)
            .sorted()
            .mapNotNull { moduleName ->
                if (!seenNames.add(moduleName)) {
                    return@mapNotNull null
                }
                XMakeCompletionCandidate.Module(moduleName, "module")
            }

    fun importedReceiverCompletions(
        project: Project,
        file: XMakeFile?,
        place: PsiElement?,
        seenNames: MutableSet<String>
    ): List<XMakeCompletionCandidate> {
        val sourceFile = file ?: (place?.containingFile as? XMakeFile) ?: return emptyList()
        return project.xmakeApi.importedReceiverNames(sourceFile, place)
            .sorted()
            .mapNotNull { receiverName ->
                if (!seenNames.add(receiverName)) {
                    return@mapNotNull null
                }
                XMakeCompletionCandidate.Module(receiverName, "imported module")
            }
    }

    private fun parseImportPathState(rawPrefix: String): ImportPathState {
        val prefix = rawPrefix.trim()
        if (prefix.isBlank()) {
            return ImportPathState("", "")
        }

        if (prefix.endsWith('.')) {
            return ImportPathState(prefix.removeSuffix("."), "")
        }

        val lastDot = prefix.lastIndexOf('.')
        if (lastDot < 0) {
            return ImportPathState("", prefix)
        }

        return ImportPathState(
            parentPath = prefix.substring(0, lastDot),
            segmentPrefix = prefix.substring(lastDot + 1)
        )
    }

    private fun importChildModules(project: Project, prefix: String, position: PsiElement?): List<String> =
        project.xmakeApi.importChildModules(prefix, position)

    private fun resolveModuleCompletionData(
        project: Project,
        api: XMakeProjectSemantics,
        file: XMakeFile?,
        place: PsiElement?,
        memberAccess: CompletionContext.MemberAccess,
        context: ApiLookupView,
    ): ModuleCompletionData {
        val modulePath = memberAccess.receiverPath
        return ModuleCompletionData(
            functions = (if (memberAccess.allowImportedModuleApiFallback) {
                api.visibleModuleFunctionsIncludingImportedModuleApi(modulePath, context, file, place)
            } else {
                api.visibleModuleFunctions(modulePath, context, file, place)
            }).map {
                it.toApiCompletionEntry(
                    typeText = modulePath,
                    insertKind = ApiCompletionInsertKind.CALL_WITH_PARENTHESES,
                    project = project,
                )
            },
            childModules = api.visibleChildModulesForReceiver(modulePath, context, file, place),
            isValidModule = api.isVisibleModulePath(modulePath, context, file, place)
        )
    }

    private fun ModuleCompletionData.hasCandidates(): Boolean =
        isValidModule || functions.isNotEmpty() || childModules.isNotEmpty()

    private fun ModuleCompletionData.isEmpty(): Boolean = !hasCandidates()

    private fun resolveCanonicalExtensionModuleData(
        project: Project,
        api: XMakeProjectSemantics,
        modulePath: String,
        context: ApiLookupView
    ): ModuleCompletionData = ModuleCompletionData(
        functions = api.indexedModuleFunctions(modulePath, context)
            .map {
                it.toApiCompletionEntry(
                    typeText = modulePath,
                    insertKind = ApiCompletionInsertKind.CALL_WITH_PARENTHESES,
                    project = project,
                )
            },
        childModules = api.extensionChildModules(modulePath),
        isValidModule = true
    )
}
