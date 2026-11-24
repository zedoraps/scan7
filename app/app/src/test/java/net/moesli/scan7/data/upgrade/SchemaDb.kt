package net.moesli.scan7.data.upgrade

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * An exported Room schema (app/schemas/…/<version>.json): makes a database file exactly as that app
 * version created it (tables, indices, identity hash, `user_version`), for the upgrade tests.
 */
internal class Schema private constructor(root: JsonObject) {
    private val db = root.getValue("database").jsonObject
    private val entities = db.getValue("entities").jsonArray.map { it.jsonObject }

    val version: Int = db.getValue("version").jsonPrimitive.int
    val identityHash: String = db.getValue("identityHash").jsonPrimitive.content

    /** Table → its columns. */
    val tables: Map<String, List<String>> = entities.associate { e ->
        e.getValue("tableName").jsonPrimitive.content to
            e.getValue("fields").jsonArray.map { it.jsonObject.getValue("columnName").jsonPrimitive.content }
    }

    /** Creates [file] with this schema, empty and with foreign keys on; the caller closes the database. */
    fun create(file: File): SQLiteDatabase {
        file.parentFile?.mkdirs()
        SQLiteDatabase.deleteDatabase(file)
        val sql = SQLiteDatabase.openOrCreateDatabase(file, null)
        sql.setForeignKeyConstraintsEnabled(true)
        for (e in entities) {
            val table = e.getValue("tableName").jsonPrimitive.content
            fun run(createSql: String) = sql.execSQL(createSql.replace(TABLE_NAME, table))
            run(e.getValue("createSql").jsonPrimitive.content)
            e["indices"]?.jsonArray.orEmpty().forEach { run(it.jsonObject.getValue("createSql").jsonPrimitive.content) }
        }
        db.getValue("setupQueries").jsonArray.forEach { sql.execSQL(it.jsonPrimitive.content) }
        sql.version = version
        return sql
    }

    companion object {
        /** Room's placeholder in the exported SQL. */
        private const val TABLE_NAME = "\${TABLE_NAME}"

        // Gradle runs JVM tests in the module directory (app/app).
        private val dir = File("schemas/net.moesli.scan7.data.Scan7Database")

        val versions: List<Int> = dir.listFiles().orEmpty().mapNotNull { it.nameWithoutExtension.toIntOrNull() }.sorted()

        fun of(version: Int) = Schema(Json.parseToJsonElement(File(dir, "$version.json").readText()).jsonObject)
    }
}

/** Every row of [table] as column → value, ordered by all [columns] (text, numbers and nulls only). */
internal fun SQLiteDatabase.dump(table: String, columns: List<String>): List<Map<String, Any?>> {
    val cols = columns.joinToString { "`$it`" }
    return rawQuery("SELECT $cols FROM `$table` ORDER BY $cols", null).use { c ->
        List(c.count) {
            c.moveToNext()
            columns.withIndex().associate { (i, name) -> name to c.value(i) }
        }
    }
}

private fun Cursor.value(i: Int): Any? = when (getType(i)) {
    Cursor.FIELD_TYPE_NULL -> null
    Cursor.FIELD_TYPE_INTEGER -> getLong(i)
    Cursor.FIELD_TYPE_FLOAT -> getDouble(i)
    else -> getString(i)
}

/** A read-only look into the database [file] (closed again). */
internal fun <T> readDb(file: File, block: (SQLiteDatabase) -> T): T =
    SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use(block)
