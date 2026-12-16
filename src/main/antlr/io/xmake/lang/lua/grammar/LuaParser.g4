/*

MIT license

Author: Ken Domino, October 2023

Based on previous work of: Kazunori Sakamoto, Alexander Alexeev

*/

// $antlr-format alignTrailingComments true, columnLimit 150, minEmptyLines 1, maxEmptyLinesToKeep 1, reflowComments false, useTab false
// $antlr-format allowShortRulesOnASingleLine false, allowShortBlocksOnASingleLine true, alignSemicolons hanging, alignColons hanging

parser grammar LuaParser;

options {
    tokenVocab = LuaLexer;
    superClass = LuaParserBase;
}

// Insert here @header for parser.

start_
    : chunk EOF
    ;

chunk
    : block
    ;

block
    : stat* retstat?
    ;

// What the engine that runs the file compiles decides which alternatives exist, so that a
// construct of one Lua version is an error under another, as it is for that engine.
stat
    : ';'
    | varlist '=' explist
    | functioncall
    | { this.syntax.getGotoAndLabels() }? label
    | 'break'
    | { this.syntax.getGotoAndLabels() }? 'goto' { this.IsName() }? NAME
    | 'do' block 'end'
    | 'while' exp 'do' block 'end'
    | 'repeat' block 'until' exp
    | 'if' exp 'then' block ('elseif' exp 'then' block)* ('else' block)? 'end'
    | 'for' { this.IsName() }? NAME '=' exp ',' exp (',' exp)? 'do' block 'end'
    | 'for' namelist 'in' explist 'do' block 'end'
    | 'function' funcname funcbody
    | 'local' 'function' { this.IsName() }? NAME funcbody
    | 'local' attnamelist ('=' explist)?
    | { this.StartsGlobalDeclaration() }? globalstat
    | invalidExpressionStatement
    ;

attnamelist
    : { this.IsName() }? NAME attrib? (',' { this.IsName() }? NAME attrib?)*
    ;

attrib
    : { this.syntax.getAttributes() }? '<' { this.IsName() }? NAME '>'
    ;

retstat
    : 'return' explist? ';'?
    ;

label
    : '::' { this.IsName() }? NAME '::'
    ;

funcname
    : { this.IsName() }? NAME ('.' { this.IsName() }? NAME)* (':' { this.IsName() }? NAME)?
    ;

varlist
    : var (',' var)*
    ;

namelist
    : { this.IsName() }? NAME (',' { this.IsName() }? NAME)*
    ;

explist
    : exp (',' exp)*
    ;

exp
    : 'nil'
    | 'false'
    | 'true'
    | number
    | string
    | '...'
    | functiondef
    | prefixexp
    | tableconstructor
    | <assoc = right> exp ('^') exp
    | ('not' | '#' | '-') exp
    | { this.syntax.getBitwise() }? ('~') exp
    | exp ('*' | '/' | '%') exp
    | exp { this.syntax.getIntegerDivision() }? ('//') exp
    | exp ('+' | '-') exp
    | <assoc = right> exp ('..') exp
    | exp { this.syntax.getBitwise() }? ('<<' | '>>') exp
    | exp { this.syntax.getBitwise() }? ('&') exp
    | exp { this.syntax.getBitwise() }? ('~') exp
    | exp { this.syntax.getBitwise() }? ('|') exp
    | exp ('<' | '>' | '<=' | '>=' | '~=' | '==') exp
    | exp ('and') exp
    | exp ('or') exp
    ;

// var ::=  Name | prefixexp '[' exp ']' | prefixexp '.' Name 
var
    : { this.IsName() }? NAME
    | prefixexp ('[' exp ']' | '.' { this.IsName() }? NAME)
    ;

// prefixexp ::= var | functioncall | '(' exp ')'
prefixexp
    : { this.IsName() && !this.StartsCall() }? NAME ( '[' exp ']' | '.' { this.IsName() }? NAME )*
    | functioncall ( '[' exp ']' | '.' { this.IsName() }? NAME )*
    | '(' exp ')' ( '[' exp ']' | '.' { this.IsName() }? NAME )*
    ;

// functioncall ::=  prefixexp args | prefixexp ':' Name args;
functioncall
    :  ( ( { this.IsName() }? NAME | '(' exp ')' ) ( '[' exp ']' | '.' { this.IsName() }? NAME )* ( args | ':' { this.IsName() }? NAME args ) ) ( ( '[' exp ']' | '.' { this.IsName() }? NAME )* ( args | ':' { this.IsName() }? NAME args ) )*
    ;

args
    : '(' explist? (')' | {this.reportUnclosedArguments();} EOF)
    | tableconstructor
    | string
    ;

functiondef
    : 'function' funcbody
    ;

funcbody
    : '(' parlist ')' block 'end'
    ;

/* lparser.c says "is 'parlist' not empty?"
 * That code does so by checking la(1) == ')'.
 * This means that parlist can derive empty.
 */
parlist
    : namelist (',' varargparam)?
    | varargparam
    |
    ;

tableconstructor
    : '{' fieldlist? '}'
    ;

fieldlist
    : field (fieldsep field)* fieldsep?
    ;

field
    : '[' exp ']' '=' exp
    | { this.IsName() }? NAME '=' exp
    | exp
    ;

fieldsep
    : ','
    | ';'
    ;

number
    : INT
    | HEX
    | FLOAT
    | HEX_FLOAT
    ;

string
    : NORMALSTRING
    | CHARSTRING
    | LONGSTRING
    | UNTERMINATED_NORMALSTRING
    | UNTERMINATED_CHARSTRING
    | UNTERMINATED_LONGSTRING
    ;

// Editor-only recovery for the assignment/call statement ambiguity. Lua `var`
// is the complete grammar-derived prefix shared by `varlist '=' explist` and
// prefix expressions that may become calls. Recovering only `var` keeps call
// arguments unavailable to a following recovery statement. The rule follows
// the rules the grammar started with, keeping their generated indices, and
// remains the final stat alternative so prediction prefers complete
// assignments and calls.
invalidExpressionStatement
    : var { this.reportInvalidExpressionStatement(); }
    ;

// varargparam -> '...' [NAME]: Lua 5.5 lets the vararg be named; before it there is `...` only.
varargparam
    : '...' ({ this.syntax.getNamedVararg() }? { this.IsName() }? NAME)?
    ;

// globalstat -> GLOBAL globalfunc | GLOBAL globalstat   (Lua 5.5)
globalstat
    : globalkeyword 'function' { this.IsName() }? NAME funcbody
    | globalkeyword attrib? ('*' | globalname (',' globalname)* ('=' explist)?)
    ;

globalname
    : { this.IsName() }? NAME attrib?
    ;

// `global` is a regular name in the usual build of Lua 5.5; stat's predicate tells the word,
// and what follows it tells a declaration from a use of the word as a name.
globalkeyword
    : { this.IsGlobalKeyword() }? NAME
    ;
