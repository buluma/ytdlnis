package com.deniscerri.ytdl

import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class AccessibilityLayoutTest {
    private val resources = File("src/main/res")
    private val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()

    private fun control(layout: File, id: String): Element {
        val nodes = parser.parse(layout).getElementsByTagName("*")
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .single { it.getAttribute("android:id") == "@+id/$id" }
    }

    private fun checkTarget(layout: File, id: String) {
        val view = control(layout, id)
        for (axis in listOf("width", "height")) {
            assertEquals("$layout $id $axis", "@dimen/icon_touch_target", view.getAttribute("android:layout_$axis"))
        }
        assertNotEquals("$layout $id must allow keyboard focus", "false", view.getAttribute("android:focusable"))
    }

    @Test fun sharedTouchTargetIsAtLeast48dp() {
        val values = parser.parse(resources.resolve("values/dimens.xml")).getElementsByTagName("dimen")
        val size = (0 until values.length).map { values.item(it) as Element }
            .single { it.getAttribute("name") == "icon_touch_target" }.textContent
        assertTrue(size.endsWith("dp") && size.removeSuffix("dp").toInt() >= 48)
    }

    @Test fun searchSubmitIsAccessibleInEveryConfiguration() {
        val layouts = resources.walk().filter { it.name == "fragment_home.xml" }.toList()
        assertTrue(layouts.isNotEmpty())
        for (layout in layouts) {
            assertEquals(layout.path, "@string/search", control(layout, "init_search_query").getAttribute("android:contentDescription"))
            checkTarget(layout, "init_search_query")
        }
    }

    @Test fun downloadAndSuggestionActionsHaveRoomForTouchAndKeyboardInput() {
        for ((layout, id) in listOf(
            "active_download_card" to "active_download_resume",
            "active_download_card" to "active_download_delete",
            "active_download_card_minified" to "options",
            "queued_download_card" to "options",
            "search_suggestion_item" to "set_search_query_button"
        )) checkTarget(resources.resolve("layout/$layout.xml"), id)
    }

    @Test fun bothUpdateNoticesExposeADismissAction() {
        for (name in listOf("layout_update_snackbar", "layout_package_update_snackbar")) {
            val layout = resources.resolve("layout/$name.xml")
            assertEquals("@string/dismiss", control(layout, "btn_close_update").getAttribute("android:contentDescription"))
            checkTarget(layout, "btn_close_update")
        }
    }
}
