package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.arguments.DocumentedParameter
import io.xmake.lang.xmake.analysis.description.ownership.isScopeVisible
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.ScopeTable
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.description.scope.ScopeTableKeys
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionEntryKind
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionInsertKind
import io.xmake.lang.xmake.ide.completion.api.toApiCompletionEntry
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.instances.InstanceType

internal object XMakeApiCompletionSource {

    fun instanceMethodCompletions(
        project: Project,
        instanceType: InstanceType,
        context: ApiLookupView
    ): List<XMakeCompletionCandidate> {
        val methods = project.xmakeAnalysis.catalog.instanceApis(instanceType, context)
        return methods.map { method ->
            val entry = method.toApiCompletionEntry(
                typeText = instanceType.value,
                kind = ApiCompletionEntryKind.METHOD,
                insertKind = ApiCompletionInsertKind.CALL_WITH_PARENTHESES,
                project = project,
            )
            XMakeCompletionCandidate.Api(entry)
        }
    }

    fun topLevelCallableCompletions(
        project: Project,
        apiContext: ApiLookupView,
        scopeKinds: Collection<String>,
        seenNames: MutableSet<String>
    ): List<XMakeCompletionCandidate> =
        project.xmakeAnalysis.catalog.availableTopLevelCallables(apiContext)
            .filter { api -> api.isScopeVisible { scopeKinds } }
            .newCallables(seenNames)

    fun scopeTableKeyCompletions(
        table: ScopeTable,
        written: Set<String>,
        apis: List<ApiModel>,
    ): List<XMakeCompletionCandidate> {
        val keyedApis = apis.filter {
            it.type is ApiType.DescriptionApi.ConfigurationItem && it.configurationScopeKind == table.scopeKind
        }
        val apiNames = apis.mapTo(hashSetOf()) { it.name }
        val namedByWrittenKeys = written
            .mapNotNull { ScopeTableKeys.apiForTableKey(it, apiNames) }
            .toSet()
        return keyedApis
            .sortedBy { if (it.name.startsWith("set_")) 0 else 1 }
            .map { it to ScopeTableKeys.tableKeyForApi(it.name) }
            // Choose the API first so removing a written set_x cannot bring x back via add_x.
            .distinctBy { (_, key) -> key }
            .filter { (api, _) -> api.name !in namedByWrittenKeys }
            .map { (api, key) ->
                XMakeCompletionCandidate.TableKey(
                    key = key,
                    signature = api.toApiCompletionEntry().signature,
                    scope = table.scopeKind.toDescriptionKeyword()
                )
            }
    }

    fun optionTableKeyCompletions(
        calleeName: String,
        written: Set<String>,
        options: List<DocumentedParameter>,
    ): List<XMakeCompletionCandidate> =
        options
            .filter { it.name !in written }
            .map { option ->
                XMakeCompletionCandidate.TableKey(
                    key = option.name,
                    signature = option.type?.let { "($it)" },
                    scope = calleeName
                )
            }

    fun inheritedCallableCompletions(
        project: Project,
        file: XMakeFile?,
        place: PsiElement?,
        seenNames: MutableSet<String>
    ): List<XMakeCompletionCandidate> {
        val sourceFile = file ?: (place?.containingFile as? XMakeFile) ?: return emptyList()
        val inheritedPlace = when {
            place == null || place.containingFile == sourceFile -> place
            sourceFile.textLength <= 0 -> sourceFile
            else -> sourceFile.findElementAt(place.textOffset.coerceIn(0, sourceFile.textLength - 1)) ?: sourceFile
        }

        return project.xmakeAnalysis.imports.inheritedCallableApis(sourceFile, inheritedPlace)
            .newCallables(seenNames)
    }

    private fun List<ApiModel>.newCallables(seenNames: MutableSet<String>): List<XMakeCompletionCandidate> =
        mapNotNull { api ->
            if (!seenNames.add(api.name)) return@mapNotNull null
            XMakeCompletionCandidate.Api(api.toApiCompletionEntry())
        }

    fun instanceCompletionView(context: ApiLookupView): ApiLookupView =
        ApiLookupView.Direct(ExecutionScope.Script(context.primary.root))
}
