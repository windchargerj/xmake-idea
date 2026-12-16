package io.xmake.lang.xmake.analysis.lookup

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.language.XMakeFile

internal data class ImportedMemberCall(
    val file: XMakeFile,
    val receiverPath: String,
    val memberName: String,
    val context: ApiLookupView,
    val place: PsiElement?,
)
