package io.github.tebben.kist.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.tebben.kist.KistApplication
import io.github.tebben.kist.core.data.ThumbnailStore
import io.github.tebben.kist.screenshots.ScreenshotKistApplication
import io.github.tebben.kist.screenshots.TestAttachmentProvider
import io.github.tebben.kist.ui.components.ThumbnailCache
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.max

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = ScreenshotKistApplication::class)
class ThumbnailStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val app: KistApplication get() = ApplicationProvider.getApplicationContext()
    private lateinit var thumbsDir: File
    private lateinit var store: ThumbnailStore

    @Before
    fun setUp() {
        thumbsDir = tmp.newFolder("thumbs")
        store = ThumbnailStore(thumbsDir)
        ThumbnailCache.clear()
    }

    @Test
    fun `miss writes upright WebP within maxSidePx respecting EXIF orientation`() {
        val src = File(tmp.root, "rotated.jpg")
        writeSplitColorJpeg(
            file = src,
            width = 1600,
            height = 1200,
            leftColor = Color.RED,
            rightColor = Color.BLUE,
            orientation = ExifInterface.ORIENTATION_ROTATE_90
        )

        val thumb = store.loadOrCreate(src, 512)
        assertNotNull(thumb)
        thumb!!
        assertEquals(384, thumb.width)
        assertEquals(512, thumb.height)
        assertTrue(max(thumb.width, thumb.height) <= 512)

        // Left half of the raw 1600x1200 buffer rotates 90 degrees clockwise to the top half.
        val topPixel = thumb.getPixel(thumb.width / 2, thumb.height / 6)
        val bottomPixel = thumb.getPixel(thumb.width / 2, (thumb.height * 5) / 6)
        assertTrue("Expected red top pixel, got $topPixel", Color.red(topPixel) > 200 && Color.blue(topPixel) < 50)
        assertTrue("Expected blue bottom pixel, got $bottomPixel", Color.blue(bottomPixel) > 200 && Color.red(bottomPixel) < 50)

        val cachedFile = store.thumbFileFor(src, 512)
        assertTrue(cachedFile.isFile)
        assertTrue(cachedFile.length() > 12L)
        val header = cachedFile.inputStream().use { it.readNBytes(12) }
        assertEquals("RIFF", String(header, 0, 4))
        assertEquals("WEBP", String(header, 8, 4))

        val decodedDirect = BitmapFactory.decodeFile(cachedFile.absolutePath)
        assertNotNull(decodedDirect)
        assertEquals(384, decodedDirect.width)
        assertEquals(512, decodedDirect.height)
    }

    @Test
    fun `hit reads cached WebP without re-decoding source`() {
        val src = File(tmp.root, "cached.jpg")
        writeSolidJpeg(src, 800, 600, Color.MAGENTA)

        val first = store.loadOrCreate(src, 512)
        assertNotNull(first)
        val thumbFile = store.thumbFileFor(src, 512)
        assertTrue(thumbFile.isFile)

        // Overwrite source with non-image bytes while keeping mtime <= thumbFile.lastModified().
        val mtime = thumbFile.lastModified()
        src.writeBytes("not-a-valid-image".toByteArray())
        assertTrue(src.setLastModified(mtime))

        val second = store.loadOrCreate(src, 512)
        assertNotNull(second)
        assertEquals(512, second!!.width)
        assertEquals(384, second.height)
    }

    @Test
    fun `stale source mtime regenerates cached WebP`() {
        val src = File(tmp.root, "updated.jpg")
        writeSolidJpeg(src, 1200, 900, Color.RED)

        val first = store.loadOrCreate(src, 512)
        assertNotNull(first)
        assertEquals(512, first!!.width)
        assertEquals(384, first.height)

        val thumbFile = store.thumbFileFor(src, 512)
        val oldThumbMtime = thumbFile.lastModified()

        writeSolidJpeg(src, 900, 1200, Color.GREEN)
        assertTrue(src.setLastModified(oldThumbMtime + 5_000L))

        val regenerated = store.loadOrCreate(src, 512)
        assertNotNull(regenerated)
        assertEquals(384, regenerated!!.width)
        assertEquals(512, regenerated.height)
        val pixel = regenerated.getPixel(regenerated.width / 2, regenerated.height / 2)
        assertTrue("Expected green regenerated pixel, got $pixel", Color.green(pixel) > 200 && Color.red(pixel) < 50)

        val diskBitmap = BitmapFactory.decodeFile(thumbFile.absolutePath)
        assertEquals(384, diskBitmap.width)
        assertEquals(512, diskBitmap.height)
    }

    @Test
    fun `deleteFor removes matching source thumbs without touching sibling prefixes`() {
        val target = File(tmp.root, "photo")
        val target512 = store.thumbFileFor(target, 512).apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val target256 = store.thumbFileFor(target, 256).apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val siblingPrefix = File(thumbsDir, "photo_2_512.webp").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val unrelated = File(thumbsDir, "other.jpg_512.webp").apply { writeBytes(byteArrayOf(7, 8, 9)) }

        store.deleteFor(target)

        assertFalse(target512.exists())
        assertFalse(target256.exists())
        assertTrue(siblingPrefix.exists())
        assertTrue(unrelated.exists())
    }

    @Test
    fun `clear deletes all cached thumbnails`() {
        File(thumbsDir, "a_512.webp").writeBytes(byteArrayOf(1))
        File(thumbsDir, "b_512.webp").writeBytes(byteArrayOf(2))

        store.clear()

        assertTrue(thumbsDir.listFiles()?.isEmpty() ?: true)
    }

    @Test
    fun `missing or corrupt source returns null without leaving temp or webp files`() {
        val missing = File(tmp.root, "missing.jpg")
        assertNull(store.loadOrCreate(missing, 512))
        assertFalse(store.thumbFileFor(missing, 512).exists())

        val corrupt = File(tmp.root, "corrupt.jpg").apply { writeBytes(byteArrayOf(0x00, 0x01, 0x02)) }
        assertNull(store.loadOrCreate(corrupt, 512))
        assertFalse(store.thumbFileFor(corrupt, 512).exists())
        assertTrue(thumbsDir.listFiles()?.isEmpty() ?: true)
    }

    @Test
    fun `mediaFileFor skips exists check and deleteMemory removes disk thumb and RAM cache`() = runBlocking {
        val missingRel = "media/does_not_exist.jpg"
        assertNotNull(app.container.mediaManager.mediaFileFor(missingRel))
        assertNull(app.container.mediaManager.resolveMediaFile(missingRel))
        assertNull(app.container.mediaManager.mediaFileFor("   "))

        val srcPng = File(app.cacheDir, "IMG_TEST_DELETE.png")
        writeSolidPng(srcPng, 640, 480, Color.CYAN)
        Robolectric.setupContentProvider(TestAttachmentProvider::class.java, TestAttachmentProvider.AUTHORITY)
        val uri = Uri.parse("content://${TestAttachmentProvider.AUTHORITY}/${srcPng.name}")

        val record = app.container.repository.captureQuickMemory(
            rawText = "Delete cleanup test",
            mediaUri = uri,
            scheduleAsyncEnrichment = false
        )!!
        val mediaFile = app.container.resolveMediaFile(record.raw.mediaRelPath)!!
        val cacheKey = ThumbnailCache.keyFor(mediaFile, ThumbnailCache.THUMB_MAX_SIDE_PX)
        val loaded = ThumbnailCache.load(mediaFile, ThumbnailCache.THUMB_MAX_SIDE_PX, cacheKey)
        assertNotNull(loaded)
        val thumbFile = app.container.thumbnailStore.thumbFileFor(mediaFile, ThumbnailCache.THUMB_MAX_SIDE_PX)
        assertTrue(thumbFile.isFile)
        assertNotNull(ThumbnailCache.get(cacheKey))

        assertTrue(app.container.repository.deleteMemory(record.raw.id))
        assertFalse(mediaFile.exists())
        assertFalse(thumbFile.exists())
        assertNull(ThumbnailCache.get(cacheKey))
    }

    private fun writeSolidJpeg(file: File, width: Int, height: Int, color: Int) {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bmp.recycle()
    }

    private fun writeSolidPng(file: File, width: Int, height: Int, color: Int) {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }

    private fun writeSplitColorJpeg(
        file: File,
        width: Int,
        height: Int,
        leftColor: Int,
        rightColor: Int,
        orientation: Int
    ) {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawRect(0f, 0f, width / 2f, height.toFloat(), Paint().apply { color = leftColor })
        canvas.drawRect(width / 2f, 0f, width.toFloat(), height.toFloat(), Paint().apply { color = rightColor })
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bmp.recycle()
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            saveAttributes()
        }
    }
}
