package io.xmake.lang.lua.editor.commenting

import io.xmake.lang.XMakeTestCase

class LuaCommenterTest : XMakeTestCase() {

    fun testExposesLuaCommentPrefixes() {
        val commenter = LuaCommenter()

        assertEquals("--", commenter.lineCommentPrefix)
        assertEquals("--[[", commenter.blockCommentPrefix)
        assertEquals("]]", commenter.blockCommentSuffix)
        assertNull(commenter.commentedBlockCommentPrefix)
        assertNull(commenter.commentedBlockCommentSuffix)
        assertFalse(commenter.blockCommentRequiresFullLineSelection())
    }
}
