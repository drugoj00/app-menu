package app.tvapps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** 28.0: смена картинок из папки, время суток, строка сети для QR. */
class Version28Test {
    private val list = listOf(File("a.jpg"), File("b.mp4"), File("c.jpg"))

    @Test fun nextGoesInTurnAndWraps() {
        assertEquals("b.mp4", FolderWalls.next(list, "a.jpg", false)!!.name)
        assertEquals("a.jpg", FolderWalls.next(list, "c.jpg", false)!!.name)
        assertEquals("a.jpg", FolderWalls.next(list, null, false)!!.name)
        assertNull(FolderWalls.next(emptyList(), null, false))
        assertEquals("a.jpg", FolderWalls.next(listOf(File("a.jpg")), "a.jpg", true)!!.name)
    }

    @Test fun shuffleNeverRepeatsCurrent() {
        repeat(200) { assertNotEquals("b.mp4", FolderWalls.next(list, "b.mp4", true)!!.name) }
    }

    @Test fun timeSlots() {
        assertEquals(listOf(3, 0, 0, 1, 1, 2, 2, 3), listOf(5, 6, 10, 11, 16, 17, 22, 23).map { FolderWalls.timeSlot(it) })
    }

    @Test fun wifiQrText() {
        assertEquals("WIFI:T:WPA;S:Guest;P:12345678;;", qrText("Guest\n12345678"))
        assertEquals("WIFI:T:nopass;S:A\\;B;P:;;", qrText("A;B"))
        assertNull(qrText(""))
    }
}
