package app.religionreader.platform

import java.awt.Desktop
import java.io.File
import java.io.InputStream
import java.net.URI
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.util.Properties
import javax.swing.JOptionPane

/** Desktop (macOS) side of the platform layer (see PlatformApi.kt in app/src/main/java). */
object Platform {
    /** How the UI names the device the app runs on ("saved on this Mac"). */
    val device: String = if (isMac) "Mac" else "computer"
    const val isDesktop = true
    /** "a macOS app", for the AI chat's system prompt. */
    val appKind: String = if (isMac) "macOS" else "desktop"

    val manifestUrl: String get() = BuildInfo.LIBRARY_MANIFEST_URL
    val supportedSchema: Int get() = BuildInfo.SUPPORTED_SCHEMA
    val version: String get() = BuildInfo.VERSION

    /**
     * Where the library, lexicons, chats, translations and settings are kept:
     * ~/Library/Application Support/World Religion Reader on a Mac.
     */
    val filesDir: File by lazy {
        val home = System.getProperty("user.home")
        val dir = when {
            isMac -> File(home, "Library/Application Support/World Religion Reader")
            System.getenv("APPDATA") != null -> File(System.getenv("APPDATA"), "World Religion Reader")
            else -> File(System.getenv("XDG_DATA_HOME") ?: "$home/.local/share", "world-religion-reader")
        }
        dir.mkdirs()
        dir
    }

    fun databaseFile(name: String): File = File(filesDir, name)

    private val prefsCache = HashMap<String, KeyValues>()

    @Synchronized
    fun prefs(name: String): KeyValues = prefsCache.getOrPut(name) { FilePrefs(File(filesDir, "settings-$name.properties")) }

    fun openDb(file: File, readOnly: Boolean): SqlDb {
        val props = Properties()
        if (readOnly) props["open_mode"] = "1"   // SQLITE_OPEN_READONLY
        return JdbcDb(DriverManager.getConnection("jdbc:sqlite:${file.path}", props))
    }

    /** A database bundled with the app, for development: none on desktop. */
    fun openBundled(name: String): InputStream? = null

    fun docFile(stored: String): DocFile = PathFile(File(stored))

    /** Opens a link in another app or the browser; says so when nothing on the Mac opens it. */
    fun openExternal(url: String, appName: String) {
        val ok = runCatching {
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) error("unsupported")
            Desktop.getDesktop().browse(URI(url))
        }.isSuccess
        if (!ok) JOptionPane.showMessageDialog(null, "$appName isn't installed on this $device.", "World Religion Reader", JOptionPane.INFORMATION_MESSAGE)
    }
}

internal val isMac: Boolean = System.getProperty("os.name").orEmpty().lowercase().startsWith("mac")

/** Settings in a .properties file, written on every change (they change rarely). */
private class FilePrefs(private val file: File) : KeyValues {
    private val props = Properties().apply {
        if (file.exists()) file.reader(Charsets.UTF_8).use { load(it) }
    }

    @Synchronized
    private fun save() {
        val tmp = File(file.path + ".tmp")
        tmp.writer(Charsets.UTF_8).use { props.store(it, null) }
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    @Synchronized override fun getString(key: String, default: String?): String? = props.getProperty(key) ?: default
    @Synchronized override fun getFloat(key: String, default: Float): Float = props.getProperty(key)?.toFloatOrNull() ?: default
    @Synchronized override fun getLong(key: String, default: Long): Long = props.getProperty(key)?.toLongOrNull() ?: default
    @Synchronized override fun putString(key: String, value: String) { props.setProperty(key, value); save() }
    @Synchronized override fun putFloat(key: String, value: Float) { props.setProperty(key, value.toString()); save() }
    @Synchronized override fun putLong(key: String, value: Long) { props.setProperty(key, value.toString()); save() }
    @Synchronized override fun remove(key: String) { props.remove(key); save() }
}

/** SQLite through the xerial JDBC driver. One connection, used by one thread at a time. */
private class JdbcDb(private val conn: Connection) : SqlDb {
    private val lock = Any()

    private fun PreparedStatement.bind(args: Array<out Any?>) {
        args.forEachIndexed { i, a ->
            when (a) {
                null -> setNull(i + 1, java.sql.Types.NULL)
                is Long -> setLong(i + 1, a)
                is Int -> setInt(i + 1, a)
                is Double -> setDouble(i + 1, a)
                is Float -> setDouble(i + 1, a.toDouble())
                is ByteArray -> setBytes(i + 1, a)
                else -> setString(i + 1, a.toString())
            }
        }
    }

    override fun <T> query(sql: String, args: Array<String>?, map: (SqlRow) -> T): List<T> = synchronized(lock) {
        conn.prepareStatement(sql).use { st ->
            st.bind(args ?: emptyArray())
            st.executeQuery().use { rs ->
                val row = ResultRow(rs)
                buildList { while (rs.next()) add(map(row)) }
            }
        }
    }

    override fun exec(sql: String, args: Array<Any?>) = synchronized(lock) {
        conn.prepareStatement(sql).use { st ->
            st.bind(args)
            st.execute()
        }
        Unit
    }

    override fun <T> transaction(block: () -> T): T = synchronized(lock) {
        conn.autoCommit = false
        try {
            val r = block()
            conn.commit()
            r
        } catch (e: Throwable) {
            conn.rollback()
            throw e
        } finally {
            conn.autoCommit = true
        }
    }

    override fun close() = synchronized(lock) { conn.close() }
}

/** Columns are counted from 0 here, from 1 in JDBC. */
private class ResultRow(private val rs: ResultSet) : SqlRow {
    override fun getLong(i: Int): Long = rs.getLong(i + 1)
    override fun getInt(i: Int): Int = rs.getInt(i + 1)
    override fun getString(i: Int): String = rs.getString(i + 1) ?: ""
    override fun isNull(i: Int): Boolean {
        rs.getObject(i + 1)
        return rs.wasNull()
    }
}

private class PathFile(private val file: File) : DocFile {
    override val name: String get() = file.name
    override val stored: String get() = file.absolutePath
    override fun readText(): String = file.readText(Charsets.UTF_8)
    override fun writeText(text: String) = file.writeText(text, Charsets.UTF_8)
}

internal fun pathFile(file: File): DocFile = PathFile(file)
