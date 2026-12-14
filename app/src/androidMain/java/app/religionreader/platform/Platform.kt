package app.religionreader.platform

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import app.religionreader.BuildConfig
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Android side of the platform layer (see PlatformApi.kt). [init] runs first, from MainActivity. */
@SuppressLint("StaticFieldLeak")   // holds the application context only
object Platform {
    private lateinit var context: Context

    fun init(context: Context) {
        this.context = context.applicationContext
    }

    /** How the UI names the device the app runs on ("saved on this phone"). */
    const val device = "phone"
    const val isDesktop = false
    /** "an Android app", for the AI chat's system prompt. */
    const val appKind = "Android"

    val manifestUrl: String get() = BuildConfig.LIBRARY_MANIFEST_URL
    val supportedSchema: Int get() = BuildConfig.SUPPORTED_SCHEMA

    /** Where the library, lexicons and chats are kept. */
    val filesDir: File get() = context.filesDir

    /** Where a database of the app's own (translations.db) lives. */
    fun databaseFile(name: String): File = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }

    fun prefs(name: String): KeyValues = AndroidPrefs(context.getSharedPreferences(name, Context.MODE_PRIVATE))

    fun openDb(file: File, readOnly: Boolean): SqlDb = AndroidDb(
        if (readOnly) SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
        else SQLiteDatabase.openOrCreateDatabase(file, null),
    )

    /** A database bundled with the app (assets), for development. */
    fun openBundled(name: String): InputStream? = try {
        context.assets.open(name)
    } catch (e: IOException) {
        null
    }

    fun docFile(stored: String): DocFile = UriFile(context, Uri.parse(stored))

    /** Opens a link in another app (Ancient Maps); says so when the app isn't installed. */
    fun openExternal(url: String, appName: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "$appName isn't installed.", Toast.LENGTH_LONG).show()
        }
    }
}

private class AndroidPrefs(private val p: android.content.SharedPreferences) : KeyValues {
    override fun getString(key: String, default: String?): String? = p.getString(key, default)
    override fun getFloat(key: String, default: Float): Float = p.getFloat(key, default)
    override fun getLong(key: String, default: Long): Long = p.getLong(key, default)
    override fun putString(key: String, value: String) = p.edit().putString(key, value).apply()
    override fun putFloat(key: String, value: Float) = p.edit().putFloat(key, value).apply()
    override fun putLong(key: String, value: Long) = p.edit().putLong(key, value).apply()
    override fun remove(key: String) = p.edit().remove(key).apply()
}

private class AndroidDb(private val db: SQLiteDatabase) : SqlDb {
    override fun <T> query(sql: String, args: Array<String>?, map: (SqlRow) -> T): List<T> =
        db.rawQuery(sql, args).use { c ->
            val row = CursorRow(c)
            buildList { while (c.moveToNext()) add(map(row)) }
        }

    override fun exec(sql: String, args: Array<Any?>) = db.execSQL(sql, args)

    override fun <T> transaction(block: () -> T): T {
        db.beginTransaction()
        try {
            val r = block()
            db.setTransactionSuccessful()
            return r
        } finally {
            db.endTransaction()
        }
    }

    override fun close() = db.close()
}

private class CursorRow(private val c: Cursor) : SqlRow {
    override fun getLong(i: Int) = c.getLong(i)
    override fun getInt(i: Int) = c.getInt(i)
    override fun getString(i: Int): String = c.getString(i) ?: ""
    override fun isNull(i: Int) = c.isNull(i)
}

private class UriFile(private val context: Context, val uri: Uri) : DocFile {
    override val name: String
        get() = try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment ?: "the file"
        } catch (e: Exception) {
            uri.lastPathSegment ?: "the file"
        }

    override val stored: String get() = uri.toString()

    override fun readText(): String =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: throw IOException("Couldn't open the file.")

    override fun writeText(text: String) {
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Couldn't open the file for writing.")
        out.use { it.write(text.toByteArray()) }
    }

    override fun keep() {
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
    }

    override fun release() {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
    }
}

internal fun uriFile(context: Context, uri: Uri): DocFile = UriFile(context, uri)
