package io.xmake.lang.lua.parser

import com.intellij.openapi.progress.ProgressManager
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.grammar.LuaParser
import io.xmake.lang.lua.grammar.LuaParserBase
import org.antlr.v4.runtime.NoViableAltException
import org.antlr.v4.runtime.Parser
import org.antlr.v4.runtime.ParserRuleContext
import org.antlr.v4.runtime.Token
import org.antlr.v4.runtime.TokenStream
import org.antlr.v4.runtime.atn.ATN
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

    private val prefixDecision = atn.ruleToStartState[LuaParser.RULE_prefixexp].transition(0).target as? DecisionState
    private val prefixCallAlt = prefixDecision?.let { findAlternative(it, LuaParser.RULE_functioncall) }

    override fun adaptivePredict(
        input: TokenStream,
        decision: Int,
        outerContext: ParserRuleContext?
    ): Int {
        val target = recoveryTarget
        val expression = decision == prefixDecision?.decision
        val callAlt = when {
            expression -> prefixCallAlt
            target != null && decision == target.statementDecision -> target.functioncallStatementAlt
            else -> null
        }
        if (callAlt == null || input.LA(1) != LuaLexer.NAME) {
            return super.adaptivePredict(input, decision, outerContext)
        }

        // A call result needs a suffix to be an assignment target. In an expression
        // name( is unambiguous even when its argument list is unfinished.
        if (input.LA(2) == LuaLexer.OP && (expression || !hasCallSuffix(input))) return callAlt

        // Preserve assignments such as t.f().x = 1. Only reconsider a failed prediction
        // or a variable where the actual arguments would be stranded, as in g(t[i].f(.
        val alternative = try {
            super.adaptivePredict(input, decision, outerContext)
        } catch (failure: NoViableAltException) {
            if (LuaParserBase.startsParenthesizedCall(input)) return callAlt
            throw failure
        }
        if (alternative == callAlt) return alternative
        if (!expression && alternative != target?.invalidExpressionStatementAlt) return alternative
        return if (LuaParserBase.startsParenthesizedCall(input)) callAlt else alternative
    }

    /** Walk the first parentheses once. Increasing LT(k) repeatedly would rescan
     *  the same tokens on a channel-filtering CommonTokenStream. */
    private fun hasCallSuffix(input: TokenStream): Boolean {
        val marker = input.mark()
        val start = input.index()
        try {
            input.consume() // name
            var depth = 0
            do {
                ProgressManager.checkCanceled()
                when (input.LA(1)) {
                    Token.EOF -> return false
                    LuaLexer.OP -> depth++
                    LuaLexer.CP -> depth--
                }
                input.consume()
            } while (depth > 0)

            return when (input.LA(1)) {
                LuaLexer.DOT, LuaLexer.OB, LuaLexer.COL, LuaLexer.OP, LuaLexer.OCU, in LUA_STRING_TOKENS -> true
                else -> false
            }
        } finally {
            input.seek(start)
            input.release(marker)
        }
    }

    companion object {
        internal data class RecoveryTarget(
            val statementDecision: Int,
            val functioncallStatementAlt: Int,
            val invalidExpressionStatementAlt: Int,
        )

        internal fun computeRecoveryTarget(atn: ATN): RecoveryTarget? {
            for (decision in 0 until atn.numberOfDecisions) {
                val decisionState = atn.getDecisionState(decision)
                if (decisionState.ruleIndex != LuaParser.RULE_stat) {
                    continue
                }

                val call = findAlternative(decisionState, LuaParser.RULE_functioncall) ?: continue
                val invalid = findAlternative(decisionState, LuaParser.RULE_invalidExpressionStatement) ?: continue
                return RecoveryTarget(decision, call, invalid)
            }

            return null
        }

        private fun findAlternative(decisionState: DecisionState, ruleIndex: Int): Int? {
            for (transitionIndex in 0 until decisionState.numberOfTransitions) {
                val transition = decisionState.transition(transitionIndex)
                if (entersRule(transition, ruleIndex, mutableSetOf())) {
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
            if (transition is RuleTransition) return transition.ruleIndex == ruleIndex
            if (!transition.isEpsilon) return false

            // Only epsilon transitions can precede the rule without consuming input.
            val state = transition.target
            if (!visitedStates.add(state.stateNumber)) return false
            return (0 until state.numberOfTransitions).any { index ->
                entersRule(state.transition(index), ruleIndex, visitedStates)
            }
        }
    }
}
