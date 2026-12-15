package io.xmake.lang.lua.psi

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil

internal object LuaPsiVisibleLeaves {

    /** The leaf a caret at [offset] is on. `findElementAt` answers the leaf that
     *  starts at the offset, so on a line break it answers the break itself and
     *  at the end of the file nothing; a caret on whitespace is on the leaf
     *  before it. What the caret is inside of is for the caller to decide. */
    fun atOffset(file: PsiFile, offset: Int): PsiElement? {
        if (file.textLength <= 0) return null
        var leaf = file.findElementAt(offset.coerceIn(0, file.textLength - 1)) ?: return null
        while (leaf.text.isBlank()) {
            leaf = PsiTreeUtil.prevVisibleLeaf(leaf) ?: return null
        }
        return leaf
    }

    fun firstWithin(scope: PsiElement): PsiElement? {
        var leaf = scope.containingFile.findElementAt(scope.textRange.startOffset)
        while (leaf != null && !isWithin(scope, leaf)) {
            leaf = PsiTreeUtil.nextVisibleLeaf(leaf)
        }
        while (leaf != null && isWithin(scope, leaf) && leaf.text.isBlank()) {
            leaf = PsiTreeUtil.nextVisibleLeaf(leaf)
        }
        return leaf?.takeIf { isWithin(scope, it) }
    }

    /** The last visible leaf [scope] holds, or null where it holds none. */
    fun lastWithin(scope: PsiElement): PsiElement? =
        generateSequence(firstWithin(scope)) { current -> nextWithin(current, scope) }.lastOrNull()

    /** Whether [leaf] is the one visible leaf [scope] holds. */
    fun isOnlyWithin(scope: PsiElement, leaf: PsiElement): Boolean =
        firstWithin(scope) == leaf && nextWithin(leaf, scope) == null

    fun nextWithin(current: PsiElement, scope: PsiElement): PsiElement? {
        var leaf = PsiTreeUtil.nextVisibleLeaf(current)
        while (leaf != null && !isWithin(scope, leaf)) {
            if (leaf.textRange.startOffset >= scope.textRange.endOffset) {
                return null
            }
            leaf = PsiTreeUtil.nextVisibleLeaf(leaf)
        }
        return leaf?.takeIf { isWithin(scope, it) }
    }

    fun previousWithin(current: PsiElement, scope: PsiElement): PsiElement? {
        var leaf = PsiTreeUtil.prevVisibleLeaf(current)
        while (leaf != null && !isWithin(scope, leaf)) {
            if (leaf.textRange.endOffset <= scope.textRange.startOffset) {
                return null
            }
            leaf = PsiTreeUtil.prevVisibleLeaf(leaf)
        }
        return leaf?.takeIf { isWithin(scope, it) }
    }

    fun findWithin(scope: PsiElement, tokenText: String): PsiElement? {
        var leaf = firstWithin(scope)
        while (leaf != null) {
            if (leaf.text == tokenText) {
                return leaf
            }
            leaf = nextWithin(leaf, scope)
        }
        return null
    }

    /** `PsiTreeUtil.isAncestor` with a non-strict ancestor already answers the element
     *  itself; the scope of a leaf walk is never excluded from its own leaves. */
    private fun isWithin(scope: PsiElement, leaf: PsiElement): Boolean =
        PsiTreeUtil.isAncestor(scope, leaf, false)
}
