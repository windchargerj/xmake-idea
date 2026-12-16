package io.xmake.lang.xmake.ide.completion.context

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.arguments.ArgumentSemantic
import io.xmake.lang.xmake.analysis.arguments.XMakeDocsParameter
import io.xmake.lang.xmake.analysis.context.ScopeTable
import io.xmake.lang.xmake.analysis.resolution.MemberCallKind
import io.xmake.lang.xmake.catalog.api.ApiModel

/** The values an enumerated argument takes, and the parameter they are values of. Resolved
 *  once while the context is detected and carried to the completion. */
data class EnumValues(val values: List<String>, val parameter: String?)

/** The instance scope and action an argument belongs to, `target:set("kind", ...)`. */
data class InstanceProperty(val scope: String, val action: String)

/** What the caret is in when completion is asked: after a receiver's `.` or `:`, in one
 *  string argument of an API call, at a key of a table, at a bare identifier, or nowhere the
 *  IDE completes. */
sealed interface CompletionContext {
    /**
     * receiverPath is the typed receiver unless analysis has resolved it to an imported-module
     * API path. allowImportedModuleApiFallback is only for that case.
     */
    data class MemberAccess(
        val receiverPath: String,
        val memberCallKind: MemberCallKind,
        val allowImportedModuleApiFallback: Boolean = false
    ) : CompletionContext

    /** Completion inside one string argument of an API call; the
     *  argument-position registry says what that argument is. Instance
     *  form (`target:set(...)`) carries the resolved scope and action, and
     *  [scopeName] is the scope xmake judges the values in. */
    data class ArgumentValue(
        val semantic: ArgumentSemantic,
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
        /** Present exactly when [semantic] is [ArgumentSemantic.INSTANCE_PROPERTIES]. */
        val instanceProperty: InstanceProperty? = null,
    ) : CompletionContext {
        init {
            require(semantic != ArgumentSemantic.INSTANCE_PROPERTIES || instanceProperty != null) {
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
     *  the call, read once while detecting. [values] completes a value of the call's
     *  argument next to the keys, while the table could still be an array of them. */
    data class OptionTableKey(
        val calleeName: String,
        val scopeName: String?,
        val written: Set<String>,
        val options: List<XMakeDocsParameter>,
        val values: ArgumentValue?,
    ) : CompletionContext

    data object Identifier : CompletionContext

    data object Unknown : CompletionContext
}
