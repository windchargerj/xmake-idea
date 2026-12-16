package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.analysis.calls.isDirectGlobalCall
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors
import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation

/**
 * The location and arguments of a plain `includes(...)` call, or of `add_subdirs` or
 * `add_subfiles`, which load the same files after a deprecation warning, or of `add_plugindirs`,
 * which loads the `xmake.lua` of each directory under the ones it names.
 *
 * [IncludePathResolver] maps the arguments as written to files.
 */
internal data class IncludeCall(
    val location: SemanticLocation,
    val arguments: IncludeArguments,
)

internal sealed interface IncludeArgument {
    data class ExactString(val value: String) : IncludeArgument

    /** A table literal. xmake joins its positional items into the paths it loads, which are
     *  [positionalPaths] when each of them is a string the IDE can read exactly, else null. An item
     *  written with a key is not positional and names no path. */
    data class TableLiteral(val rawText: String, val positionalPaths: List<String>? = null) : IncludeArgument

    data class Dynamic(val rawText: String) : IncludeArgument
}

/** The arguments of one `includes` call: all of them once the list is stable, else unknown. */
internal sealed interface IncludeArguments {
    data class Complete(val values: List<IncludeArgument>) : IncludeArguments

    data object Unknown : IncludeArguments
}

internal object IncludeCallParser {

    /** Returns null for calls that cannot be identified as plain, unshadowed includes. */
    @RequiresReadLock
    fun parse(
        call: LuaFunctionCall,
        fileIdentity: FileIdentity,
    ): IncludeCall? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        ProgressManager.checkCanceled()
        if (!call.isDirectGlobalCall(DESCRIPTION_INCLUDE_CALL_NAMES)) {
            return null
        }
        return IncludeCall(
            location = SemanticLocation(
                fileIdentity = fileIdentity,
                offset = call.textOffset,
                rangeStartOffset = call.textRange.startOffset,
                rangeEndOffset = call.textRange.endOffset,
            ),
            arguments = parseArguments(call),
        )
    }

    private fun parseArguments(call: LuaFunctionCall): IncludeArguments =
        if (LuaCallArgumentShapes.hasStableArgumentList(call)) {
            IncludeArguments.Complete(call.arguments.map(::parseArgument))
        } else {
            IncludeArguments.Unknown
        }

    private fun parseArgument(argument: PsiElement): IncludeArgument =
        LuaStaticStringLiterals.exactUnescapedStaticContentText(argument)?.let {
            IncludeArgument.ExactString(it)
        }
            ?: LuaStaticTableConstructors.table(argument)?.let {
                IncludeArgument.TableLiteral(it.text, LuaStaticTableConstructors.positionalStrings(it))
            }
            ?: IncludeArgument.Dynamic(argument.text)
}
