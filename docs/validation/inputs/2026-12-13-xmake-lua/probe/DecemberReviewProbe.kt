package io.xmake.lang

import com.intellij.openapi.components.service
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.xmake.analysis.context.PsiDomainContextQuery
import io.xmake.lang.xmake.analysis.description.policy.PsiDescriptionPolicyNameExtractor
import io.xmake.lang.xmake.analysis.modules.LocalModuleExportExtractor
import io.xmake.lang.xmake.analysis.query.diagnostics.IdentifierDiagnosticQuery
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.catalog.*
import io.xmake.lang.xmake.ide.navigation.structure.XMakeDomainStructureViewElement

class DecemberReviewProbe : XMakeTestCase() {
    fun testTree() {
        val file = configureXMakeLua("namespace('demo')\ntarget('app')\ntarget_end()\nnamespace_end()")
        var node = XMakeDomainStructureViewElement(file)
        repeat(5) {
            node = node.children.filterIsInstance<XMakeDomainStructureViewElement>().singleOrNull() ?: return
            println("REVIEW tree $it ${node.presentation.presentableText} ${(node.value as com.intellij.psi.PsiElement).textOffset}")
        }
    }
    private fun observe(key: String, source: String) {
        val id = identifierAtCaret(source)
        val state = PsiDomainContextQuery.stateAt(id)
        val ref = id.reference?.resolve()
        val diagnostic = IdentifierDiagnosticQuery.diagnostics(id).map { it.message }
        val type = IdentifierTypeInference.inferType(id)
        val errors = PsiTreeUtil.findChildrenOfType(id.containingFile, PsiErrorElement::class.java).map { it.errorDescription }
        println("REVIEW $key ${state.domain} ${state.configurationType} | $diagnostic | ${ref?.text?.take(60)} @${ref?.textOffset} | $type | $errors")
    }
    fun testContexts() {
        observe("shadow", "local function target(x) end\ntarget('ghost')\npr<caret>int(1)")
        observe("dot", "target.foo('ghost')\npr<caret>int(1)")
        observe("mismatch", "target('a')\noption_end()\nadd_def<caret>ines('X')")
        observe("wrongEnd", "target('a')\nopt<caret>ion_end()")
        observe("nsEnd", "namespace('n')\ntarget('a')\nnamespace_<caret>end()")
        observe("helper", "local function configure()\n add_f<caret>iles('a.c')\nend\ntarget('a')\nconfigure()")
        observe("rule", "rule('r')\non_load(function(t) <caret>t:name() end)")
        observe("zero", "tar<caret>get()\nadd_defines('X')")
        observe("false", "target('a', false)\npr<caret>int(1)")
        observe("hook", "target('a')\non_load(function(t) <caret>t:name() end)")
        observe("before", "target('a')\non_load(function(t) if false then import('core.base.json') end\nj<caret>son.encode({}) end)")
        observe("typeof", "target('a')\non_load(function(t) local a=t\na=1\nprint(<caret>a) end)")
        observe("string", "local s='x'\nprint(s . <caret>x)")
        observe("label", "goto f<caret>inish\n:: finish ::")
        observe("init", "local n=1\nlocal n=<caret>n")
        observe("recur", "local function rec() re<caret>c() end")
        observe("assignfield", "t.name=2\nprint(na<caret>me)")
        observe("hookshadow", "target('t')\nlocal function on_load(f) f(42) end\non_load(function(x) print(<caret>x) end)")
    }
    fun testNames() {
        observe("localfun", "local f=function() end\n<caret>f()")
        observe("callback", "local function each(cb) c<caret>b() end")
        observe("repeat", "repeat local done=true until do<caret>ne")
        observe("member", "local name = 5\ntarget('app')\non_load(function(t) t:na<caret>me() end)")
        observe("write", "local x=0\n<caret>x=1")
        observe("alias", "target('a')\non_load(function(t)\nimport('core.base.json',{alias='a'})\nimport('core.base.json',{alias='b'})\n<caret>a.encode({})\nend)")
        observe("key", "target('a')\non_load(function(t)\nimport('core.base.json',{['alias']='lib'})\nl<caret>ib.encode({})\nend)")
        observe("super", "target('a')\non_load(function(t)\ninherit('core.base.json')\n_su<caret>per.encode({})\nend)")
        observe("reopen", "target('foo')\nadd_imports('core.base.json')\ntarget('foo')\non_load(function(t) j<caret>son.encode({}) end)")
    }
    fun testGrammar() {
        for (src in listOf("factory().value = 1", "local x = a & b == 0", "local a = 1 | 2 & 4", "local a = 'a\nb'")) {
            val f = configureXMakeLua(src)
            val errors = PsiTreeUtil.findChildrenOfType(f,PsiErrorElement::class.java).map { it.errorDescription }
            println("REVIEW parse $src | $errors | " + PsiTreeUtil.findChildrenOfType(f,LuaExpression::class.java).map {it.text})
        }
        val f = configureXMakeLua("set_policy('build.' .. suffix, true)")
        println("REVIEW policy " + PsiTreeUtil.findChildrenOfType(f,LuaString::class.java).map {PsiDescriptionPolicyNameExtractor.staticPolicyName(it)})
        println("REVIEW surface " + LocalModuleExportExtractor.extractTopLevelPublicFunctionNames(project, "local M={}\nM.answer=42\nfunction M.inner() return 1 end\nfunction plain() return 2 end\nreturn M"))
    }
    fun testCold() {
        (project.service<XMakeCatalogSource>() as FakeXMakeCatalogSource).makeApiUnavailable()
        observe("cold", "target('a')\nadd_fi<caret>les('a.c')")
    }
}
