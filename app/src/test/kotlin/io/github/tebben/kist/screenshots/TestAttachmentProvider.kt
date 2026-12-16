package io.github.tebben.kist.screenshots

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File

/** Serves files from the test's cache dir like a gallery provider would (type, display name, bytes). */
class TestAttachmentProvider : ContentProvider() {
    private fun fileFor(uri: Uri) = File(context!!.cacheDir, uri.lastPathSegment!!)

    override fun onCreate() = true
    override fun getType(uri: Uri) = if (uri.lastPathSegment!!.endsWith(".png")) "image/png" else "application/pdf"
    override fun query(uri: Uri, projection: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor =
        MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
            addRow(arrayOf<Any>(uri.lastPathSegment!!, fileFor(uri).length()))
        }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.MODE_READ_ONLY)

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        const val AUTHORITY = "io.github.tebben.kist.test.attachments"
    }
}
