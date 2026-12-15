package io.xmake.lang.xmake.ide.completion.member

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.inference.receiver.MemberReceiverTypeInference
import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.resolution.MemberCallKind
import io.xmake.lang.xmake.analysis.resolution.member.MemberCallClassifier
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.language.XMakeFile

internal sealed interface CompletionMemberAccessResolution {
    data class Matched(val result: CompletionContext.MemberAccess) :
        CompletionMemberAccessResolution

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
        return resolveAliasedMemberAccess(candidate, position, originalFile, apiContext)
    }

    /** The receiver's type, asked first where its offsets say it is written, at every
     *  position the analysis can read, and finally where completion runs. */
    private fun resolveAliasedMemberAccess(
        candidate: CompletionMemberAccessCandidate,
        position: PsiElement,
        originalFile: XMakeFile?,
        apiContext: ApiLookupView
    ): CompletionMemberAccessResolution {
        val receiverStartOffset = candidate.receiverStartOffset
        val receiverEndOffset = candidate.receiverEndOffset
        if (receiverStartOffset != null && receiverEndOffset != null) {
            resolveReceiverBindingType(position, originalFile, receiverStartOffset, receiverEndOffset, apiContext)
                ?.let { return matchReceiverType(candidate.memberAccess, it) }

            val semanticOffset = receiverSemanticLookupOffset(receiverStartOffset, receiverEndOffset)
            return resolveAnalysisPositions(position, originalFile, receiverStartOffset, receiverEndOffset)
                .map { analysisPosition ->
                    resolveAt(analysisPosition, candidate.receiverPath, candidate.memberAccess, semanticOffset, apiContext)
                }
                .firstOrNull { it !is CompletionMemberAccessResolution.Unresolved }
                ?: CompletionMemberAccessResolution.Unresolved
        }

        return resolveAt(position, candidate.receiverPath, candidate.memberAccess, position.textOffset, apiContext)
    }

    private fun resolveAt(
        place: PsiElement,
        receiverPath: String,
        memberAccess: MemberAccess,
        caretOffset: Int,
        apiContext: ApiLookupView
    ): CompletionMemberAccessResolution {
        MemberReceiverTypeInference.receiverType(place, receiverPath, caretOffset, apiContext)
            ?.let { return matchReceiverType(memberAccess, it) }

        return CompletionMemberAccessResolution.Unresolved
    }

    private fun resolveReceiverBindingType(
        position: PsiElement,
        originalFile: XMakeFile?,
        receiverStartOffset: Int,
        receiverEndOffset: Int,
        apiContext: ApiLookupView
    ): XMakeType? {
        return resolveAnalysisPositions(position, originalFile, receiverStartOffset, receiverEndOffset)
            .mapNotNull { candidate ->
                val candidateFile = candidate.containingFile ?: return@mapNotNull null
                val receiverIdentifier = identifiersInRange(candidateFile, receiverStartOffset, receiverEndOffset)
                    .firstOrNull() ?: return@mapNotNull null
                MemberReceiverTypeInference.receiverType(
                    candidate,
                    receiverIdentifier.text,
                    receiverSemanticLookupOffset(receiverStartOffset, receiverEndOffset),
                    apiContext
                )
            }
            .firstOrNull()
    }

    /** The member call the separator asks for and the receiver's type answers: the classifier
     *  is where a `.` receiver must be a module and a `:` receiver must be an instance. */
    private fun matchReceiverType(
        memberAccess: MemberAccess,
        receiverType: XMakeType?
    ): CompletionMemberAccessResolution =
        when (MemberCallClassifier.classify(receiverType ?: XMakeType.Unknown, memberAccess)) {
            MemberCallKind.MODULE_MEMBER ->
                CompletionMemberAccessResolution.Matched(
                    CompletionMemberAccessResultFactory.importedModuleMemberAccessResult(
                        (receiverType as XMakeType.Module).path.value,
                    )
                )

            MemberCallKind.INSTANCE_METHOD ->
                CompletionMemberAccessResolution.Matched(
                    CompletionMemberAccessResultFactory.instanceMethodAccessResult(
                        (receiverType as XMakeType.Instance).instanceType.value
                    )
                )

            MemberCallKind.UNKNOWN -> CompletionMemberAccessResolution.Incompatible
        }

    private fun receiverSemanticLookupOffset(receiverStartOffset: Int, receiverEndOffset: Int): Int =
        (receiverEndOffset - 1).coerceAtLeast(receiverStartOffset)

    private fun identifiersInRange(
        file: PsiElement,
        receiverStartOffset: Int,
        receiverEndOffset: Int
    ): Sequence<LuaIdentifier> {
        if (receiverEndOffset <= receiverStartOffset) {
            return emptySequence()
        }
        val containingFile = file.containingFile ?: return emptySequence()
        return preferredAnalysisOffsets(
            containingFile.textLength,
            receiverStartOffset,
            receiverEndOffset
        ).asSequence()
            .mapNotNull { offset ->
                containingFile.findElementAt(offset)
                    ?.let { leaf -> PsiTreeUtil.getParentOfType(leaf, LuaIdentifier::class.java, false) }
            }
            .filter { identifier ->
                identifier.textRange.startOffset >= receiverStartOffset &&
                    identifier.textRange.endOffset <= receiverEndOffset
            }
            .distinctBy { it.textRange }
            .sortedByDescending { it.textOffset }
    }

    private fun resolveAnalysisPositions(
        position: PsiElement,
        originalFile: XMakeFile?,
        receiverStartOffset: Int,
        receiverEndOffset: Int
    ): Sequence<PsiElement> = sequence {
        val file = originalFile ?: return@sequence
        if (position.containingFile == file) {
            yieldAll(
                preferredAnalysisOffsets(file.textLength, receiverStartOffset, receiverEndOffset)
                    .mapNotNull(file::findElementAt)
                    .filter { it != position }
            )
            yield(position)
            return@sequence
        }

        val textLength = file.textLength
        if (textLength > 0) {
            yieldAll(
                preferredAnalysisOffsets(textLength, receiverStartOffset, receiverEndOffset)
                    .asSequence()
                    .mapNotNull(file::findElementAt)
                    .filter { it != position }
            )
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
