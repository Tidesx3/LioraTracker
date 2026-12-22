package app.liora.server.http

import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/** A QR code to draw: how many squares it has a side, and an SVG path of the dark ones. */
internal class QrCode(
    val size: Int,
    val path: String,
) {
    companion object {
        fun of(text: String): QrCode {
            val hints = mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")
            val matrix = Encoder.encode(text, ErrorCorrectionLevel.M, hints).matrix
            val path =
                buildString {
                    for (y in 0 until matrix.height) {
                        var x = 0
                        while (x < matrix.width) {
                            // A run at a time, so no hairlines show between the squares.
                            val start = x
                            while (x < matrix.width && matrix.get(x, y) == DARK) x++
                            if (x > start) append("M$start ${y}h${x - start}v1h-${x - start}z") else x++
                        }
                    }
                }
            return QrCode(matrix.width, path)
        }

        private const val DARK: Byte = 1
    }
}
