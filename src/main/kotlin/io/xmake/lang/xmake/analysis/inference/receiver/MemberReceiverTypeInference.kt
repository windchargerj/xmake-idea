package io.xmake.lang.xmake.analysis.inference.receiver

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.symbol.visible.resolution.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.types.XMakeType

internal object MemberReceiverTypeInference {

    /** The binding [name] resolves to before [beforeOffset]; null when nothing answers or
     *  [name] is not a single identifier. A local binding carries its inferred type. */
    fun receiverSymbol(
        place: PsiElement,
        name: String,
        beforeOffset: Int = place.textOffset,
        context: ApiLookupView
    ): VisibleSymbol? {
        if (name.contains('.') || name.contains(':')) return null
        return when (val symbol = VisibleSymbolResolver.find(place, name, beforeOffset, context)) {
            is VisibleSymbol.LuaBinding ->
                symbol.copy(inferredType = IdentifierTypeInference.inferType(symbol.declaration, context))

            else -> symbol
        }
    }

    /** [receiverSymbol]'s type for a member call: a binding without an inferable type answers
     *  [XMakeType.Unknown], so a found receiver never reads as a missing one. */
    fun receiverType(
        place: PsiElement,
        receiverName: String,
        beforeOffset: Int = place.textOffset,
        context: ApiLookupView
    ): XMakeType? =
        receiverSymbol(place, receiverName, beforeOffset, context)?.let { it.inferredType ?: XMakeType.Unknown }
}
