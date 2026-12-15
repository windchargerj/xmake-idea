package io.xmake.lang.lua.grammar;

import io.xmake.lang.lua.dialect.LuaDialect;
import io.xmake.lang.lua.dialect.LuaSyntax;
import org.antlr.v4.runtime.BufferedTokenStream;
import org.antlr.v4.runtime.Parser;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStream;

public abstract class LuaParserBase extends Parser {

    /** What the engine that runs the file compiles. Until it is told, the parser takes the
     *  newest Lua it knows. */
    public LuaSyntax syntax = LuaDialect.LUA_5_5.getSyntax();

    protected LuaParserBase(TokenStream input) {
        super(input);
    }

    /** Whether the word `global` starts a statement and the engine declares globals with it.
     *  What follows the word decides between a declaration and a use of it as a name, as in
     *  Lua's own parser (lparser.c, statement): only `<`, a name, `*` or `function` can. */
    protected boolean StartsGlobalDeclaration() {
        return syntax.getGlobalDeclarations() && IsWord(1, "global");
    }

    protected boolean IsGlobalKeyword() {
        return IsWord(1, "global");
    }

    /** Whether a name may stand here: not `global` under an engine that reserves the word. */
    protected boolean IsName() {
        return _input.LT(1).getType() == LuaLexer.NAME
            && (syntax.getGlobalIsName() || !syntax.getGlobalDeclarations() || !IsWord(1, "global"));
    }

    private boolean IsWord(int index, String word) {
        Token token = _input.LT(index);
        return token.getType() == LuaLexer.NAME && word.equals(token.getText());
    }

    /**
     * Whether the name at the lookahead begins a prefix expression that is no call. The
     * arguments follow the name's own {@code [index]} and {@code .field} suffixes, as in
     * {@code t.f(x)} and {@code t[i](x)}, so the lookahead passes them before it looks.
     */
    protected boolean StartsNoCall() {
        BufferedTokenStream stream = (BufferedTokenStream) _input;
        if (stream.LT(1).getType() != LuaLexer.NAME) return false;
        int index = 2;
        while (true) {
            Token token = stream.LT(index);
            switch (token.getType()) {
                case LuaLexer.DOT -> {
                    if (stream.LT(index + 1).getType() != LuaLexer.NAME) return true;
                    index += 2;
                }
                case LuaLexer.OB -> {
                    index = tokenAfterClosingBracket(stream, index + 1);
                    if (index < 0) return true;
                }
                default -> {
                    return !startsCall(token.getType());
                }
            }
        }
    }

    /** The index of the token after the `]` closing the bracket opened just before [from];
     *  -1 when the input ends first. */
    private static int tokenAfterClosingBracket(BufferedTokenStream stream, int from) {
        int depth = 1;
        for (int index = from; ; index++) {
            int type = stream.LT(index).getType();
            if (type == Token.EOF) return -1;
            if (type == LuaLexer.OB) depth++;
            else if (type == LuaLexer.CB && --depth == 0) return index + 1;
        }
    }

    private static boolean startsCall(int tokenType) {
        return tokenType == LuaLexer.OP
                || tokenType == LuaLexer.OCU
                || tokenType == LuaLexer.COL
                || tokenType == LuaLexer.NORMALSTRING
                || tokenType == LuaLexer.CHARSTRING
                || tokenType == LuaLexer.LONGSTRING
                || tokenType == LuaLexer.UNTERMINATED_NORMALSTRING
                || tokenType == LuaLexer.UNTERMINATED_CHARSTRING
                || tokenType == LuaLexer.UNTERMINATED_LONGSTRING;
    }

    protected void reportInvalidExpressionStatement() {
        Token lastExpressionToken = _input.LT(-1);
        notifyErrorListeners(
            lastExpressionToken,
            "expected '=' or call arguments",
            null
        );
    }

}
