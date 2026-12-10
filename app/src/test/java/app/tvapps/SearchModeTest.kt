package app.tvapps

import org.junit.Assert.assertEquals
import org.junit.Test

/** 25.0: режим поиска верхней строки возвращается таким, каким был до выключения. */
class SearchModeTest {
    private fun top(search: Boolean, voice: Boolean, icon: Boolean = false) = HTop(voice = voice, search = search, searchIcon = icon)

    @Test fun oldLayoutMicOnlyComesBackAsMic() {
        val t = top(search = false, voice = true)            // старая раскладка: поле выкл, голос вкл
        assertEquals(SearchMode.MIC, t.searchMode)
        val off = t.toggledSearch()
        assertEquals(SearchMode.OFF, off.searchMode)
        assertEquals(SearchMode.MIC, off.toggledSearch().searchMode)
    }

    @Test fun iconComesBackAsIcon() {
        val off = top(search = true, voice = true, icon = true).toggledSearch()
        assertEquals(SearchMode.OFF, off.searchMode)
        assertEquals(SearchMode.ICON, off.toggledSearch().searchMode)
    }

    @Test fun fieldComesBackAsFieldAndTwiceIsStable() {
        var t = top(search = true, voice = false)
        repeat(3) { t = t.toggledSearch(); t = t.toggledSearch() }
        assertEquals(SearchMode.FIELD, t.searchMode)
    }

    @Test fun choiceWhileOffIsRemembered() {
        val off = top(search = true, voice = false).toggledSearch().withSearchMode(SearchMode.MIC).toggledSearch()
        assertEquals(SearchMode.OFF, off.searchMode)
        assertEquals(SearchMode.MIC, off.toggledSearch().searchMode)
    }
}
