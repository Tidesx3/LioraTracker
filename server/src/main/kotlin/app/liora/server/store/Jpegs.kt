package app.liora.server.store

import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageReader
import javax.imageio.ImageWriteParam
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The JPEG or PNG in [bytes] as an upright JPEG of at most [longEdge] pixels on its long side, without the camera's
 * notes; null when it can't be read as an image.
 */
internal fun scaledJpeg(
    bytes: ByteArray,
    longEdge: Int,
): ByteArray? =
    try {
        decoded(bytes, longEdge)?.upright(Exif.of(bytes).orientation, longEdge)?.toJpeg()
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        // How ImageIO puts some damage.
        null
    }

/** The image, read with only as many pixels as [longEdge] needs, so a huge one doesn't take the server's memory. */
private fun decoded(
    bytes: ByteArray,
    longEdge: Int,
): BufferedImage? =
    ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { input ->
        val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: return null
        try {
            reader.input = input
            reader.read(0, reader.sparingly(longEdge))
        } finally {
            reader.dispose()
        }
    }

private fun ImageReader.sparingly(longEdge: Int) =
    defaultReadParam.apply {
        val every = max(1, max(getWidth(0), getHeight(0)) / (longEdge * OVERSAMPLED))
        setSourceSubsampling(every, every, 0, 0)
    }

/** The image turned the way EXIF's [orientation] says it should be seen, and scaled down to [longEdge]. */
private fun BufferedImage.upright(
    orientation: Int,
    longEdge: Int,
): BufferedImage {
    val scale = minOf(1.0, longEdge.toDouble() / max(width, height))
    val (w, h) = (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
    val turned = orientation >= FIRST_TURNED
    val target = BufferedImage(if (turned) h else w, if (turned) w else h, BufferedImage.TYPE_INT_RGB)
    val graphics = target.createGraphics()
    graphics.color = Color.WHITE
    graphics.fillRect(0, 0, target.width, target.height)
    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    graphics.transform(turn(orientation, w.toDouble(), h.toDouble()))
    graphics.drawImage(halvedTowards(w, h), 0, 0, w, h, null)
    graphics.dispose()
    return target
}

/** Halves the image as long as it's more than twice as big as needed: one big step down would drop pixels. */
private fun BufferedImage.halvedTowards(
    width: Int,
    height: Int,
): BufferedImage {
    var image = this
    while (image.width > width * 2 && image.height > height * 2) {
        val half = BufferedImage(image.width / 2, image.height / 2, BufferedImage.TYPE_INT_ARGB)
        val graphics = half.createGraphics()
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        graphics.drawImage(image, 0, 0, half.width, half.height, null)
        graphics.dispose()
        image = half
    }
    return image
}

/** What moves each point of a [w] by [h] image to where it's seen, for each of EXIF's eight orientations. */
@Suppress("MagicNumber") // EXIF's own numbers
private fun turn(
    orientation: Int,
    w: Double,
    h: Double,
): AffineTransform =
    when (orientation) {
        2 -> AffineTransform(-1.0, 0.0, 0.0, 1.0, w, 0.0)
        3 -> AffineTransform(-1.0, 0.0, 0.0, -1.0, w, h)
        4 -> AffineTransform(1.0, 0.0, 0.0, -1.0, 0.0, h)
        5 -> AffineTransform(0.0, 1.0, 1.0, 0.0, 0.0, 0.0)
        6 -> AffineTransform(0.0, 1.0, -1.0, 0.0, h, 0.0)
        7 -> AffineTransform(0.0, -1.0, -1.0, 0.0, h, w)
        8 -> AffineTransform(0.0, -1.0, 1.0, 0.0, 0.0, w)
        else -> AffineTransform()
    }

private fun BufferedImage.toJpeg(): ByteArray {
    val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
    val bytes = ByteArrayOutputStream()
    try {
        ImageIO.createImageOutputStream(bytes).use { output ->
            writer.output = output
            val param = writer.defaultWriteParam
            param.compressionMode = ImageWriteParam.MODE_EXPLICIT
            param.compressionQuality = JPEG_QUALITY
            writer.write(null, IIOImage(this, null, null), param)
        }
    } finally {
        writer.dispose()
    }
    return bytes.toByteArray()
}

/** What Liora needs of the notes a camera leaves in a JPEG: which way is up, and when it was. */
internal class Exif(
    val orientation: Int = UPRIGHT,
    /** `2026:08:01 08:00:00`, as the camera's clock showed it. */
    val takenAt: String? = null,
    /** `+02:00`, when it recorded that. */
    val offset: String? = null,
) {
    companion object {
        private const val UPRIGHT = 1

        /** The notes in [jpeg]; none when there are none to read. */
        fun of(jpeg: ByteArray): Exif =
            try {
                tiff(jpeg)?.let(::read)
            } catch (_: BufferUnderflowException) {
                null
            } catch (_: IndexOutOfBoundsException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } ?: Exif()

        /** The block the notes are in: laid out like a TIFF file, in a segment before the image itself. */
        private fun tiff(jpeg: ByteArray): ByteBuffer? {
            val buffer = ByteBuffer.wrap(jpeg)
            if (buffer.short != START_OF_IMAGE) return null
            while (true) {
                val marker = buffer.short
                val length = buffer.short.toInt() and SHORT
                val at = buffer.position()
                if (marker == APP1 && String(jpeg, at, HEADER.length, Charsets.ISO_8859_1) == HEADER) {
                    return ByteBuffer.wrap(jpeg, at + HEADER.length, length - 2 - HEADER.length).slice()
                }
                if (marker == START_OF_SCAN) return null
                buffer.position(at + length - 2)
            }
        }

        private fun read(tiff: ByteBuffer): Exif {
            tiff.order(if (tiff.short == LITTLE_ENDIAN) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
            val main = entries(tiff, tiff.getInt(FIRST_DIRECTORY))
            val camera = main[CAMERA_DIRECTORY]?.let { entries(tiff, tiff.getInt(it + VALUE)) }.orEmpty()
            return Exif(
                orientation = main[ORIENTATION]?.let { tiff.getShort(it + VALUE).toInt() } ?: UPRIGHT,
                takenAt = camera[DATE_TIME_ORIGINAL]?.let { text(tiff, it) },
                offset = camera[OFFSET_TIME_ORIGINAL]?.let { text(tiff, it) },
            )
        }

        /** Where each note in the directory at [at] is, by its tag. */
        private fun entries(
            tiff: ByteBuffer,
            at: Int,
        ): Map<Int, Int> =
            (0..<(tiff.getShort(at).toInt() and SHORT)).associate { index ->
                val entry = at + 2 + index * ENTRY
                (tiff.getShort(entry).toInt() and SHORT) to entry
            }

        private fun text(
            tiff: ByteBuffer,
            entry: Int,
        ): String {
            val length = tiff.getInt(entry + LENGTH)
            require(length in 1..LONGEST_TEXT)
            // Up to four bytes sit in the entry itself; longer ones are elsewhere.
            val at = if (length <= Int.SIZE_BYTES) entry + VALUE else tiff.getInt(entry + VALUE)
            return String(ByteArray(length) { tiff.get(at + it) }, Charsets.US_ASCII).trimEnd(Char(0), ' ')
        }

        private const val START_OF_IMAGE = 0xFFD8.toShort()
        private const val START_OF_SCAN = 0xFFDA.toShort()
        private const val APP1 = 0xFFE1.toShort()
        private val HEADER = "Exif" + Char(0) + Char(0)
        private const val LITTLE_ENDIAN: Short = 0x4949
        private const val SHORT = 0xFFFF
        private const val FIRST_DIRECTORY = 4
        private const val ENTRY = 12
        private const val LENGTH = 4
        private const val VALUE = 8
        private const val LONGEST_TEXT = 64
        private const val ORIENTATION = 0x0112
        private const val CAMERA_DIRECTORY = 0x8769
        private const val DATE_TIME_ORIGINAL = 0x9003
        private const val OFFSET_TIME_ORIGINAL = 0x9011
    }
}

/** How many times more pixels than needed are read, so scaling still has something to smooth. */
private const val OVERSAMPLED = 2

/** From this orientation on, the image is on its side. */
private const val FIRST_TURNED = 5
private const val JPEG_QUALITY = 0.88f
