package io.xmake.lang.xmake.analysis.description.hooks

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFieldList
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaTableConstructor

class PsiDescriptionAddImportsModulePathExtractorTest : XMakeTestCase() {

    fun testExtractsExactSingleAndDoubleQuotedModulePaths() {
        assertEquals(
            listOf(valid("Core.Base=Json")),
            AddImportsModulePaths.extract(argument("add_imports(\"Core.Base=Json\")")),
        )
        assertEquals(
            listOf(valid("core.base.option")),
            AddImportsModulePaths.extract(argument("add_imports('core.base.option')")),
        )
    }

    fun testPreservesArrayOrderDuplicatesCaseAndInvalidItems() {
        val argument = argument(
            "add_imports({\"Core.A\", true, \"Core.A\", prefix .. \"Dyn\", \"core.a\"})",
        )
        val fields = arrayFields(argument)

        val results = AddImportsModulePaths.extract(argument)

        assertEquals(5, results.size)
        assertEquals(valid("Core.A"), results[0])
        assertSame(fields[1], (results[1] as AddImportsModulePaths.Result.Invalid).element)
        assertEquals(valid("Core.A"), results[2])
        assertSame(fields[3], (results[3] as AddImportsModulePaths.Result.Invalid).element)
        assertEquals(valid("core.a"), results[4])
    }

    fun testEqualsInsideAStringIsPositionalAndKeyedFieldsRemainInvalid() {
        val argument = argument("add_imports({\"a=b\", name = \"module\", [1] = \"other\"})")
        val fields = arrayFields(argument)

        val results = AddImportsModulePaths.extract(argument)

        assertEquals(3, results.size)
        assertEquals(valid("a=b"), results[0])
        for (index in 1..2) {
            assertSame(
                fields[index],
                (results[index] as AddImportsModulePaths.Result.Invalid).element,
            )
        }
    }

    fun testBlankAndDynamicArgumentsRemainInvalidAtOriginalElement() {
        listOf(
            "add_imports('   ')",
            "add_imports(prefix .. 'core.base.json')",
            "add_imports(true)",
        ).forEach { code ->
            val argument = argument(code)
            val result = AddImportsModulePaths.extract(argument).single()

            assertSame(
                argument,
                (result as AddImportsModulePaths.Result.Invalid).element,
            )
        }
    }

    fun testEmptyTableAndDynamicTableWrapperRemainInvalidAtOriginalProjectionElement() {
        val emptyTableArgument = argument("add_imports({})")
        val emptyTable = requireNotNull(
            PsiTreeUtil.findChildOfType(emptyTableArgument, LuaTableConstructor::class.java),
        )
        val emptyResult = AddImportsModulePaths.extract(emptyTableArgument).single()
        assertSame(
            emptyTable,
            (emptyResult as AddImportsModulePaths.Result.Invalid).element,
        )

        val dynamicArgument = argument("add_imports(({\"core.base.json\"}).modules)")
        val dynamicResult = AddImportsModulePaths.extract(dynamicArgument).single()
        assertSame(
            dynamicArgument,
            (dynamicResult as AddImportsModulePaths.Result.Invalid).element,
        )
    }

    private fun argument(code: String): PsiElement {
        val file = configureXMakeLua(code)
        val call = requireNotNull(PsiTreeUtil.findChildOfType(file, LuaFunctionCall::class.java))
        return requireNotNull(call.arguments.firstOrNull())
    }

    private fun arrayFields(argument: PsiElement): List<PsiElement> {
        val table = requireNotNull(PsiTreeUtil.findChildOfType(argument, LuaTableConstructor::class.java))
        val fieldList = requireNotNull(PsiTreeUtil.findChildOfType(table, LuaFieldList::class.java))
        return fieldList.children.filter { field ->
            PsiTreeUtil.findChildOfType(field, LuaExpression::class.java) != null
        }
    }

    private fun valid(modulePath: String) =
        AddImportsModulePaths.Result.Valid(
            io.xmake.lang.xmake.script.modules.ModulePath(modulePath),
        )
}
