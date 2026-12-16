package io.xmake.lang.lua.grammar;

import io.xmake.lang.lua.dialect.LuaDialect;
import io.xmake.lang.lua.dialect.LuaSyntax;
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
        return syntax.getGlobalDeclarations() && IsGlobalKeyword();
    }

    protected boolean IsGlobalKeyword() {
        Token token = getCurrentToken();
        return token.getType() == LuaLexer.NAME && "global".equals(token.getText());
    }

    /** Whether a name may stand here: not `global` under an engine that reserves the word. */
    protected boolean IsName() {
        return _input.LT(1).getType() == LuaLexer.NAME
            && (syntax.getGlobalIsName() || !syntax.getGlobalDeclarations() || !IsGlobalKeyword());
    }

    protected boolean StartsCall() {
        int tokenType = callSuffixType(_input);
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

    /** Recovery needs an actual opening parenthesis. A bare colon can still be a method being typed. */
    public static boolean startsParenthesizedCall(TokenStream input) {
        return input.LA(1) == LuaLexer.NAME && callSuffixType(input) == LuaLexer.OP;
    }

    /** Look past the name's fields and indices to the first call suffix, as in t[i].f(x).
     * Walk the stream once: repeated LA(k) would rescan every preceding hidden token. */
    private static int callSuffixType(TokenStream input) {
        int next = input.LA(2);
        if (next != LuaLexer.DOT && next != LuaLexer.OB && next != LuaLexer.COL) return next;

        int marker = input.mark();
        int start = input.index();
        try {
            input.consume(); // name
            while (true) {
                switch (input.LA(1)) {
                    case LuaLexer.DOT -> {
                        input.consume();
                        if (input.LA(1) != LuaLexer.NAME) return Token.INVALID_TYPE;
                        input.consume();
                    }
                    case LuaLexer.OB -> {
                        input.consume();
                        int depth = 1;
                        while (depth > 0) {
                            int type = input.LA(1);
                            if (type == Token.EOF) return Token.INVALID_TYPE;
                            if (type == LuaLexer.OB) depth++;
                            if (type == LuaLexer.CB) depth--;
                            input.consume();
                        }
                    }
                    case LuaLexer.COL -> {
                        return input.LA(2) == LuaLexer.NAME && input.LA(3) == LuaLexer.OP
                                ? LuaLexer.OP : LuaLexer.COL;
                    }
                    default -> { return input.LA(1); }
                }
            }
        } finally {
            input.seek(start);
            input.release(marker);
        }
    }

    public static final String MISSING_CLOSING_PAREN = "Expected ')'";

    /** Called before matching EOF. Nested argument lists share that token, and a
     * trailing comma already has its own argument error. */
    protected void reportUnclosedArguments() {
        if (!isMatchedEOF() && _input.LA(-1) != LuaLexer.COMMA && !_errHandler.inErrorRecoveryMode(this)) {
            notifyErrorListeners(MISSING_CLOSING_PAREN);
        }
    }

    protected void reportInvalidExpressionStatement() {
        Token lastExpressionToken = _input.LT(-1);
        notifyErrorListeners(
            lastExpressionToken != null ? lastExpressionToken : getCurrentToken(),
            "expected '=' or call arguments",
            null
        );
    }

}
