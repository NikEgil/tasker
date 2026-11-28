package com.negil.tasker.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File

/**
 * Единственная схема Tasker v5.
 *
 * SQL берётся из общего файла shared/schema_v5.sql, который также
 * используется Python-версией. Android не добавляет собственных таблиц.
 */
class TaskerDatabase(private val context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, SCHEMA_VERSION) {

    val databaseFile: File
        get() = context.getDatabasePath(DB_NAME)

    val filesDir: File
        get() = File(context.filesDir, FILES_DIR).apply { mkdirs() }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        ensureSchema(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        ensureSchema(db)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        // Мягкие миграции должны применяться и к базе, у которой user_version
        // уже равен 5, но появилось новое поле (например, archived).
        ensureSchema(db)
    }

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        throw IllegalStateException(
            "База создана более новой версией Tasker: $oldVersion > $newVersion"
        )
    }

    private fun ensureSchema(db: SQLiteDatabase) {
        val script = context.assets.open(SCHEMA_ASSET).bufferedReader().use { it.readText() }
        val statements = script.lineSequence()
            .filterNot { it.trim().startsWith("--") }
            .joinToString("\n")
            .split(';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        // Сначала таблицы. Индексы по новым колонкам создаём только после
        // мягкой миграции, иначе старая база падает на "no such column".
        statements.filter { it.contains("CREATE TABLE") }.forEach { db.execSQL(it) }

        addColumnIfMissing(db, "projects", "archived", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "tasks", "scheduled_date", "TEXT")
        addColumnIfMissing(db, "tasks", "scheduled_end_date", "TEXT")
        addColumnIfMissing(db, "tasks", "calendar_order", "INTEGER")

        statements.filter { it.contains("CREATE INDEX") }.forEach { db.execSQL(it) }
        db.execSQL(
            "INSERT INTO meta(key, value) VALUES ('schema_version', '$SCHEMA_VERSION') " +
                "ON CONFLICT(key) DO UPDATE SET value = excluded.value"
        )
        db.execSQL("PRAGMA user_version = $SCHEMA_VERSION")
    }

    private fun addColumnIfMissing(
        db: SQLiteDatabase,
        table: String,
        column: String,
        type: String,
    ) {
        val exists = db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            var found = false
            while (cursor.moveToNext()) {
                if (nameIndex >= 0 && cursor.getString(nameIndex) == column) {
                    found = true
                    break
                }
            }
            found
        }
        if (!exists) {
            db.execSQL("ALTER TABLE $table ADD COLUMN $column $type")
        }
    }

    companion object {
        const val DB_NAME = "tasker.db"
        const val FILES_DIR = "tasker_files"
        const val SCHEMA_VERSION = 5
        const val SCHEMA_ASSET = "schema_v5.sql"
    }
}
