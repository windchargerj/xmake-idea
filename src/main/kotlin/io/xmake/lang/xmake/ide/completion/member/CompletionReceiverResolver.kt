package io.xmake.lang.xmake.ide.completion.member

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.inference.receiver.MemberReceiverTypeInference
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.resolution.member.MemberCallClassifier
import io.xmake.lang.xmake.analysis.resolution.member.MemberReceiver
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.language.XMakeFile

internal sealed interface CompletionMemberAccessResolution {
    data class Matched(val result: CompletionContext.MemberAccess) :
        CompletionMemberAccessResolution

    // A binding with an unknown type still shadows modules of the same name.
    data object Incompatible : CompletionMemberAccessResolution
    data object Unresolved : CompletionMemberAccessResolution
}

internal object CompletionReceiverResolver {

    fun resolve(
        candidate: CompletionMemberAccessCandidate,
        position: PsiElement,
        originalFile: XMakeFile?,
        apiContext: ApiLookupView
    ): CompletionMemberAccessResolution {
        val path = receiverPathOf(candidate)
        val type = inferReceiverType(candidate, path, position, originalFile, apiContext)
            ?: return CompletionMemberAccessResolution.Unresolved

        val result = when (val receiver = MemberCallClassifier.classifyReceiver(type, candidate.memberAccess)) {
            is MemberReceiver.Module -> {
                val modulePath = path.semanticPathOf(receiver.path.value)
                if (type is XMakeType.Module && type.hasUnknownMembers) {
                    CompletionMemberAccessResultFactory.importedModuleMemberAccessResult(modulePath)
                } else {
                    CompletionMemberAccessResultFactory.moduleMemberAccessResult(modulePath)
                }
            }
            is MemberReceiver.Instance ->
                CompletionMemberAccessResultFactory.instanceMethodAccessResult(receiver.type.value)
            MemberReceiver.Incompatible, MemberReceiver.Unknown ->
                return CompletionMemberAccessResolution.Incompatible
        }
        return CompletionMemberAccessResolution.Matched(result)
    }

    /** For `alias.base.json`, only `alias` is a binding. Keep the suffix when expanding it. */
    internal data class ReceiverPath(
        val bindingName: String,
        val qualifierSegments: List<String>,
    ) {
        val bindingRangeLength: Int get() = bindingName.length

        fun semanticPathOf(modulePath: String): String =
            if (qualifierSegments.isEmpty()) {
                modulePath
            } else {
                (listOf(modulePath) + qualifierSegments).joinToString(".")
            }
    }

    internal fun receiverPathOf(candidate: CompletionMemberAccessCandidate): ReceiverPath {
        val segments = candidate.receiverPath.split('.')
        return ReceiverPath(bindingName = segments.first(), qualifierSegments = segments.drop(1))
    }

    private fun inferReceiverType(
        candidate: CompletionMemberAccessCandidate,
        path: ReceiverPath,
        position: PsiElement,
        originalFile: XMakeFile?,
        apiContext: ApiLookupView,
    ): XMakeType? {
        val start = candidate.receiverStartOffset
        val end = candidate.receiverEndOffset
        if (start == null || end == null) {
            return inferType(path, position, position.textOffset, apiContext)
        }

        // A recovered range needs the original file as its coordinate system.
        if (originalFile == null) return null
        val positions = analysisPositions(position, originalFile, start, end)
        val bindingEnd = start + path.bindingRangeLength

        // Try exact bindings in both PSI trees before using the full receiver range in either.
        for (place in positions) {
            val binding = bindingIdentifierInRange(place, path.bindingName, start, bindingEnd) ?: continue
            inferType(path, place, lookupOffset(start, bindingEnd), apiContext, binding)?.let { return it }
        }
        return positions.firstNotNullOfOrNull { place ->
            inferType(path, place, lookupOffset(start, end), apiContext)
        }
    }

    private fun inferType(
        path: ReceiverPath,
        place: PsiElement,
        offset: Int,
        apiContext: ApiLookupView,
        binding: LuaIdentifier? = null,
    ): XMakeType? {
        // Check qualifiers at the exact identifier when available. Type lookup stays at the analysis place.
        if (path.qualifierSegments.isNotEmpty()) {
            val symbol = MemberReceiverTypeInference.receiverSymbol(
                place = binding ?: place,
                name = path.bindingName,
                beforeOffset = binding?.textOffset ?: offset,
                context = apiContext,
            )
            // A builtin such as core cannot stand for core.base.
            if (symbol !is VisibleSymbol.Local && symbol !is VisibleSymbol.ImportedModule) return null
        }
        return MemberReceiverTypeInference.receiverType(place, path.bindingName, offset, apiContext)
    }

    private fun bindingIdentifierInRange(
        place: PsiElement,
        bindingName: String,
        start: Int,
        end: Int,
    ): LuaIdentifier? {
        if (end <= start) return null
        val file = place.containingFile ?: return null
        for (offset in preferredAnalysisOffsets(file.textLength, start, end)) {
            val leaf = file.findElementAt(offset) ?: continue
            val identifier = PsiTreeUtil.getParentOfType(leaf, LuaIdentifier::class.java, false) ?: continue
            val range = identifier.textRange
            if (identifier.text == bindingName && range.startOffset >= start && range.endOffset <= end) {
                return identifier
            }
        }
        return null
    }

    private fun lookupOffset(start: Int, end: Int): Int = (end - 1).coerceAtLeast(start)

    private fun analysisPositions(
        position: PsiElement,
        file: XMakeFile,
        start: Int,
        end: Int,
    ): Sequence<PsiElement> = sequence {
        for (offset in preferredAnalysisOffsets(file.textLength, start, end)) {
            val leaf = file.findElementAt(offset) ?: continue
            if (leaf != position) yield(leaf)
        }
        yield(position)
    }

    private fun preferredAnalysisOffsets(
        textLength: Int,
        receiverStartOffset: Int,
        receiverEndOffset: Int
    ): List<Int> {
        if (textLength <= 0) {
            return emptyList()
        }
        return listOf(
            (receiverEndOffset - 1).coerceIn(0, textLength - 1),
            receiverStartOffset.coerceIn(0, textLength - 1),
            receiverEndOffset.coerceIn(0, textLength - 1)
        ).distinct()
    }
}
