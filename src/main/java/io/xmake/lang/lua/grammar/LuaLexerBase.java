package io.xmake.lang.lua.grammar;

import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.Lexer;
import org.antlr.v4.runtime.misc.Interval;

public abstract class LuaLexerBase extends Lexer {

    protected LuaLexerBase(CharStream input) {
        super(input);
    }

    protected void HandleComment()
    {
        var cs = _input;
        if (cs.LA(1) == '[')
        {
            int sep = skip_sep(cs);
            if (sep >= 2)
            {
                // skip_sep() leaves the bracket that closes the opener unread.
                this.getInterpreter().consume(cs);
                read_long_bracket(cs, sep, LuaLexer.UNTERMINATED_LONG_COMMENT);
                return;
            }
        }
        while (cs.LA(1) != '\n' && cs.LA(1) != -1)
        {
            this.getInterpreter().consume(cs);
        }
    }

    /** Reads the content of a long bracket up to and including its closer of the same level;
     *  the opener is read already. The file ending first makes the token [unfinishedType]: Lua
     *  reads such a bracket to the end of the file and refuses to load it. */
    private void read_long_bracket(CharStream cs, int sep, int unfinishedType) {
        while (true) {
            int c = cs.LA(1);
            if (c == -1) {
                this.setType(unfinishedType);
                return;
            }
            if (c == ']') {
                // A closer of another level was read as content by skip_sep().
                if (skip_sep(cs) == sep) {
                    this.getInterpreter().consume(cs);
                    return;
                }
            }
            else {
                this.getInterpreter().consume(cs);
            }
        }
    }

    private int skip_sep(CharStream cs)
    {
        int count = 0;
        int s = cs.LA(1);
        this.getInterpreter().consume(cs);
        while (cs.LA(1) == '=')
        {
            this.getInterpreter().consume(cs);
            count++;
        }
        if (cs.LA(1) == s) count += 2;
        else if (count == 0) count = 1;
        else count = 0;
        return count;
    }

    public boolean IsLine1Col0()
    {
        CharStream cs = _input;
        return cs.index() == 1;
    }

    protected void HandleLongString() {
        // The rule read '[' '='* '[': its length is what skip_sep() counts for it.
        String opener = _input.getText(Interval.of(_tokenStartCharIndex, _input.index() - 1));
        read_long_bracket(_input, opener.length(), LuaLexer.UNTERMINATED_LONGSTRING);
    }
}
