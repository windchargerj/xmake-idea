package io.xmake.lang.lua.parser

import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.grammar.LuaParser
import org.antlr.v4.runtime.Parser
import org.antlr.v4.runtime.ParserRuleContext
import org.antlr.v4.runtime.Token
import org.antlr.v4.runtime.TokenStream
import org.antlr.v4.runtime.atn.ATN
import org.antlr.v4.runtime.atn.ATNState
import org.antlr.v4.runtime.atn.DecisionState
import org.antlr.v4.runtime.atn.ParserATNSimulator
import org.antlr.v4.runtime.atn.PredictionContextCache
import org.antlr.v4.runtime.atn.RuleTransition
import org.antlr.v4.runtime.atn.Transition
import org.antlr.v4.runtime.dfa.DFA

class LuaParserATNSimulator(
    parser: Parser,
    atn: ATN,
    decisionToDFA: Array<DFA>,
    sharedContextCache: PredictionContextCache
) : ParserATNSimulator(parser, atn, decisionToDFA, sharedContextCache) {

    private val recoveryTarget: RecoveryTarget? = computeRecoveryTarget(atn)

    override fun adaptivePredict(
        input: TokenStream,
        decision: Int,
        outerContext: ParserRuleContext?
    ): Int {
        if (recoveryTarget != null &&
            decision == recoveryTarget.statementDecision &&
            isUnambiguousParenthesizedCallStart(input)
        ) {
            return recoveryTarget.functioncallStatementAlt
        }

        return super.adaptivePredict(input, decision, outerContext)
    }

    private fun isUnambiguousParenthesizedCallStart(input: TokenStream): Boolean =
        input.LA(1) == LuaLexer.NAME &&
            input.LA(2) == LuaLexer.OP &&
            !startsAssignmentTargetStatement(input)

    /** Whether the statement that starts `name(` is an assignment target, as in `f().x = 1`: its
     *  call chain has a suffix that the `var` rule can name, so the normal prediction must decide. */
    private fun startsAssignmentTargetStatement(input: TokenStream): Boolean {
        var index = skipBalanced(input, 2, "(", ")") ?: return false
        while (true) {
            index = skipVariableSuffixes(input, index) ?: return false
            val token = input.LT(index) ?: return false
            if (token.text != ",") {
                return token.text == "="
            }
            index = skipVariableStart(input, index + 1) ?: return false
        }
    }

    private fun skipVariableStart(input: TokenStream, index: Int): Int? {
        val token = input.LT(index) ?: return null
        return when {
            token.type == LuaLexer.NAME -> index + 1
            token.text == "(" -> skipBalanced(input, index, "(", ")")
            else -> null
        }
    }

    private fun skipVariableSuffixes(input: TokenStream, start: Int): Int? {
        var index = start
        while (true) {
            val token = input.LT(index) ?: return null
            when {
                token.text == "." -> {
                    val name = input.LT(index + 1) ?: return null
                    if (name.type != LuaLexer.NAME) return null
                    index += 2
                }
                token.text == "[" -> index = skipBalanced(input, index, "[", "]") ?: return null
                token.text == "(" -> index = skipBalanced(input, index, "(", ")") ?: return null
                token.text == "{" -> index = skipBalanced(input, index, "{", "}") ?: return null
                token.text == ":" -> {
                    val name = input.LT(index + 1) ?: return null
                    if (name.type != LuaLexer.NAME) return null
                    index = skipArgument(input, index + 2) ?: return null
                }
                token.type in STRING_TOKENS -> index += 1
                else -> return index
            }
        }
    }

    private fun skipArgument(input: TokenStream, index: Int): Int? {
        val token = input.LT(index) ?: return null
        return when {
            token.text == "(" -> skipBalanced(input, index, "(", ")")
            token.text == "{" -> skipBalanced(input, index, "{", "}")
            token.type in STRING_TOKENS -> index + 1
            else -> null
        }
    }

    private fun skipBalanced(input: TokenStream, start: Int, open: String, close: String): Int? {
        if (input.LT(start)?.text != open) return null
        var depth = 0
        var index = start
        while (true) {
            val token = input.LT(index) ?: return null
            if (token.type == Token.EOF) return null
            if (token.text == open) depth++
            if (token.text == close) {
                depth--
                if (depth == 0) return index + 1
            }
            index++
        }
    }

    companion object {
        private val STRING_TOKENS = setOf(
            LuaLexer.NORMALSTRING,
            LuaLexer.CHARSTRING,
            LuaLexer.LONGSTRING,
            LuaLexer.UNTERMINATED_NORMALSTRING,
            LuaLexer.UNTERMINATED_CHARSTRING,
            LuaLexer.UNTERMINATED_LONGSTRING,
        )

        internal data class RecoveryTarget(
            val statementDecision: Int,
            val functioncallStatementAlt: Int,
        )

        internal fun computeRecoveryTarget(atn: ATN): RecoveryTarget? {
            for (decision in 0 until atn.numberOfDecisions) {
                val decisionState = atn.getDecisionState(decision)
                if (decisionState.ruleIndex != LuaParser.RULE_stat) {
                    continue
                }

                val functioncallStatementAlt = findFunctioncallStatementAlt(decisionState)
                if (functioncallStatementAlt != null) {
                    return RecoveryTarget(decision, functioncallStatementAlt)
                }
            }

            return null
        }

        private fun findFunctioncallStatementAlt(decisionState: DecisionState): Int? {
            for (transitionIndex in 0 until decisionState.numberOfTransitions) {
                val transition = decisionState.transition(transitionIndex)
                if (entersRule(transition, LuaParser.RULE_functioncall, mutableSetOf())) {
                    return transitionIndex + 1
                }
            }

            return null
        }

        private fun entersRule(
            transition: Transition,
            ruleIndex: Int,
            visitedStates: MutableSet<Int>
        ): Boolean {
            if (transition is RuleTransition) {
                return transition.ruleIndex == ruleIndex
            }

            if (!transition.isEpsilon) {
                return false
            }

            return entersRuleFromState(transition.target, ruleIndex, visitedStates)
        }

        private fun entersRuleFromState(
            state: ATNState,
            ruleIndex: Int,
            visitedStates: MutableSet<Int>
        ): Boolean {
            if (!visitedStates.add(state.stateNumber)) {
                return false
            }

            for (transitionIndex in 0 until state.numberOfTransitions) {
                val transition = state.transition(transitionIndex)
                if (entersRule(transition, ruleIndex, visitedStates)) {
                    return true
                }
            }

            return false
        }
    }
}
