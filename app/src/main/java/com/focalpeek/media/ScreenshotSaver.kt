package com.focalpeek.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

/**
 * Saves annotated preview screenshots to MediaStore (Pictures/FocalPeek) so
 * they show up in the regular gallery.
 */
object ScreenshotSaver {

    /**
     * Draws [infoLines] on a translucent strip at the top of [bitmap] and
     * stores the result as JPEG. Returns the stored URI, or null on failure.
     * Safe to call off the main thread.
     */
    fun save(context: Context, bitmap: Bitmap, infoLines: List<String>, fileName: String): Uri? {
        val annotated = annotate(bitmap, infoLines)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/FocalPeek")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = try {
            context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        } catch (e: Exception) {
            return null
        } ?: return null
        return try {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                annotated.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
            }
            uri
        } catch (e: Exception) {
            runCatching { context.contentResolver.delete(uri, null, null) }
            null
        } finally {
            if (annotated !== bitmap) annotated.recycle()
        }
    }

    private fun annotate(bitmap: Bitmap, lines: List<String>): Bitmap {
        if (lines.isEmpty()) return bitmap
        val fontSize = bitmap.height / 22f
        val padding = fontSize * 0.8f
        val lineGap = fontSize * 1.45f
        val stripHeight = lineGap * lines.size + padding
        val out = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(bitmap, 0f, 0f, null)
        val background = Paint().apply {
            color = Color.BLACK
            alpha = 165
        }
        canvas.drawRect(0f, 0f, out.width.toFloat(), stripHeight, background)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = fontSize
        }
        var y = padding + fontSize
        lines.forEach { line ->
            canvas.drawText(line, padding, y, text)
            y += lineGap
        }
        return out
    }
}
