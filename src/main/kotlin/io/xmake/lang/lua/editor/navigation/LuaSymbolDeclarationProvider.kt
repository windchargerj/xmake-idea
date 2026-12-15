package io.xmake.lang.lua.editor.navigation

import com.intellij.model.Pointer
import com.intellij.model.Symbol
import com.intellij.model.psi.PsiSymbolDeclaration
import com.intellij.model.psi.PsiSymbolDeclarationProvider
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import io.xmake.lang.lua.analysis.IdentifierDeclarationQuery
import io.xmake.lang.lua.psi.LuaIdentifier

class LuaSymbolDeclarationProvider : PsiSymbolDeclarationProvider {

    override fun getDeclarations(element: PsiElement, offsetInElement: Int): Collection<PsiSymbolDeclaration> {
        val identifier = element as? LuaIdentifier ?: return emptyList()
        if (!IdentifierDeclarationQuery.semantics(identifier).isDeclarationOwner) {
            return emptyList()
        }
        return listOf(
            LuaPsiSymbolDeclaration(
                declarationElement = identifier,
                rangeInDeclaringElement = TextRange(0, identifier.textLength)
            )
        )
    }
}

private class LuaPsiSymbolDeclaration(
    private val declarationElement: LuaIdentifier,
    private val rangeInDeclaringElement: TextRange
) : PsiSymbolDeclaration {
    private val symbol: Symbol = LuaDeclarationSymbol(
        file = declarationElement.containingFile,
        rangeInFile = declarationElement.textRange
    )

    override fun getDeclaringElement(): PsiElement = declarationElement

    override fun getRangeInDeclaringElement(): TextRange = rangeInDeclaringElement

    override fun getSymbol(): Symbol = symbol
}

private data class LuaDeclarationSymbol(
    private val file: PsiFile,
    private val rangeInFile: TextRange
) : Symbol {

    override fun createPointer(): Pointer<out Symbol> =
        Pointer.fileRangePointer(file, rangeInFile) { restoredFile, restoredRange ->
            val leaf = restoredFile.findElementAt(restoredRange.startOffset)
                ?: return@fileRangePointer null
            val identifier = generateSequence(leaf) { it.parent }
                .filterIsInstance<LuaIdentifier>()
                .firstOrNull { candidate ->
                    candidate.containingFile === restoredFile && candidate.textRange == restoredRange
                }
                ?: return@fileRangePointer null
            if (!IdentifierDeclarationQuery.semantics(identifier).isDeclarationOwner) {
                return@fileRangePointer null
            }
            LuaDeclarationSymbol(restoredFile, restoredRange)
        }
}
