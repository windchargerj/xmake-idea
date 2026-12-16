package io.xmake.lang.xmake.ide.completion.member

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.inference.receiver.MemberReceiverTypeInference
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.ide.completion.site.MemberAccessSyntax
import io.xmake.lang.xmake.language.XMakeFile

internal object CompletionReceiverResolver {

    fun inferReceiverType(
        syntax: MemberAccessSyntax,
        position: PsiElement,
        originalFile: XMakeFile?,
        apiContext: ApiLookupView,
    ): XMakeType? {
        val range = syntax.receiverRange ?: return inferType(syntax, position, position.textOffset, apiContext)
        val start = range.startOffset
        val end = range.endOffset

        // A recovered range needs the original file as its coordinate system.
        if (originalFile == null) return null
        val positions = analysisPositions(position, originalFile, start, end)
        val bindingEnd = start + syntax.bindingName.length

        // Try exact bindings in both PSI trees before using the full receiver range in either.
        for (place in positions) {
            val binding = bindingIdentifierInRange(place, syntax.bindingName, start, bindingEnd) ?: continue
            inferType(syntax, place, lookupOffset(start, bindingEnd), apiContext, binding)?.let { return it }
        }
        return positions.firstNotNullOfOrNull { place ->
            inferType(syntax, place, lookupOffset(start, end), apiContext)
        }
    }

    private fun inferType(
        syntax: MemberAccessSyntax,
        place: PsiElement,
        offset: Int,
        apiContext: ApiLookupView,
        binding: LuaIdentifier? = null,
    ): XMakeType? {
        // Check qualifiers at the exact identifier when available. Type lookup stays at the analysis place.
        if (syntax.qualifierSegments.isNotEmpty()) {
            val symbol = MemberReceiverTypeInference.receiverSymbol(
                place = binding ?: place,
                name = syntax.bindingName,
                beforeOffset = binding?.textOffset ?: offset,
                context = apiContext,
            )
            // A builtin such as core cannot stand for core.base.
            if (symbol !is VisibleSymbol.LuaBinding && symbol !is VisibleSymbol.ImportedModule) return null
        }
        return MemberReceiverTypeInference.receiverType(place, syntax.bindingName, offset, apiContext)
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
