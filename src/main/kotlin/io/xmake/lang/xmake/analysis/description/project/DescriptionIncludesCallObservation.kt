package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.lua.psi.shape.LuaStaticTableConstructors
import io.xmake.lang.xmake.analysis.calls.PsiPlainXMakeCallEligibility
import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation

/**
 * Detached raw observation of one stable plain `includes(...)` call, or of `add_subdirs` or
 * `add_subfiles`, which load the same files after a deprecation warning, or of `add_plugindirs`,
 * which loads the `xmake.lua` of each directory under the ones it names.
 *
 * It records the arguments as written; [DescriptionIncludesLoads] answers which files they load.
 */
internal data class DescriptionIncludesCallObservation(
    val location: SemanticLocation,
    val arguments: DescriptionIncludesArgumentListKnowledge,
)

internal sealed interface DescriptionIncludesArgumentKnowledge {
    data class ExactString(val value: String) : DescriptionIncludesArgumentKnowledge

    /** A table literal. xmake joins its positional items into the paths it loads, which are
     *  [strings] when each of them is a string the IDE can read exactly, else null. An item
     *  written with a key is not positional and names no path. */
    data class TableLiteral(val rawText: String, val strings: List<String>? = null) : DescriptionIncludesArgumentKnowledge

    data class Dynamic(val rawText: String) : DescriptionIncludesArgumentKnowledge
}

/** The arguments of one `includes` call: all of them once the list is stable, else unknown. */
internal sealed interface DescriptionIncludesArgumentListKnowledge {
    data class Complete(val arguments: List<DescriptionIncludesArgumentKnowledge>) :
        DescriptionIncludesArgumentListKnowledge

    data object Unknown : DescriptionIncludesArgumentListKnowledge
}

internal object DescriptionIncludesCallObserver {

    /** The observation of a plain, unshadowed includes call the IDE can read, else null. */
    @RequiresReadLock
    fun observe(
        call: LuaFunctionCall,
        fileIdentity: FileIdentity,
    ): DescriptionIncludesCallObservation? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        ProgressManager.checkCanceled()
        if (!PsiPlainXMakeCallEligibility.isEligiblePlainXMakeCall(call, DESCRIPTION_INCLUDE_CALL_NAMES)) {
            return null
        }
        return DescriptionIncludesCallObservation(
            location = SemanticLocation(
                fileIdentity = fileIdentity,
                offset = call.textOffset,
                rangeStartOffset = call.textRange.startOffset,
                rangeEndOffset = call.textRange.endOffset,
            ),
            arguments = argumentKnowledge(call),
        )
    }

    private fun argumentKnowledge(call: LuaFunctionCall): DescriptionIncludesArgumentListKnowledge =
        if (LuaCallArgumentShapes.hasStableArgumentList(call)) {
            DescriptionIncludesArgumentListKnowledge.Complete(call.arguments.map(::argumentObservation))
        } else {
            DescriptionIncludesArgumentListKnowledge.Unknown
        }

    private fun argumentObservation(argument: PsiElement): DescriptionIncludesArgumentKnowledge =
        LuaStaticStringLiterals.exactUnescapedStaticContentText(argument)?.let {
            DescriptionIncludesArgumentKnowledge.ExactString(it)
        }
            ?: LuaStaticTableConstructors.table(argument)?.let {
                DescriptionIncludesArgumentKnowledge.TableLiteral(it.text, LuaStaticTableConstructors.positionalStrings(it))
            }
            ?: DescriptionIncludesArgumentKnowledge.Dynamic(argument.text)
}
