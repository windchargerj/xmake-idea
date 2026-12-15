package io.xmake.lang.xmake.analysis.inference.receiver

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.context.PsiApiLookupContext
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.script.modules.ModulePath
import org.junit.Assert.assertEquals

/** The type a member call on a local receiver reads, inferred from the receiver's binding.
 *  This is the read path the inferred type of VisibleSymbol.Local exists for: a receiver of
 *  no inferable type would answer unknown and read as a missing one. */
class MemberReceiverTypeInferenceTest : XMakeTestCase() {

    fun testALocalReceiverCarriesTheTypeItsBindingInfers() {
        code {
            """
            target("demo")
                on_load(function (target)
                    local json = import("core.base.json")
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val receiver = identifiers("json").last()
            val context = PsiApiLookupContext.forIdentifier(receiver)

            assertEquals(
                XMakeType.Module(ModulePath("core.base.json"), hasUnknownMembers = true),
                MemberReceiverTypeInference.receiverType(receiver, receiver.name, context = context),
            )
        }
    }

    fun testAReceiverWithoutAnInferableBindingAnswersUnknown() {
        code {
            """
            target("demo")
                on_load(function (target)
                    local tagged
                    tagged.key = "value"
                end)
            target_end()
            """.trimIndent()
        }.editor {
            val receiver = identifiers("tagged").last()
            val context = PsiApiLookupContext.forIdentifier(receiver)

            assertEquals(
                XMakeType.Unknown,
                MemberReceiverTypeInference.receiverType(receiver, receiver.name, context = context),
            )
        }
    }
}
