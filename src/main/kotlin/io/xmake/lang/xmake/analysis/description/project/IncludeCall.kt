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

/** [IncludePathResolver] resolves the arguments of a direct include call. */
internal data class IncludeCall(
    val location: SemanticLocation,
    val arguments: IncludeArguments,
) {
    companion object {
        // The legacy aliases and plugin directory loader also execute includes.
        val names = setOf("includes", "add_subdirs", "add_subfiles", "add_plugindirs")
    }
}

internal sealed interface IncludeArgument {
    data class ExactString(val value: String) : IncludeArgument

    /** Only positional strings form paths. A dynamic item makes the list unknown. */
    data class TableLiteral(val rawText: String, val positionalPaths: List<String>? = null) : IncludeArgument

    data class Dynamic(val rawText: String) : IncludeArgument
}

/** An incomplete argument list cannot be resolved yet. */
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
    ): IncludeCall? =
        parseBuiltin(call, fileIdentity)?.takeUnless { DescriptionModel.isAlwaysShadowed(call) }

    /** The load walk has resolved the callee and cannot query the model it is building. */
    @RequiresReadLock
    fun parseBuiltin(call: LuaFunctionCall, fileIdentity: FileIdentity): IncludeCall? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        ProgressManager.checkCanceled()
        if (!call.isDirectGlobalCall(IncludeCall.names)) {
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
