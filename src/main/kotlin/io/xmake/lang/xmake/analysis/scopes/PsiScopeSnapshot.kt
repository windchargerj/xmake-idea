package io.xmake.lang.xmake.analysis.scopes

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.SmartPointerManager
import com.intellij.psi.SmartPsiElementPointer
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.project.cachedWithCatalog
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainRegion
import io.xmake.lang.xmake.analysis.scopes.model.DomainState

/** The file's offset index plus the PSI blocks needed to scan imports. */
internal class PsiScopeSnapshot(
    val fileScope: FileScope,
    val scriptContextRegions: List<PsiScriptContextRegion> = emptyList(),
    private val entryInputs: Map<LuaStatement, ApiLookupView> = emptyMap(),
) {
    fun argumentView(element: PsiElement): ApiLookupView? {
        if (element is LuaFunctionBody || element is LuaStatement) return null
        if (element is LuaIdentifier && LuaIdentifierRoles.isTableKey(element)) return null
        return entryInputs.forArgument(element)
    }

    fun viewAt(element: PsiElement): ApiLookupView =
        argumentView(element) ?: fileScope.regionAt(element.textRange.startOffset).lookupView

    fun viewForIdentifier(identifier: LuaIdentifier): ApiLookupView {
        val call = identifier.parent as? LuaFunctionCall ?: return viewAt(identifier)
        val statement = call.parent as? LuaStatement ?: return viewAt(identifier)
        if (statement !in entryInputs) return fileScope.regionAt(identifier.textOffset).lookupView
        if (call.calledFunction !== identifier) return viewAt(identifier)

        // The entry opens the innermost region. A configuration it replaced still supplies
        // the arguments, but no longer encloses the name being resolved.
        return fileScope.regionsAt(statement.textOffset).getOrNull(1)?.lookupView
            ?: ApiLookupView.DESCRIPTION_GLOBAL_ROOT
    }

    fun scriptSearchRootRangeAt(offset: Int): TextRange? =
        fileScope.scriptSearchRootRangeAt(offset)?.let { TextRange(it.startOffset, it.endOffset) }
}

/** Stop at a function boundary. The entry itself is the caller of its description callback. */
internal fun <T> Map<LuaStatement, T>.forArgument(element: PsiElement): T? {
    if (isEmpty() || element.parent is LuaStatement) return null
    val owner = PsiTreeUtil.getParentOfType(element, LuaStatement::class.java, LuaFunctionBody::class.java)
        as? LuaStatement ?: return null
    if (element.textRange.startOffset == owner.textRange.startOffset) return null
    return get(owner)
}

/** Read PSI offsets and resolve script pointers against the same file revision as the index. */
internal fun <T> PsiElement.withScopeSnapshot(query: (PsiFile, PsiScopeSnapshot) -> T): T =
    ReadAction.computeBlocking<T, RuntimeException> {
        val file = this as? PsiFile ?: containingFile ?: error("Element has no containing file")
        // Resolving the snapshot can follow calls into other files' structural caches.
        file.project.xmakeAnalysis.catalog.withSnapshot {
            query(file, file.scopeRegions().snapshot)
        }
    }

private val SCOPE_REGIONS = Key.create<CachedValue<ScopeRegions>>("xmake.scope.regions")

// Cache only the structural pass here. Following a caller must never ask for its resolved snapshot.
internal fun PsiFile.scopeRegions(): ScopeRegions = cachedWithCatalog(
    SCOPE_REGIONS,
    this,
    PsiModificationTracker.MODIFICATION_COUNT,
    VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
) {
    XMakePsiDomainInterpreter.collectRegions(this, projectScopeKinds(this), descriptionBindings())
}

internal fun PsiFile.descriptionBindings(): DescriptionBindings =
    if (virtualFile == null) DescriptionBindings.EMPTY else project.xmakeAnalysis.descriptionBindings(this)

/** All execution regions and diagnostics in this file, independent of a query position. */
internal fun PsiFile.xmakeScopes(): FileScope =
    withScopeSnapshot { _, snapshot -> snapshot.fileScope }

/** The execution state includes the scope opened by the statement at this position. */
internal fun PsiElement.domainState(): DomainState =
    withScopeSnapshot { _, snapshot -> snapshot.fileScope.stateAt(textRange.startOffset) }

internal fun PsiFile.domainStateAt(offset: Int): DomainState =
    withScopeSnapshot { _, snapshot -> snapshot.fileScope.stateAt(offset.coerceIn(0, textLength)) }

/** A script hook can be inside a configuration even while it executes in the script domain. */
internal fun PsiElement.enclosingConfigurationRegion(): DomainRegion? =
    withScopeSnapshot { _, snapshot -> snapshot.fileScope.enclosingConfigurationRegion(textRange.startOffset) }

internal class PsiScriptContextRegion private constructor(
    val range: TextRange,
    private val pointer: SmartPsiElementPointer<PsiElement>,
) {
    fun resolve(): PsiElement? = pointer.element?.takeIf { it.isValid }

    companion object {
        fun from(range: TextRange, element: PsiElement): PsiScriptContextRegion =
            PsiScriptContextRegion(
                range = range,
                pointer = SmartPointerManager.getInstance(element.project).createSmartPsiElementPointer(element),
            )
    }
}
