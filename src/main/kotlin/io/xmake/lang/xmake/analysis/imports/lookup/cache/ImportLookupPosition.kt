package io.xmake.lang.xmake.analysis.imports.lookup.cache

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.imports.lookup.ImportScanRootKey
import io.xmake.lang.xmake.analysis.imports.lookup.PsiImportScanRootQuery
import io.xmake.lang.xmake.language.XMakeFile

/** The use site in the file being searched. A null place requests the whole file. */
internal class ImportLookupPosition(file: XMakeFile, place: PsiElement?) {
    val useSite = place?.let { elementInFile(file, it) }
    val scanRoot: ImportScanRootKey
    val offset: Int

    init {
        // A receiver can anchor the scan. Keep the use site's offset for visibility checks.
        val anchor = useSite?.let(::scopeAnchor) ?: file
        scanRoot = ImportScanRootKey.from(PsiImportScanRootQuery.rootAt(anchor))
        offset = useSite?.textOffset ?: anchor.textOffset
    }

    private fun elementInFile(file: XMakeFile, place: PsiElement): PsiElement {
        return when {
            place.containingFile == file -> place
            file.textLength <= 0 -> file
            else -> {
                val offset = place.textOffset.coerceIn(0, file.textLength - 1)
                file.findElementAt(offset) ?: file
            }
        }
    }

    private fun scopeAnchor(place: PsiElement): PsiElement {
        (place as? LuaIdentifier)?.let { return it }
        PsiTreeUtil.getParentOfType(place, LuaIdentifier::class.java, false)?.let { return it }

        if (place.text == "." || place.text == ":") {
            resolveReceiverBefore(place)?.let { return it }
        }

        val previousLeaf = PsiTreeUtil.prevVisibleLeaf(place)
        if (previousLeaf?.text == "." || previousLeaf?.text == ":") {
            resolveReceiverBefore(previousLeaf)?.let { return it }
        }

        if (place.text.isBlank()) {
            val nearbyLeaf = PsiTreeUtil.prevVisibleLeaf(place) ?: PsiTreeUtil.nextVisibleLeaf(place)
            if (nearbyLeaf != null) {
                return scopeAnchor(nearbyLeaf)
            }
        }

        return place
    }

    private fun resolveReceiverBefore(separatorElement: PsiElement): PsiElement? {
        val receiverLeaf = PsiTreeUtil.prevVisibleLeaf(separatorElement) ?: return null
        return (receiverLeaf as? LuaIdentifier)
            ?: PsiTreeUtil.getParentOfType(receiverLeaf, LuaIdentifier::class.java, false)
    }
}
