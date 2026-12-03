package com.example.obscam.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.util.Log
import androidx.camera.core.ImageProxy
import java.io.ByteArrayOutputStream

class YuvToJpegConverter {

    private val TAG = "YuvToJpegConverter"

    fun convertToJpeg(image: ImageProxy, quality: Int = 80): ByteArray? {
        val rotationDegrees = image.imageInfo.rotationDegrees

        return try {
            when (image.format) {
                ImageFormat.YUV_420_888 -> {
                    val nv21 = yuv420888ToNv21(image)
                    val yuvImage = YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
                    val outStream = ByteArrayOutputStream()
                    yuvImage.compressToJpeg(Rect(0, 0, image.width, image.height), quality, outStream)
                    var rawJpeg = outStream.toByteArray()

                    if (rotationDegrees != 0) {
                        val bitmap = BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.size)
                        if (bitmap != null) {
                            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                            val rotatedStream = ByteArrayOutputStream()
                            rotated.compress(Bitmap.CompressFormat.JPEG, quality, rotatedStream)
                            bitmap.recycle()
                            rotated.recycle()
                            rawJpeg = rotatedStream.toByteArray()
                        }
                    }
                    rawJpeg
                }
                PixelFormat.RGBA_8888, ImageFormat.FLEX_RGBA_8888 -> {
                    val bitmap = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
                    bitmap.copyPixelsFromBuffer(image.planes[0].buffer)

                    val matrix = Matrix().apply {
                        if (rotationDegrees != 0) postRotate(rotationDegrees.toFloat())
                    }
                    val finalBitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                    val outStream = ByteArrayOutputStream()
                    finalBitmap.compress(Bitmap.CompressFormat.JPEG, quality, outStream)
                    bitmap.recycle()
                    if (finalBitmap != bitmap) finalBitmap.recycle()
                    outStream.toByteArray()
                }
                else -> {
                    Log.e(TAG, "Unsupported image format: ${image.format}")
                    null
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to convert frame to JPEG: ${e.message}", e)
            null
        }
    }

    private fun yuv420888ToNv21(image: ImageProxy): ByteArray {
        val width = image.width
        val height = image.height
        val ySize = width * height
        val uvSize = width * height / 2
        val nv21 = ByteArray(ySize + uvSize)

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer

        val yRowStride = yPlane.rowStride
        var pos = 0

        if (yRowStride == width) {
            yBuffer.get(nv21, 0, ySize)
            pos = ySize
        } else {
            for (row in 0 until height) {
                yBuffer.position(row * yRowStride)
                yBuffer.get(nv21, pos, width)
                pos += width
            }
        }

        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        val chromaWidth = width / 2
        val chromaHeight = height / 2

        val uBytes = ByteArray(uBuffer.remaining())
        val vBytes = ByteArray(vBuffer.remaining())
        uBuffer.get(uBytes)
        vBuffer.get(vBytes)

        for (row in 0 until chromaHeight) {
            val uRowOffset = row * uRowStride
            val vRowOffset = row * vRowStride
            for (col in 0 until chromaWidth) {
                val uPos = uRowOffset + col * uPixelStride
                val vPos = vRowOffset + col * vPixelStride

                nv21[pos++] = if (vPos < vBytes.size) vBytes[vPos] else 0
                nv21[pos++] = if (uPos < uBytes.size) uBytes[uPos] else 0
            }
        }

        return nv21
    }
}
