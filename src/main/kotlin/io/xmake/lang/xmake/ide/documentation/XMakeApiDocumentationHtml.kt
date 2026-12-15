package io.xmake.lang.xmake.ide.documentation

import com.intellij.openapi.project.Project
import com.intellij.xml.util.XmlStringUtil
import io.xmake.lang.xmake.analysis.arguments.XMakeApiSignatures
import io.xmake.lang.xmake.analysis.arguments.XMakeDocsParameter
import io.xmake.lang.xmake.analysis.arguments.XMakeDocsSignatures
import io.xmake.lang.xmake.catalog.api.ApiModel

/** The quick-doc page of an API: its call signature, then what xmake-docs states
 *  about it. The page carries no table: the popup sizes itself to the page's preferred width,
 *  and a table asks for more width than its text needs. */
internal object XMakeApiDocumentationHtml {

    fun of(api: ApiModel, xmakeVersion: String?, project: Project? = null): String {
        val docs = XMakeDocsSignatures.forApi(api)
        val useDocumentedValues = XMakeDocsSignatures.allowed(XMakeDocsSignatures.Fact.VALUE, xmakeVersion)
        val enums = if (useDocumentedValues) docs?.enums.orEmpty() else emptyMap()
        val options = if (useDocumentedValues) docs?.options.orEmpty() else emptyList()
        val sections = listOfNotNull(
            docs?.parameters?.takeIf { it.isNotEmpty() }?.let { "Parameters" to paragraph(it, enums) },
            options.takeIf { it.isNotEmpty() }?.let { "Options" to paragraph(it, emptyMap()) },
            docs?.returns?.let { "Returns" to "<p><code>${text(it)}</code></p>" },
        )
        return buildString {
            append("<div class='definition'><p><code>")
                .append(text(XMakeApiSignatures.render(project, api) ?: api.fullName))
            docs?.returns?.let { append(": ").append(text(it)) }
            append("</code></p></div>")
            docs?.summary?.let { append("<p>").append(text(it)).append("</p>") }
            if (sections.isNotEmpty()) {
                for ((name, content) in sections) {
                    append("<p><b>").append(name).append("</b></p>").append(content)
                }
            }
            append("<p style=\"color:gray\">source: ")
                .append(if (docs != null) documentedSource() else runtimeSource())
                .append(" · ").append(api.displayText).append("</p>")
        }
    }

    /** Where the page's facts come from. A snapshot of the documentation is stated with the
     *  xmake it transcribes: a value it lists is offered only to an xmake at least as new. */
    private fun documentedSource(): String =
        XMakeDocsSignatures.baselineVersion?.let { "xmake-docs snapshot for xmake $it" } ?: "xmake-docs snapshot"

    private fun runtimeSource(): String =
        "xmake runtime"

    /** One paragraph per parameter: its name and type, then its description and the values
     *  xmake-docs lists for it. */
    private fun paragraph(parameters: List<XMakeDocsParameter>, values: Map<String, List<String>>): String =
        buildString {
            for (parameter in parameters) {
                append("<p><code>").append(text(parameter.name)).append("</code>")
                parameter.type?.let { append(" <code>").append(text(it)).append("</code>") }
                parameter.description?.takeIf { it.isNotBlank() }?.let { append("<br>").append(text(it)) }
                values[parameter.name]?.let { append("<br>Values: ").append(text(it.joinToString(" | "))) }
                append("</p>")
            }
        }

    /** A piece of xmake-docs as HTML: escaped, a backtick span as code, and a link
     *  by its text (the page its anchor points to is not the one shown). */
    internal fun text(description: String): String =
        XmlStringUtil.escapeString(description)
            .replace(CODE_SPAN, "<code>$1</code>")
            .replace(LINK, "$1")

    private val CODE_SPAN = Regex("`([^`]+)`")
    private val LINK = Regex("\\[([^]]+)]\\([^)]*\\)")
}
