package com.bond.loveletter

import com.bond.loveletter.util.DrawingPayloadUtils
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawingPayloadUtilsTest {

    private val image = byteArrayOf(1, 2, 3, 4, 5)

    @Test
    fun whenPhotoIsWrapped_thenItIsAPhotoAndNotViewOnce() {
        val payload = DrawingPayloadUtils.wrapPhotoPayload(image, isViewOnce = false)

        assertTrue(DrawingPayloadUtils.isPhotoPayload(payload))
        assertFalse(DrawingPayloadUtils.isViewOncePhoto(payload))
        assertArrayEquals(image, DrawingPayloadUtils.extractPhotoBytes(payload))
    }

    @Test
    fun whenViewOncePhotoIsWrapped_thenItIsRecognisedAsViewOnce() {
        val payload = DrawingPayloadUtils.wrapPhotoPayload(image, isViewOnce = true)

        assertTrue(DrawingPayloadUtils.isPhotoPayload(payload))
        assertTrue(DrawingPayloadUtils.isViewOncePhoto(payload))
        assertArrayEquals(image, DrawingPayloadUtils.extractPhotoBytes(payload))
    }

    @Test
    fun whenPayloadIsAPlainDrawing_thenItIsLeftUnchanged() {
        val pngHeader = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())

        assertFalse(DrawingPayloadUtils.isPhotoPayload(pngHeader))
        assertArrayEquals(pngHeader, DrawingPayloadUtils.extractPhotoBytes(pngHeader))
    }

    @Test
    fun whenPayloadIsShorterThanThePrefix_thenItIsNotAPhoto() {
        val truncated = "LL_PHOTO".toByteArray()

        assertFalse(DrawingPayloadUtils.isPhotoPayload(truncated))
        assertFalse(DrawingPayloadUtils.isViewOncePhoto(truncated))
    }
}
