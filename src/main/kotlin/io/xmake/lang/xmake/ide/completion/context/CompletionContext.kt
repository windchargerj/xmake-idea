package io.xmake.lang.xmake.ide.completion.context

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.arguments.ArgumentRole
import io.xmake.lang.xmake.analysis.arguments.DocumentedParameter
import io.xmake.lang.xmake.analysis.resolution.MemberReceiver
import io.xmake.lang.xmake.analysis.scopes.ScopeTable
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.instances.InstanceType

/** The values an enumerated argument takes, and the parameter they are values of. Resolved
 *  once while the context is detected and carried to the completion. */
data class EnumValues(val values: List<String>, val parameter: String?)

/** The instance scope and action an argument belongs to, `target:set("kind", ...)`. */
data class InstanceProperty(val scope: String, val action: String)

/** The kind of completion applicable at the caret, including any context-specific choices. */
internal sealed interface CompletionContext {
    /** Keep the written receiver path for lookup when inference found no binding. */
    sealed interface MemberAccess : CompletionContext {
        data class Module(
            val receiverPath: String,
            val receiver: MemberReceiver.Module? = null,
        ) : MemberAccess {
            val modulePath: String get() = receiver?.path?.value ?: receiverPath
        }

        data class Instance(val type: InstanceType) : MemberAccess
    }

    /** The argument at the caret, including the property for calls like target:set("kind", value). */
    data class ArgumentValue(
        val role: ArgumentRole,
        /** The values an enumerated argument takes, resolved once while detecting. */
        val enumValues: EnumValues? = null,
        val prefix: String,
        val calleeName: String,
        val ordinal: Int,
        /** The string, the bare name or the `(` / `,` the caret sits at. */
        val token: PsiElement,
        /** Inside a string literal only a value makes sense; a bare argument is an expression position. */
        val inStringLiteral: Boolean,
        val scopeName: String? = null,
        /** Present exactly when [role] is [ArgumentRole.INSTANCE_PROPERTIES]. */
        val instanceProperty: InstanceProperty? = null,
    ) : CompletionContext {
        init {
            require(role != ArgumentRole.INSTANCE_PROPERTIES || instanceProperty != null) {
                "INSTANCE_PROPERTIES requires the instance property's scope and action"
            }
        }
    }

    /** A key of a scope given as a table, `option("fast", {showmenu = true})`; [written] are
     *  the keys the other fields hold, [apis] the calls the scope's keys stand for, read
     *  once while detecting. */
    data class ScopeTableKey(
        val table: ScopeTable,
        val written: Set<String>,
        val apis: List<ApiModel>,
    ) : CompletionContext

    /** A key of the table a call takes its options in, `add_requires("tbox", {optional = true})`;
     *  [written] are the keys the other fields hold and [options] the keys xmake-docs lists for
     *  the call, read once while detecting. [arrayValue] completes a value of the call's
     *  argument next to the keys, while the table could still be an array of them. */
    data class OptionTableKey(
        val calleeName: String,
        val scopeName: String?,
        val written: Set<String>,
        val options: List<DocumentedParameter>,
        val arrayValue: ArgumentValue?,
    ) : CompletionContext

    /** An empty list still suppresses all other suggestions after goto. */
    data class GotoLabel(val labels: List<String>) : CompletionContext

    data object Identifier : CompletionContext

    data object Unknown : CompletionContext
}
