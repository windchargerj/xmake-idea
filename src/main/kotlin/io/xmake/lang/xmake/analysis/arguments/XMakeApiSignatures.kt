package io.xmake.lang.xmake.analysis.arguments

import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.catalog.api.ApiModel

/** One parameter of an API call as xmake-docs states it, `kind: string`, or as the running
 *  xmake names it, `sourcefile`. */
internal data class XMakeApiParameter(val name: String, val type: String? = null, val variadic: Boolean = false) {
    /** The parameter as a signature shows it: `kind: string`, the name alone where no type is
     *  known, and with `...` where it takes the rest (`name...`). */
    val label: String
        get() = buildString {
            append(name)
            if (variadic && !name.endsWith("...")) append("...")
            if (type != null) append(": ").append(type)
        }

    /** Whether every argument from its position on is passed to it: xmake-docs types it
     *  as an array (`languages: string|array`), xmake's own shape names it with `...`, or the
     *  running xmake reports the function as variadic. */
    val takesTheRest: Boolean
        get() = variadic || name.endsWith("...") || type.orEmpty().split('|').any { it.trim() == "array" }

    /** Whether xmake-docs types it as a function, alone or among other types
     *  (`function`, `function (target)`, `function (toolchain) | string`). */
    val isCallback: Boolean
        get() = type.orEmpty().split('|').any { it.trim().startsWith("function") }
}

/** The values xmake-docs lists for one parameter of a call, `kind: binary, static, ...`. */
internal data class XMakeDocumentedValues(val parameter: String, val values: List<String>)

/** The call signature of an API. Three sources answer, each only where it knows something:
 *  what the running xmake reflects about its own functions, what xmake-docs states behind its
 *  switch, and the shape xmake's interpreter gives every API of a type. */
internal object XMakeApiSignatures {

    /** The signature as the quick documentation states it, `set_kind(kind: string)` or
     *  `target:fileconfig(sourcefile, opt)`, put together the way [parameters] does. The
     *  documentation names the call from xmake-docs whatever the switch says. */
    fun render(project: Project?, api: ApiModel): String? =
        resolveParameters(project, api.fullName, api.xmakeApiType, XMakeDocsSignatures.forApi(api))
            ?.let { "${api.name}${labels(it)}" }

    fun render(api: ApiModel): String? = render(null, api)

    /** The parameter list of an API behind its name in completion, `(kind: string)`; null when
     *  nothing is known or both sources are switched off. */
    fun parameterList(api: ApiModel): String? = parameters(null, api)?.let(::labels)

    fun parameterList(project: Project, api: ApiModel): String? = parameters(project, api)?.let(::labels)

    /** The parameters a call to the API fills with its arguments, in order; null when nothing
     *  is known or both sources are switched off. A script API takes the callback itself:
     *  `on_load(script: function (target))`. */
    fun parameters(api: ApiModel): List<XMakeApiParameter>? = parameters(null, api)

    fun parameters(project: Project?, api: ApiModel): List<XMakeApiParameter>? =
        resolveParameters(project, api.fullName, api.xmakeApiType, enabledDocs { XMakeDocsSignatures.forApi(api) })

    /** The parameters of the API [name] stands for when called in [scope]. */
    fun parameters(name: String, scope: String?, xmakeApiType: String?): List<XMakeApiParameter>? =
        parameters(null, name, scope, xmakeApiType)

    fun parameters(project: Project?, name: String, scope: String?, xmakeApiType: String?): List<XMakeApiParameter>? {
        val documented = enabledDocs { XMakeDocsSignatures.forName(name, scope) }
        return resolveParameters(project, scope?.let { "$it:$name" }, xmakeApiType, documented)
    }

    /** Project scans use only the documented call shape, without reflection or an inferred API type. */
    internal fun documentedParameterAt(name: String, scope: String?, index: Int): XMakeApiParameter? =
        parameters(name, scope, xmakeApiType = null)?.let { parameterAt(it, index) }

    private inline fun enabledDocs(lookup: () -> XMakeDocsSignature?): XMakeDocsSignature? =
        if (XMakeDocsSignatures.allowed(XMakeDocsSignatures.Fact.PARAMETER, null)) lookup() else null

    /** The receiver names xmake-docs states for the hook among [names], in order; null when
     *  the documented call shapes are switched off or none of them states receivers. */
    fun callbackReceivers(names: List<String>): String? =
        enabledDocs { names.firstNotNullOfOrNull { XMakeDocsSignatures.forName(it) } }?.params?.joinToString(", ")

    /** The parameter the argument at [index] is passed to: the one at its position, else the
     *  one the arguments before it kept filling; null when the API has no parameter there. */
    fun parameterAt(parameters: List<XMakeApiParameter>, index: Int): XMakeApiParameter? =
        parameters.getOrNull(index) ?: parameters.lastOrNull()?.takeIf { it.takesTheRest }

    /** Prefer scope-specific documentation, falling back to the first entry with values for this slot. */
    fun documentedValues(name: String, scope: String?, index: Int, installedVersion: String?): XMakeDocumentedValues? =
        firstDocumentedValues(listOf(name), scope, index, installedVersion)

    /** Exhaust scoped and unscoped entries for each API before trying the next property alias. */
    internal fun firstDocumentedValues(
        names: Iterable<String>,
        scope: String?,
        index: Int,
        installedVersion: String?,
    ): XMakeDocumentedValues? {
        if (!XMakeDocsSignatures.allowed(XMakeDocsSignatures.Fact.VALUE, installedVersion)) return null
        for (name in names) {
            for (entry in XMakeDocsSignatures.entriesFor(name, scope)) {
                val parameter = parameterAt(parametersOf(entry), index) ?: continue
                val values = entry.enums[parameter.name].orEmpty()
                if (values.isNotEmpty()) return XMakeDocumentedValues(parameter.name, values)
            }
        }
        return null
    }

    /** Reflection fixes arity and names, including a known zero-argument signature.
     *  Docs supply types and a vararg name. The interpreter shape is the last resort. */
    private fun resolveParameters(
        project: Project?,
        reflectionKey: String?,
        xmakeApiType: String?,
        documented: XMakeDocsSignature?,
    ): List<XMakeApiParameter>? {
        val reflected = project?.let { XMakeArgumentCatalog.reflectedParameters(it, reflectionKey) }
        val parameters = documented?.let(::parametersOf)
        if (reflected != null) return toParameters(reflected, parameters)
        return parameters ?: xmakeApiType?.takeIf(String::isNotEmpty)?.let(::parametersOfType)
    }

    private fun toParameters(
        reflected: XMakeArgumentCatalog.ReflectedParameters,
        documented: List<XMakeApiParameter>?,
    ): List<XMakeApiParameter> {
        val fixed = reflected.names.mapIndexed { index, name ->
            XMakeApiParameter(name, documented?.getOrNull(index)?.type)
        }
        if (!reflected.takesTheRest) return fixed
        // xmake names no parameter that takes the rest (`self, ...`); the documentation may.
        val rest = documented?.getOrNull(reflected.names.size)
        return fixed + XMakeApiParameter(rest?.name ?: REST, rest?.type, variadic = true)
    }

    private const val REST = "..."

    private fun parametersOf(documented: XMakeDocsSignature): List<XMakeApiParameter> =
        documented.parameters.takeIf { it.isNotEmpty() }?.map { XMakeApiParameter(it.name, it.type) }
            ?: documented.params.map(::XMakeApiParameter)

    private fun labels(parameters: List<XMakeApiParameter>): String =
        parameters.joinToString(", ", "(", ")", transform = XMakeApiParameter::label)

    /** Parameters per xmake API type, as `interpreter:api_define` registers them. */
    private fun parametersOfType(apiType: String): List<XMakeApiParameter> = when (apiType) {
        "values" -> listOf("value...")
        "paths" -> listOf("path...")
        "keyvalues", "dictionary" -> listOf("key", "value...")
        "groups" -> listOf("group...")
        "script" -> listOf("script")
        else -> listOf("...")
    }.map(::XMakeApiParameter)
}
