package com.example.blueserver

import android.database.sqlite.SQLiteDatabase
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

data class SqliteQueryResult(
  val success: Boolean,
  val columns: List<String> = emptyList(),
  val rows: List<List<String>> = emptyList(),
  val message: String = "",
  val error: String? = null,
) {
  fun toJsonString(): String {
    val obj = JSONObject()
    obj.put("success", success)
    obj.put("columns", JSONArray(columns))
    val arr = JSONArray()
    rows.forEach { row ->
      val rowObj = JSONObject()
      columns.forEachIndexed { idx, col -> rowObj.put(col, row.getOrNull(idx) ?: "") }
      arr.put(rowObj)
    }
    obj.put("rows", arr)
    obj.put("message", message)
    if (!error.isNullOrBlank()) obj.put("error", error)
    return obj.toString(2)
  }

  fun toPrettyText(): String {
    if (!success) return "ERROR SQLite: ${error ?: message}"
    if (columns.isEmpty()) return message.ifBlank { "Consulta SQL ejecutada correctamente." }
    val sb = StringBuilder()
    sb.appendLine(columns.joinToString(" | "))
    sb.appendLine(columns.joinToString("-+-") { "-".repeat(it.length.coerceAtLeast(3)) })
    rows.take(100).forEach { row -> sb.appendLine(row.joinToString(" | ")) }
    if (rows.size > 100) sb.appendLine("… (${rows.size - 100} filas adicionales)")
    return sb.toString().trimEnd()
  }
}

class ProjectSqliteManager {

  fun getDbFile(projectDir: File): File = File(projectDir, "data.db")

  fun listTables(projectDir: File): List<String> {
    val res =
      executeSql(
        projectDir,
        "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name;",
      )
    if (!res.success) return emptyList()
    return res.rows.mapNotNull { it.firstOrNull() }
  }

  fun executeSql(projectDir: File, rawSql: String): SqliteQueryResult {
    val dbFile = getDbFile(projectDir)
    dbFile.parentFile?.mkdirs()
    val statements = splitSqlStatements(rawSql)
    if (statements.isEmpty()) {
      return SqliteQueryResult(success = false, error = "Consulta SQL vacía.")
    }

    return try {
      SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
        var lastResult = SqliteQueryResult(success = true, message = "OK")
        var executedCount = 0
        for (stmt in statements) {
          val trimmed = stmt.trim()
          if (trimmed.isEmpty()) continue
          executedCount++
          val upper = trimmed.uppercase()
          val returnsCursor =
            upper.startsWith("SELECT") ||
              upper.startsWith("PRAGMA") ||
              upper.startsWith("EXPLAIN") ||
              upper.startsWith("WITH")
          if (returnsCursor) {
            db.rawQuery(trimmed, null).use { cursor ->
              val cols = cursor.columnNames.toList()
              val outRows = ArrayList<List<String>>()
              while (cursor.moveToNext() && outRows.size < 500) {
                val row =
                  (0 until cols.size).map { idx ->
                    when (cursor.getType(idx)) {
                      android.database.Cursor.FIELD_TYPE_NULL -> "NULL"
                      android.database.Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(idx).toString()
                      android.database.Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(idx).toString()
                      android.database.Cursor.FIELD_TYPE_BLOB ->
                        "<blob ${cursor.getBlob(idx)?.size ?: 0}B>"
                      else -> cursor.getString(idx) ?: ""
                    }
                  }
                outRows.add(row)
              }
              lastResult =
                SqliteQueryResult(
                  success = true,
                  columns = cols,
                  rows = outRows,
                  message = "${outRows.size} fila(s)",
                )
            }
          } else {
            db.execSQL(trimmed)
            lastResult =
              SqliteQueryResult(
                success = true,
                message = "Sentencia ejecutada ($executedCount)",
              )
          }
        }
        lastResult
      }
    } catch (t: Throwable) {
      SqliteQueryResult(
        success = false,
        error = t.message ?: "Error al ejecutar SQLite",
      )
    }
  }

  private fun splitSqlStatements(rawSql: String): List<String> {
    val result = ArrayList<String>()
    val current = StringBuilder()
    var inSingleQuote = false
    var inDoubleQuote = false
    var i = 0
    while (i < rawSql.length) {
      val ch = rawSql[i]
      if (ch == '\'' && !inDoubleQuote) {
        inSingleQuote = !inSingleQuote
        current.append(ch)
      } else if (ch == '"' && !inSingleQuote) {
        inDoubleQuote = !inDoubleQuote
        current.append(ch)
      } else if (ch == ';' && !inSingleQuote && !inDoubleQuote) {
        val stmt = current.toString().trim()
        if (stmt.isNotEmpty()) result.add(stmt)
        current.clear()
      } else {
        current.append(ch)
      }
      i++
    }
    val tail = current.toString().trim()
    if (tail.isNotEmpty()) result.add(tail)
    return result
  }
}
