package io.xmake.lang.xmake.ide.documentation

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.arguments.XMakeDocsSignatures
import io.xmake.lang.xmake.analysis.catalog.testProjectApiIndex
import io.xmake.lang.xmake.catalog.api.ApiModel
import java.awt.Color
import java.awt.Font
import javax.swing.JEditorPane
import javax.swing.text.html.HTMLEditorKit

/**
 * How wide the quick-doc page turns out, laid out in the pane the IDE builds it in.
 *
 * The quick doc is a [JEditorPane] with the platform's `HTMLEditorKit`, and its popup sizes
 * itself to the page's preferred width, so that width is what the user sees. The markup alone
 * does not give it: the same text asks for a different width as a table than as paragraphs.
 *
 * Painting the page does not give it either. A headless layout never draws outside the width it
 * is given, so counting pixels at the edge reads as "fits" whatever the page is.
 */
class XMakeApiDocumentationLayoutTest : XMakeTestCase() {

    fun testEveryPageAsksForLessWidthThanThePopupGivesIt() {
        for (fullName in PAGES) {
            val width = preferredWidth(pageOf(fullName))

            assertTrue(
                "$fullName: the page asks for ${width}px, more than the ${MAX_POPUP_WIDTH}px a " +
                    "quick-doc popup can be expected to give it",
                width <= MAX_POPUP_WIDTH,
            )
        }
    }

    /** A page laid out in columns, or one that lines its sections up beside each other, asks for
     *  the width of all its text with a space between; laid out in paragraphs it asks for the
     *  width of its longest paragraph. The gap between the two is what keeps the popup narrow. */
    fun testEveryPageAsksForALongestParagraphNotForAllItsText() {
        for (fullName in PAGES) {
            val page = pageOf(fullName)
            val pageWidth = preferredWidth(page)
            val proseWidth = preferredWidth("<p>${proseOf(page)}</p>")

            assertTrue(
                "$fullName: the page asks for ${pageWidth}px where all its text on one line " +
                    "asks for ${proseWidth}px; the page is laid out as columns, not paragraphs",
                pageWidth * 2 < proseWidth,
            )
        }
    }

    /** The page's text with every mark removed: what the page would be as one paragraph. */
    private fun proseOf(page: String): String {
        val text = page.replace("<br>", " ").replace(TAG, " ")
        return text.split(' ').filter(String::isNotBlank).joinToString(" ")
    }

    private fun pageOf(fullName: String): String {
        val api: ApiModel = requireNotNull(project.testProjectApiIndex().findByFullName(fullName)) {
            "Missing test API: $fullName"
        }
        return XMakeApiDocumentationHtml.of(api, XMakeDocsSignatures.installedXMakeVersion(project))
    }

    /** The width the page asks for. A `JEditorPane` derives it from its document, not from the
     *  size it was given, so this is the page's own width and nothing else. */
    private fun preferredWidth(body: String): Int =
        JEditorPane().apply {
            editorKit = HTMLEditorKit()
            isEditable = false
            font = Font(Font.SANS_SERIF, Font.PLAIN, 12)
            background = Color.WHITE
            text = "<html><body>$body</body></html>"
        }.preferredSize.width

    private companion object {
        val PAGES = listOf("target.set_kind", "add_requires", "get_config", "target.add_files")

        val TAG = Regex("<[^>]*>")

        /** The most width a page may ask for: past this the popup opens wider than the editor
         *  beside it leaves room for. */
        const val MAX_POPUP_WIDTH = 620
    }
}
