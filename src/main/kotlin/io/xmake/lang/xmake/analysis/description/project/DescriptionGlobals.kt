package io.xmake.lang.xmake.analysis.description.project

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.analysis.isUnreachable
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.location.storedFileOrNull

internal object DescriptionGlobals {

    fun writesBefore(place: PsiElement, offset: Int): Sequence<LuaIdentifier> {
        val model = DescriptionModel.forPlace(place) ?: return LuaNameVisibility.environmentWritesBefore(place, offset)
        val source = place.storedFileOrNull()?.virtualFile
        val writes = model.globalWritesAt(place, offset)
        if (model.hasLoaded(source)) return writes

        // A file outside the load graph has no project checkpoint for its own edits.
        return LuaNameVisibility.environmentWritesBefore(place, offset) + writes
    }

    fun isDefinitelyNotExecuted(element: PsiElement): Boolean = element.isUnreachable()
}
