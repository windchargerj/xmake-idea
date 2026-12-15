package io.xmake.lang.xmake.analysis.script.imports

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPointerManager
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.calls.PsiPlainXMakeCallEligibility
import io.xmake.lang.xmake.script.modules.ModuleImportParseException
import io.xmake.lang.xmake.script.modules.ModuleImportSpec

internal object PsiScriptImportCallParser {

    private val LOG = logger<PsiScriptImportCallParser>()

    private val IMPORT_FUNCTION_NAMES = setOf("import", "inherit")

    fun parse(call: LuaFunctionCall): Result<ModuleImportSpec> =
        parseDeclaration(call).map(PsiModuleImport::spec)

    fun resolveRootDir(call: LuaFunctionCall): String? =
        ReadAction.computeBlocking<String?, RuntimeException> {
            parseOptions(call).rootDir
        }

    fun resolveNoLocal(call: LuaFunctionCall): Boolean =
        ReadAction.computeBlocking<Boolean, RuntimeException> {
            parseOptions(call).noLocal
        }

    internal fun parseDeclaration(call: LuaFunctionCall): Result<PsiModuleImport> =
        ReadAction.computeBlocking<Result<PsiModuleImport>, RuntimeException> {
            parseDeclarationInternal(call)
        }

    fun isImportCall(call: LuaFunctionCall): Boolean =
        ReadAction.computeBlocking<Boolean, RuntimeException> {
            PsiPlainXMakeCallEligibility.isEligiblePlainXMakeCall(call, IMPORT_FUNCTION_NAMES)
        }

    private fun parseDeclarationInternal(call: LuaFunctionCall): Result<PsiModuleImport> {
        return try {
            val functionName = call.calleeName
                ?: return Result.failure(
                    ModuleImportParseException("Missing function name")
                )

            if (functionName !in IMPORT_FUNCTION_NAMES) {
                return Result.failure(
                    ModuleImportParseException("Expected import() or inherit() call")
                )
            }

            val args = call.arguments
            if (args.isEmpty()) {
                return Result.failure(
                    ModuleImportParseException("Missing module path argument")
                )
            }

            val modulePath = ImportModulePathParser.parse(args[0])
                .getOrElse { return Result.failure(it) }
            val options = parseOptions(args)
            val returnCaptureName = ImportReturnCaptureAliasExtractor.extract(call)

            val spec = if (functionName == "inherit") {
                options.toInheritedImportSpec(modulePath)
            } else {
                options.toImportSpec(modulePath)
            }
            Result.success(
                PsiModuleImport(
                    spec = spec,
                    returnCaptureName = returnCaptureName,
                    declarationPointer = SmartPointerManager.createPointer(call as PsiElement)
                )
            )
        } catch (e: ModuleImportParseException) {
            Result.failure(e)
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (e: RuntimeException) {
            LOG.warn("Parsing an import call failed unexpectedly; the call answers as no import", e)
            Result.failure(parseError(e.message))
        }
    }

    private fun parseOptions(call: LuaFunctionCall) =
        parseOptions(call.arguments)

    private fun parseOptions(args: List<PsiElement>): ImportCallOptions =
        args.getOrNull(1)
            ?.let(ImportCallOptionsParser::parse)
            ?: ImportCallOptions()

    private fun parseError(message: String?): ModuleImportParseException =
        ModuleImportParseException("Parse error: $message")
}
