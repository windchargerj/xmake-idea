package io.xmake.lang.xmake.ide.completion.candidates

import io.xmake.lang.lua.analysis.VisibleDeclarationSemantics
import io.xmake.lang.xmake.ide.completion.api.ApiCompletionEntry

internal sealed interface XMakeCompletionCandidate {
    data class Api(val entry: ApiCompletionEntry) : XMakeCompletionCandidate
    data class Module(val name: String, val typeText: String) : XMakeCompletionCandidate
    data class ModulePath(val name: String) : XMakeCompletionCandidate
    data class PolicyName(val name: String) : XMakeCompletionCandidate
    data class Label(val name: String) : XMakeCompletionCandidate
    data class EnumValue(val name: String, val paramName: String) : XMakeCompletionCandidate
    /** A named thing the argument refers to (a property, a target, a platform...). */
    data class Name(val name: String, val typeText: String) : XMakeCompletionCandidate
    data class FilePath(val name: String) : XMakeCompletionCandidate
    data class VisibleDeclaration(val declaration: VisibleDeclarationSemantics) : XMakeCompletionCandidate
    data class Keyword(val keyword: String) : XMakeCompletionCandidate
    /** A key of a scope table: `showmenu` for `set_showmenu` in `option("fast", {showmenu = true})`. */
    data class TableKey(val key: String, val signature: String?, val scope: String) : XMakeCompletionCandidate
}
