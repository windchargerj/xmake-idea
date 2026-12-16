package io.xmake.lang.xmake.analysis.arguments

import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiOrigin

/** A call parameter after merging the available signature sources. */
internal data class ApiParameter(val name: String, val type: String? = null, val variadic: Boolean = false) {
    val label: String
        get() = buildString {
            append(name)
            if (variadic && !name.endsWith("...")) append("...")
            if (type != null) append(": ").append(type)
        }

    // Documented arrays and explicit varargs both accept trailing arguments.
    val takesTheRest: Boolean
        get() = variadic || name.endsWith("...") || type.orEmpty().split('|').any { it.trim() == "array" }

    val keywordRole: ArgumentRole?
        get() = when {
            type == "boolean" -> ArgumentRole.BOOLEAN_VALUE
            isCallback -> ArgumentRole.FUNCTION_VALUE
            else -> null
        }

    val isCallback: Boolean
        get() = type.orEmpty().split('|').any { it.trim().startsWith("function") }
}

/** Choices for a single parameter, from a runtime checker or a documented signature. */
data class EnumValues(val values: List<String>, val parameter: String?)

internal object ApiSignatures {

    // Quick documentation always displays the documented signature, even with completion hints off.
    fun render(project: Project?, api: ApiModel): String? =
        resolveParameters(project, api, DocumentedSignatures.forApi(api))
            ?.let { "${api.name}${labels(it)}" }

    fun render(api: ApiModel): String? = render(null, api)

    fun parameterList(api: ApiModel): String? = parameters(null, api)?.let(::labels)

    fun parameterList(project: Project, api: ApiModel): String? = parameters(project, api)?.let(::labels)

    fun parameters(api: ApiModel): List<ApiParameter>? = parameters(null, api)

    fun parameters(project: Project?, api: ApiModel): List<ApiParameter>? =
        resolveParameters(project, api, enabledDocumentation { DocumentedSignatures.forApi(api) })

    fun parameters(name: String, scope: String?, xmakeApiType: String?): List<ApiParameter>? =
        documentedParameters(name, scope) ?: xmakeApiType?.takeIf(String::isNotEmpty)?.let(::interpreterParameters)

    // A name alone cannot identify a runtime function for reflection.
    fun documentedParameters(name: String, scope: String?): List<ApiParameter>? =
        enabledDocumentation { DocumentedSignatures.forName(name, scope) }?.let(::documentedParameters)

    internal fun documentedParameterAt(name: String, scope: String?, index: Int): ApiParameter? =
        documentedParameters(name, scope)?.let { parameterAt(it, index) }

    private inline fun enabledDocumentation(lookup: () -> DocumentedSignature?): DocumentedSignature? =
        if (DocumentedSignatures.allowed(DocumentedSignatures.Fact.PARAMETER, null)) lookup() else null

    fun callbackReceivers(names: List<String>): String? =
        enabledDocumentation { names.firstNotNullOfOrNull { DocumentedSignatures.forName(it) } }?.params?.joinToString(", ")

    fun parameterAt(parameters: List<ApiParameter>, index: Int): ApiParameter? =
        parameters.getOrNull(index) ?: parameters.lastOrNull()?.takeIf { it.takesTheRest }

    /** Try the original API before aliases that write the same property. */
    fun propertyValues(
        apiName: String,
        scopeName: String?,
        ordinal: Int,
        installedVersion: String?,
    ): EnumValues? {
        val property = ArgumentRoles.propertyOf(apiName)
            ?: return documentedValues(apiName, scopeName, ordinal, installedVersion)
        val names = linkedSetOf(apiName, "set_$property", "add_$property")
        val index = ArgumentRoles.documentedIndex(property, ordinal)
        return firstDocumentedValues(names, scopeName, index, installedVersion)
    }

    fun documentedValues(name: String, scope: String?, index: Int, installedVersion: String?): EnumValues? =
        firstDocumentedValues(listOf(name), scope, index, installedVersion)

    private fun firstDocumentedValues(
        names: Iterable<String>,
        scope: String?,
        index: Int,
        installedVersion: String?,
    ): EnumValues? {
        if (!DocumentedSignatures.allowed(DocumentedSignatures.Fact.VALUE, installedVersion)) return null
        for (name in names) {
            for (entry in DocumentedSignatures.entriesFor(name, scope)) {
                val parameter = parameterAt(documentedParameters(entry), index) ?: continue
                val values = entry.enums[parameter.name].orEmpty()
                if (values.isNotEmpty()) return EnumValues(values, parameter.name)
            }
        }
        return null
    }

    // Reflection determines names and arity, including zero parameters. Documentation
    // supplies types. The interpreter's registered API type is the final fallback.
    private fun resolveParameters(
        project: Project?,
        api: ApiModel,
        documented: DocumentedSignature?,
    ): List<ApiParameter>? {
        if (api.origin == ApiOrigin.LUA_SOURCE) return null
        val reflected = project?.let { ArgumentCatalog.reflectedParameters(it, api.fullName) }
        val parameters = documented?.let(::documentedParameters)
        if (reflected != null) return mergeReflectedParameters(reflected, parameters)
        return parameters ?: api.xmakeApiType?.takeIf(String::isNotEmpty)?.let(::interpreterParameters)
    }

    private fun mergeReflectedParameters(
        reflected: ArgumentCatalog.ReflectedParameters,
        documented: List<ApiParameter>?,
    ): List<ApiParameter> {
        val fixed = reflected.names.mapIndexed { index, name ->
            ApiParameter(name, documented?.getOrNull(index)?.type)
        }
        if (!reflected.takesTheRest) return fixed
        // Reflection omits the vararg name, so use the documented name when available.
        val rest = documented?.getOrNull(reflected.names.size)
        return fixed + ApiParameter(rest?.name ?: REST, rest?.type, variadic = true)
    }

    private const val REST = "..."

    private fun documentedParameters(documented: DocumentedSignature): List<ApiParameter> =
        documented.parameters.takeIf { it.isNotEmpty() }?.map { ApiParameter(it.name, it.type) }
            ?: documented.params.map(::ApiParameter)

    private fun labels(parameters: List<ApiParameter>): String =
        parameters.joinToString(", ", "(", ")", transform = ApiParameter::label)

    private fun interpreterParameters(apiType: String): List<ApiParameter> = when (apiType) {
        "values" -> listOf("value...")
        "paths" -> listOf("path...")
        "keyvalues", "dictionary" -> listOf("key", "value...")
        "groups" -> listOf("group...")
        "script" -> listOf("script")
        else -> listOf("...")
    }.map(::ApiParameter)
}
