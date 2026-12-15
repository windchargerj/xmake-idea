package io.xmake.lang.xmake.analysis.resolution

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.language.XMakeFile

/** The member of an imported module a call names: the file the call is written in, the path
 *  from its receiver to the member, the member itself, and where the call stands. */
internal data class ImportedMemberCall(
    val file: XMakeFile,
    val receiverPath: String,
    val memberName: String,
    val context: ApiLookupView,
    val place: PsiElement?,
)
