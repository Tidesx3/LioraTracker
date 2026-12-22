package app.liora.server.http

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlin.test.Test
import kotlin.test.assertEquals

/** The QR code as it's drawn reads back as what went in. */
class QrCodeTest {
    @Test
    fun aScannerReadsWhatWasDrawn() {
        for (text in listOf("http://192.168.1.10:5467/pair#ABCD-EFGH", "https://liora.example.ts.net/pair#2345-6789")) {
            assertEquals(text, scan(QrCode.of(text)))
        }
    }

    /** Draws the path the way a browser does, on white with a margin, and reads it. */
    private fun scan(code: QrCode): String {
        val side = (code.size + 2 * MARGIN) * SCALE
        val pixels = IntArray(side * side) { WHITE }
        for (run in RUN.findAll(code.path)) {
            val (x, y, width) = run.destructured.toList().map(String::toInt)
            for (row in (y + MARGIN) * SCALE until (y + MARGIN + 1) * SCALE) {
                for (column in (x + MARGIN) * SCALE until (x + MARGIN + width) * SCALE) pixels[row * side + column] = 0
            }
        }
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))).text
    }

    private companion object {
        const val MARGIN = 4
        const val SCALE = 4
        const val WHITE = 0xFFFFFF
        val RUN = Regex("""M(\d+) (\d+)h(\d+)v1h-\d+z""")
    }
}
