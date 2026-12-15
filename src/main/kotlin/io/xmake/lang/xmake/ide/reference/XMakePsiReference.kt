package io.xmake.lang.xmake.ide.reference

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiNameIdentifierOwner
import com.intellij.util.IncorrectOperationException
import io.xmake.lang.lua.editor.reference.LuaPsiReference
import io.xmake.lang.lua.psi.LuaDeclarationOwners
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.query.reference.IdentifierReferenceQuery
import io.xmake.lang.xmake.ide.navigation.XMakeSyntheticApiDeclaration

internal class XMakePsiReference(
    identifier: LuaIdentifier
) : LuaPsiReference(identifier) {

    override fun isReferenceTo(element: PsiElement): Boolean {
        val resolved = resolve()
        val resolvedSyntheticFullName = ReferenceDeclarationResolver.syntheticApiFullName(resolved)
        val targetSyntheticFullName = ReferenceDeclarationResolver.syntheticApiFullName(element)
        if (resolvedSyntheticFullName != null || targetSyntheticFullName != null) {
            return resolved != null &&
                resolved.manager === element.manager &&
                resolvedSyntheticFullName != null &&
                resolvedSyntheticFullName == targetSyntheticFullName
        }
        return element.manager.areElementsEquivalent(resolved, element)
    }

    override fun handleElementRename(newElementName: String): PsiElement {
        val referenceSemantics = IdentifierReferenceQuery.semantics(identifier)
        val resolvedDeclaration = ReferenceDeclarationResolver.resolve(identifier, referenceSemantics)
        return when {
            resolvedDeclaration != null && !ReferenceDeclarationResolver.isSyntheticApiDeclaration(resolvedDeclaration) ->
                identifier.setName(newElementName)

            resolvedDeclaration == null && referenceSemantics.isReferenceCandidate ->
                identifier.setName(newElementName)

            else -> identifier
        }
    }

    override fun bindToElement(element: PsiElement): PsiElement {
        if (element is XMakeSyntheticApiDeclaration) {
            throw IncorrectOperationException("Cannot bind XMake reference to synthetic API declaration")
        }
        val target = LuaDeclarationOwners.nameIdentifier(element)
            ?: (element as? PsiNameIdentifierOwner)?.nameIdentifier as? LuaIdentifier
            ?: throw IncorrectOperationException("Cannot bind XMake reference to ${element.javaClass.name}")
        return identifier.setName(target.name)
    }

    override fun resolve(): PsiElement? {
        val referenceSemantics = IdentifierReferenceQuery.semantics(identifier)
        return ReferenceDeclarationResolver.resolve(identifier, referenceSemantics)
    }
}
