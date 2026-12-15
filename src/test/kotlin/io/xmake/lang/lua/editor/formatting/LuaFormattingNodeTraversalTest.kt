package io.xmake.lang.lua.editor.formatting

import com.intellij.psi.TokenType
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.xmake.language.XMakeLanguage

class LuaFormattingNodeTraversalTest : XMakeTestCase() {

    fun testRootBlockIsPreservedWhileWhitespaceIsDroppedAndCommentsRemain() {
        code {
            """
            -- comment
            local value = 1
            """
        }.editor {
            val traversal = LuaFormattingNodeTraversal(XMakeLanguage.INSTANCE)
            val chunk = requireNotNull(PsiTreeUtil.findChildOfType(file, LuaChunk::class.java))
            val rootBlock = requireNotNull(PsiTreeUtil.findChildOfType(chunk, LuaBlock::class.java))

            assertTrue(traversal.childrenOf(chunk.node).contains(rootBlock.node))

            val rootChildren = traversal.childrenOf(rootBlock.node)
            assertTrue(rootChildren.none { it.elementType == TokenType.WHITE_SPACE })
            assertTrue(rootChildren.any(traversal::isMeaningfulNode))

            val commentNode = descendants(file.node).single(traversal::isCommentNode)
            val commentParent = requireNotNull(commentNode.treeParent)
            assertTrue(traversal.childrenOf(commentParent).contains(commentNode))
        }
    }

    fun testNestedLuaBlockIsFlattenedForFormattingChildren() {
        code {
            """
            local function build()
                local value = 1
            end
            """
        }.editor {
            val traversal = LuaFormattingNodeTraversal(XMakeLanguage.INSTANCE)
            val functionBody = requireNotNull(
                PsiTreeUtil.findChildOfType(file, LuaFunctionBody::class.java)
            )
            val nestedBlock = requireNotNull(
                PsiTreeUtil.findChildOfType(functionBody, LuaBlock::class.java)
            )
            val formattingChildren = traversal.childrenOf(functionBody.node)

            assertFalse(formattingChildren.contains(nestedBlock.node))
            assertTrue(formattingChildren.none { it.psi is LuaBlock })
            assertTrue(formattingChildren.any { it.text.contains("local value") })
        }
    }

    fun testCommentOnlyNestedBlockIsNotMeaningful() {
        code {
            """
            local function build()
                -- comment only
            end
            """
        }.editor {
            val traversal = LuaFormattingNodeTraversal(XMakeLanguage.INSTANCE)
            val functionBody = requireNotNull(
                PsiTreeUtil.findChildOfType(file, LuaFunctionBody::class.java)
            )
            val nestedBlock = requireNotNull(
                PsiTreeUtil.findChildOfType(functionBody, LuaBlock::class.java)
            )

            assertFalse(traversal.isMeaningfulNode(nestedBlock.node))
            assertTrue(
                traversal.childrenOf(nestedBlock.node).all { traversal.isCommentNode(it) }
            )
        }
    }

    /** A long comment Lua reads to the end of the file, as it refuses to load the file, is
     *  still a comment to the formatter. */
    fun testLongCommentTheFileEndsBeforeItsCloserIsAComment() {
        code {
            """
            local value = 1
            --[[ never closed
            local other = 2
            """.trimIndent()
        }.editor {
            val traversal = LuaFormattingNodeTraversal(XMakeLanguage.INSTANCE)

            val comment = descendants(file.node).filter(traversal::isCommentNode).single()
            assertEquals("--[[ never closed\nlocal other = 2", comment.text)
            assertFalse(traversal.isMeaningfulNode(comment))
        }
    }

    private fun descendants(root: com.intellij.lang.ASTNode): List<com.intellij.lang.ASTNode> = buildList {
        fun visit(node: com.intellij.lang.ASTNode) {
            add(node)
            var child = node.firstChildNode
            while (child != null) {
                visit(child)
                child = child.treeNext
            }
        }
        visit(root)
    }
}
