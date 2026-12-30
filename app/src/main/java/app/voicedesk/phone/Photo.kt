// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.ByteArrayOutputStream

/** Foto für einen Vorgang: gedreht wie aufgenommen, ohne Standort und so klein, dass es auch unterwegs schnell hochgeht. */
object Photo {
    private const val SIDE = 2000
    private const val LIMIT = 900_000                  // der Server nimmt je Anfrage höchstens 1 MB an

    fun jpeg(context: Context, from: Uri): ByteArray {
        var image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, from)) { d, info, _ ->
            val k = SIDE.toFloat() / maxOf(info.size.width, info.size.height)
            if (k < 1) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        while (true) {
            for (quality in listOf(85, 70, 55)) {
                val out = ByteArrayOutputStream()
                image.compress(Bitmap.CompressFormat.JPEG, quality, out)
                if (out.size() <= LIMIT) return out.toByteArray()
            }
            image = Bitmap.createScaledBitmap(image, image.width * 2 / 3, image.height * 2 / 3, true)
        }
    }
}
