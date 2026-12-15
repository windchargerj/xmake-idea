package io.xmake.lang.lua.analysis.calls

import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles

internal sealed class LuaCallSyntaxKind {
    data object MemberCall : LuaCallSyntaxKind()
    data object PlainCall : LuaCallSyntaxKind()
    data object None : LuaCallSyntaxKind()
}

internal object LuaCallSyntaxAnalyzer {

    fun classify(element: LuaIdentifier): LuaCallSyntaxKind {
        if (!LuaIdentifierRoles.isFunctionCall(element)) {
            return LuaCallSyntaxKind.None
        }
        if (LuaCallChainDetector.resolve(element) != null) {
            return LuaCallSyntaxKind.MemberCall
        }
        return LuaCallSyntaxKind.PlainCall
    }
}
