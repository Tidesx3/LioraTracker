package app.liora.server.store

import app.liora.server.agents.text
import app.liora.server.agents.withAgent
import kotlinx.coroutines.flow.first
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/** Photos an agent adds: upright, not too big, on the day they were taken, and without the camera's notes. */
class JpegsTest {
    /** 40 by 20 pixels: the left half red, the right half blue. */
    private fun picture(format: String): ByteArray {
        val image = BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB)
        for (x in 0..<40) for (y in 0..<20) image.setRGB(x, y, (if (x < 20) Color.RED else Color.BLUE).rgb)
        return ByteArrayOutputStream().also { ImageIO.write(image, format, it) }.toByteArray()
    }

    /** [jpeg] with the notes a camera would leave: which way it was held, and when. */
    private fun withNotes(
        jpeg: ByteArray,
        orientation: Int,
    ): ByteArray {
        val tiff = ByteBuffer.allocate(256)

        fun entry(
            tag: Int,
            type: Int,
            count: Int,
        ) = tiff.putShort(tag.toShort()).putShort(type.toShort()).putInt(count)

        tiff.put("MM".toByteArray()).putShort(42).putInt(8)
        tiff.putShort(2)
        entry(0x0112, 3, 1).putShort(orientation.toShort()).putShort(0)
        entry(0x8769, 4, 1).putInt(38)
        tiff.putInt(0)
        tiff.putShort(2)
        entry(0x9003, 2, 20).putInt(68)
        entry(0x9011, 2, 7).putInt(88)
        tiff.putInt(0)
        for (text in listOf(TAKEN, OFFSET)) tiff.put(text.toByteArray()).put(0)
        val notes = "Exif".toByteArray() + byteArrayOf(0, 0) + tiff.array().copyOf(tiff.position())
        val segment = ByteBuffer.allocate(4).putShort(0xFFE1.toShort()).putShort((notes.size + 2).toShort())
        return jpeg.copyOf(2) + segment.array() + notes + jpeg.copyOfRange(2, jpeg.size)
    }

    private fun decode(bytes: ByteArray?) = ImageIO.read(assertNotNull(bytes).inputStream())

    private fun BufferedImage.isRed(
        x: Int,
        y: Int,
    ) = Color(getRGB(x, y)).let { it.red > 150 && it.blue < 100 }

    @Test
    fun aPhotoHeldSidewaysIsTurnedUpright() {
        val jpeg = picture("jpeg")
        // Turned a quarter to the right, the left half is on top; to the left, at the bottom.
        val right = decode(scaledJpeg(withNotes(jpeg, orientation = 6), 100))
        assertEquals(20 to 40, right.width to right.height)
        assertTrue(right.isRed(10, 5) && !right.isRed(10, 35))
        val left = decode(scaledJpeg(withNotes(jpeg, orientation = 8), 100))
        assertTrue(!left.isRed(10, 5) && left.isRed(10, 35))
        val upsideDown = decode(scaledJpeg(withNotes(jpeg, orientation = 3), 100))
        assertEquals(40 to 20, upsideDown.width to upsideDown.height)
        assertTrue(!upsideDown.isRed(5, 10) && upsideDown.isRed(35, 10))
    }

    @Test
    fun itIsScaledDownButNeverUpAndLosesItsNotes() {
        val small = decode(scaledJpeg(picture("png"), 10))
        assertEquals(10 to 5, small.width to small.height)
        assertEquals(40, decode(scaledJpeg(picture("jpeg"), 1_000)).width)
        val noted = withNotes(picture("jpeg"), orientation = 1)
        assertEquals(TAKEN to OFFSET, Exif.of(noted).let { it.takenAt to it.offset })
        assertNull(Exif.of(assertNotNull(scaledJpeg(noted, 100))).takenAt)
    }

    @Test
    fun whatIsNoPictureIsNone() {
        assertNull(scaledJpeg("not a picture".toByteArray(), 100))
        assertNull(scaledJpeg(ByteArray(0), 100))
        // Cut off in the middle of its notes.
        assertEquals(1, Exif.of(withNotes(picture("jpeg"), orientation = 6).copyOf(60)).orientation)
    }

    @Test
    fun anAgentAddsAPhotoLooksAtItAndRemovesIt() =
        withAgent(training = false) { agent, server ->
            val image = Base64.getEncoder().encodeToString(withNotes(picture("jpeg"), orientation = 6))
            val added = agent.call("save_photo", """{"image": "$image", "pose": "front"}""")
            assertEquals("2026-08-01" to "front", added.text("day") to added.text("pose"))
            val id = assertNotNull(added.text("photo"))
            val photo =
                server.liora.photos.photos
                    .first()
                    .single()
            assertEquals(Instant.parse("2026-08-01T06:00:00Z"), photo.takenAt)

            agent.call("save_photo", """{"photo": "$id", "day": "2026-08-03", "pose": null}""")
            val shown = agent.call("get_photo", """{"photo": "$id"}""")
            assertEquals("2026-08-03" to null, shown.text("day") to shown.text("pose"))
            val seen = decode(Base64.getDecoder().decode(shown.text("image")))
            assertEquals(20 to 40, seen.width to seen.height)

            val gone = agent.call("delete_photo", """{"photo": "$id"}""")
            assertEquals(
                emptyList(),
                server.liora.photos.photos
                    .first(),
            )
            // Its image is still there, so it can come back.
            agent.call("undo_change", """{"change": "${gone.text("changeId")}"}""")
            assertNotNull(agent.call("get_photo", """{"photo": "$id"}""").text("image"))
            assertTrue("JPEG or PNG" in agent.refused("save_photo", """{"image": "bm90IGEgcGljdHVyZQ=="}"""))
        }

    private companion object {
        const val TAKEN = "2026:08:01 08:00:00"
        const val OFFSET = "+02:00"
    }
}
