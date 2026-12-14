package app.religionreader.platform

/*
 * What the shared code (app/src/main/java) needs from the system it runs on.
 * Each platform provides an object named Platform and a few composables with the same names:
 * Android in app/src/androidMain, macOS (and other desktops) in desktop/src/main.
 */

/** Small string settings, like Android's SharedPreferences. */
interface KeyValues {
    fun getString(key: String, default: String?): String?
    fun getFloat(key: String, default: Float): Float
    fun getLong(key: String, default: Long): Long
    fun putString(key: String, value: String)
    fun putFloat(key: String, value: Float)
    fun putLong(key: String, value: Long)
    fun remove(key: String)
}

/** One row of a query result; columns are counted from 0. */
interface SqlRow {
    fun getLong(i: Int): Long
    fun getInt(i: Int): Int
    fun getString(i: Int): String
    fun isNull(i: Int): Boolean
    fun getStringOrNull(i: Int): String? = if (isNull(i)) null else getString(i)
}

/** A SQLite database. */
interface SqlDb {
    fun <T> query(sql: String, args: Array<String>? = null, map: (SqlRow) -> T): List<T>
    fun exec(sql: String, args: Array<Any?> = emptyArray())
    fun <T> transaction(block: () -> T): T
    fun close()
}

/** A file the user picked (Android: a document Uri; desktop: a path). */
interface DocFile {
    /** The file's name, for showing. */
    val name: String
    /** A string that [Platform.docFile] turns back into this file after a restart. */
    val stored: String
    fun readText(): String
    fun writeText(text: String)
    /** Keep access to the file across restarts (Android needs to ask for it). */
    fun keep() {}
    /** Give up the access [keep] took. */
    fun release() {}
}
