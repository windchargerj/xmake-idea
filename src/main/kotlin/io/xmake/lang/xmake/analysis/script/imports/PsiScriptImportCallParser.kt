package io.xmake.lang.xmake.analysis.script.imports

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPointerManager
import io.xmake.lang.lua.analysis.calls.isDirectGlobalCall
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.script.modules.ModuleImportParseException
import io.xmake.lang.xmake.script.modules.ModuleImportSpec

internal object PsiScriptImportCallParser {

    private val LOG = logger<PsiScriptImportCallParser>()

    private val IMPORT_FUNCTION_NAMES = setOf("import", "inherit")

    fun parse(call: LuaFunctionCall): Result<ModuleImportSpec> =
        parseDeclaration(call).map(PsiModuleImport::spec)

    fun resolveRootDir(call: LuaFunctionCall): String? =
        ReadAction.computeBlocking<String?, RuntimeException> {
            parseOptions(call.arguments).rootDir
        }

    fun resolveNoLocal(call: LuaFunctionCall): Boolean =
        ReadAction.computeBlocking<Boolean, RuntimeException> {
            parseOptions(call.arguments).noLocal
        }

    internal fun parseDeclaration(call: LuaFunctionCall): Result<PsiModuleImport> =
        ReadAction.computeBlocking<Result<PsiModuleImport>, RuntimeException> {
            parseDeclarationInternal(call)
        }

    fun isImportCall(call: LuaFunctionCall): Boolean =
        ReadAction.computeBlocking<Boolean, RuntimeException> {
            call.isDirectGlobalCall(IMPORT_FUNCTION_NAMES)
        }

    private fun parseDeclarationInternal(call: LuaFunctionCall): Result<PsiModuleImport> {
        return try {
            val functionName = call.calleeName ?: return invalidCall("Missing function name")
            if (functionName !in IMPORT_FUNCTION_NAMES) return invalidCall("Expected import() or inherit() call")

            val args = call.arguments
            val path = args.firstOrNull() ?: return invalidCall("Missing module path argument")
            val modulePath = ImportModulePathParser.parse(path).getOrElse { return Result.failure(it) }
            val options = parseOptions(args)
            val assignmentName = ImportAssignment.targetName(call)

            val spec = if (functionName == "inherit") {
                options.toInheritedImportSpec(modulePath)
            } else {
                options.toImportSpec(modulePath)
            }
            Result.success(
                PsiModuleImport(
                    spec = spec,
                    assignmentName = assignmentName,
                    importCallPointer = SmartPointerManager.createPointer(call as PsiElement)
                )
            )
        } catch (e: ModuleImportParseException) {
            Result.failure(e)
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (e: RuntimeException) {
            LOG.warn("Parsing an import call failed unexpectedly; the call answers as no import", e)
            invalidCall("Parse error: ${e.message}")
        }
    }

    private fun invalidCall(message: String): Result<PsiModuleImport> =
        Result.failure(ModuleImportParseException(message))

    private fun parseOptions(args: List<PsiElement>): ImportCallOptions =
        args.getOrNull(1)
            ?.let(ImportCallOptionsParser::parse)
            ?: ImportCallOptions()
}
