package dev.motty.features.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentsTest {
    @Test
    fun imagesAreToldByTheirNameOrGetAnExtensionFromTheirType() {
        assertEquals("IMG_1.JPG", Attachments.hostName("IMG_1.JPG", "image/jpeg"))
        assertEquals("1000012345.jpg", Attachments.hostName("1000012345", "image/jpeg"))
        assertEquals("shot.png", Attachments.hostName("shot", "IMAGE/PNG"))
        assertEquals("report.pdf", Attachments.hostName("report.pdf", "application/pdf"))
        assertEquals("file", Attachments.hostName(null, null))
        assertEquals("a_b.txt", Attachments.hostName("dir/with\\slash/a\nb.txt", null))
        assertTrue(Attachments.create("content://x", "Photo.WEBP", null, 5).isImage)
        assertFalse(Attachments.create("content://x", "photo.heic", "image/heic", 5).isImage)
        assertFalse(Attachments.create("content://x", "notes.txt", "text/plain", 5).isImage)
    }

    @Test
    fun controlCharactersAndPathsNeverReachTheHost() {
        val name = Attachments.hostName("../../etc/pass\nwd", null)
        assertEquals("pass_wd", name)
        assertEquals("b.txt", Attachments.hostName("C:\\a\\b.txt", null))
    }

    @Test
    fun filesOverTheLimitAreRefusedWithTheirNameAndSize() {
        assertNull(Attachments.refusal(Attachment("u", "a.bin", Attachments.MAX_FILE_BYTES, false)))
        assertNull(Attachments.refusal(Attachment("u", "a.bin", -1, false)))
        assertEquals("video.mp4 is 80 MB, more than the 50 MB limit", Attachments.refusal(Attachment("u", "video.mp4", 80L shl 20, false)))
    }

    @Test
    fun sizesAndProgressReadWell() {
        assertEquals("12 B", Attachments.formatSize(12))
        assertEquals("3 KB", Attachments.formatSize(3 * 1024 + 5))
        assertEquals("2.5 MB", Attachments.formatSize(2_621_440))
        assertEquals("Sending…", Attachments.describe(null))
        assertEquals("Uploading a.png · 45%", Attachments.describe(UploadProgress(0, 1, "a.png", 45, 100)))
        assertEquals("Uploading b.pdf (2 of 3) · 0%", Attachments.describe(UploadProgress(1, 3, "b.pdf", 0, 0)))
    }
}
