package dev.mainstein.openshift.convert

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object Images {
    /** Decodes any supported image, honours EXIF rotation, and caps the size to avoid running out of memory. */
    fun decode(file: File, maxPixels: Long = 50_000_000): Bitmap {
        val bmp = if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { dec, info, _ ->
                dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val px = info.size.width.toLong() * info.size.height
                if (px > maxPixels) {
                    val s = Math.sqrt(maxPixels.toDouble() / px)
                    dec.setTargetSize((info.size.width * s).toInt(), (info.size.height * s).toInt())
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (bounds.outWidth.toLong() * bounds.outHeight / (sample * sample) > maxPixels) sample *= 2
            val b = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: throw ConvertException("This image could not be read")
            rotate(b, file)
        }
        return bmp
    }

    private fun rotate(b: Bitmap, file: File): Bitmap {
        val deg = runCatching {
            when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (deg == 0f) return b
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg) }, true)
    }

    /** White background for formats without transparency. */
    fun flatten(b: Bitmap): Bitmap {
        if (!b.hasAlpha()) return b
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        Canvas(out).apply { drawColor(Color.WHITE); drawBitmap(b, 0f, 0f, null) }
        return out
    }

    fun convert(input: File, target: String, out: File) {
        val bmp = decode(input)
        try {
            save(bmp, target, out)
        } finally {
            bmp.recycle()
        }
    }

    fun save(bmp: Bitmap, target: String, out: File) {
        when (target) {
            "jpg" -> FileOutputStream(out).use { flatten(bmp).compress(Bitmap.CompressFormat.JPEG, 92, it) }
            "png" -> FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            "webp" -> FileOutputStream(out).use {
                @Suppress("DEPRECATION")
                val fmt = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
                bmp.compress(fmt, 90, it)
            }
            "bmp" -> writeBmp(flatten(bmp), out)
            "ico" -> writeIco(bmp, out)
            "pdf" -> toPdf(listOf(bmp), out)
            else -> throw ConvertException("Unsupported target $target")
        }
    }

    /** One page per bitmap, page size = image size at 150 dpi (in points). */
    fun toPdf(bitmaps: List<Bitmap>, out: File) {
        val doc = PdfDocument()
        try {
            bitmaps.forEachIndexed { i, b ->
                val w = (b.width * 72f / 150f).toInt().coerceAtLeast(1)
                val h = (b.height * 72f / 150f).toInt().coerceAtLeast(1)
                val page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, i + 1).create())
                page.canvas.drawColor(Color.WHITE)
                page.canvas.drawBitmap(b, null, android.graphics.Rect(0, 0, w, h), null)
                doc.finishPage(page)
            }
            FileOutputStream(out).use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
    }

    private fun writeBmp(b: Bitmap, out: File) {
        val w = b.width
        val h = b.height
        val row = (w * 3 + 3) and 3.inv()
        val size = 54 + row * h
        val buf = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('B'.code.toByte()).put('M'.code.toByte()).putInt(size).putInt(0).putInt(54)
        buf.putInt(40).putInt(w).putInt(h).putShort(1).putShort(24).putInt(0).putInt(row * h)
            .putInt(2835).putInt(2835).putInt(0).putInt(0)
        val px = IntArray(w)
        val pad = ByteArray(row - w * 3)
        for (y in h - 1 downTo 0) {
            b.getPixels(px, 0, w, 0, y, w, 1)
            for (c in px) buf.put((c and 0xff).toByte()).put((c shr 8 and 0xff).toByte()).put((c shr 16 and 0xff).toByte())
            buf.put(pad)
        }
        out.writeBytes(buf.array())
    }

    /** ICO with PNG images at common sizes. */
    private fun writeIco(src: Bitmap, out: File) {
        val sizes = listOf(16, 32, 48, 64, 128, 256).filter { it <= maxOf(src.width, src.height) }.ifEmpty { listOf(32) }
        val pngs = sizes.map { s ->
            val scaled = Bitmap.createScaledBitmap(src, s, s, true)
            ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        }
        DataOutputStream(FileOutputStream(out)).use { o ->
            fun le16(v: Int) { o.write(v and 0xff); o.write(v shr 8 and 0xff) }
            fun le32(v: Int) { le16(v and 0xffff); le16(v ushr 16) }
            le16(0); le16(1); le16(sizes.size)
            var offset = 6 + 16 * sizes.size
            sizes.forEachIndexed { i, s ->
                o.write(if (s >= 256) 0 else s); o.write(if (s >= 256) 0 else s); o.write(0); o.write(0)
                le16(1); le16(32); le32(pngs[i].size); le32(offset)
                offset += pngs[i].size
            }
            pngs.forEach { o.write(it) }
        }
    }
}
