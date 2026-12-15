package io.xmake.lang.xmake.ide.completion.candidates

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.arguments.XMakeDocsParameter
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.context.ScopeTable
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.DomainKind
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
        instanceType: String,
        context: ApiLookupView
    ): List<XMakeCompletionCandidate> {
        if (instanceType.isBlank()) {
            return emptyList()
        }
        val api = project.xmakeApi
        return api.instanceApis(InstanceType(instanceType), context)
            .map {
                XMakeCompletionCandidate.Api(
                    it.toApiCompletionEntry(
                        typeText = instanceType,
                        kind = ApiCompletionEntryKind.METHOD,
                        insertKind = ApiCompletionInsertKind.CALL_WITH_PARENTHESES,
                        project = project,
                    )
                )
            }
    }

    fun topLevelCallableCompletions(
        project: Project,
        apiContext: ApiLookupView,
        seenNames: MutableSet<String>
    ): List<XMakeCompletionCandidate> =
        project.xmakeApi.availableTopLevelCallables(apiContext)
            .mapNotNull { apiModel ->
                val entry = apiModel.toApiCompletionEntry()
                if (!seenNames.add(entry.name)) {
                    return@mapNotNull null
                }
                XMakeCompletionCandidate.Api(entry)
            }

    /** One key per API of the scope, `showmenu` for `set_showmenu`. Where `set_x` and `add_x`
     *  both exist the key is offered once, for the API xmake tries first; a key another field
     *  has already named is left out. */
    fun scopeTableKeyCompletions(
        table: ScopeTable,
        written: Set<String>,
        apis: List<ApiModel>,
    ): List<XMakeCompletionCandidate> {
        val keyedApis = apis.filter {
            it.type is ApiType.DescriptionApi.ConfigurationItem && it.configurationDomainType == table.type
        }
        val apiNames = apis.map { it.name }.toSet()
        val namedByWrittenKeys = written
            .mapNotNull { ScopeTableKeys.apiForTableKey(it, apiNames) }
            .toSet()
        return keyedApis
            .sortedBy { if (it.name.startsWith("set_")) 0 else 1 }
            .filter { it.name !in namedByWrittenKeys }
            .map { it to ScopeTableKeys.tableKeyForApi(it.name) }
            .distinctBy { (_, key) -> key }
            .map { (api, key) ->
                XMakeCompletionCandidate.TableKey(
                    key = key,
                    signature = api.toApiCompletionEntry().signature,
                    scope = table.type.toDescriptionKeyword()
                )
            }
    }

    /** The keys the table a call takes its options in accepts, `optional` for `optional = <boolean>`,
     *  as xmake-docs lists them for the call; a key another field has already named is left out. */
    fun optionTableKeyCompletions(
        calleeName: String,
        written: Set<String>,
        options: List<XMakeDocsParameter>,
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

        return project.xmakeApi.inheritedCallableApis(sourceFile, inheritedPlace)
            .map { it.toApiCompletionEntry() }
            .mapNotNull { entry ->
                if (!seenNames.add(entry.name)) {
                    return@mapNotNull null
                }
                XMakeCompletionCandidate.Api(entry)
            }
    }

    fun instanceCompletionView(context: ApiLookupView): ApiLookupView {
        if (context.isScript) {
            return context
        }
        return context.withDomain(DomainKind.SCRIPT)
    }
}
