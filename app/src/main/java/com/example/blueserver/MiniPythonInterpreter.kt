package com.example.blueserver

import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

data class ScriptExecutionResult(
  val success: Boolean,
  val stdout: String,
  val stderr: String = "",
  val returnValue: String = "",
  val durationMs: Long = 0L,
)

interface PythonHostBridge {
  fun nodeId(): String
  fun sqliteQuery(sql: String): Any?
  fun readFile(path: String): String
  fun writeFile(path: String, content: String): Boolean
  fun listFiles(): List<String>
  fun reply(text: String)
  fun sendToPeer(target: String, text: String): Boolean
}

class DefaultPythonHostBridge(
  private val localNodeId: String,
  private val projectDir: File,
  private val sandboxManager: ProjectSandboxManager,
  private val sqliteManager: ProjectSqliteManager,
  private val onReply: (String) -> Unit = {},
  private val onSendToPeer: (String, String) -> Boolean = { _, _ -> false },
) : PythonHostBridge {
  override fun nodeId(): String = localNodeId

  override fun sqliteQuery(sql: String): Any? {
    val res = sqliteManager.executeSql(projectDir, sql)
    if (!res.success) throw RuntimeException(res.error ?: "Error SQLite")
    if (res.columns.isEmpty()) return res.message
    return res.rows.map { row ->
      val map = LinkedHashMap<String, Any?>()
      res.columns.forEachIndexed { idx, col -> map[col] = row.getOrNull(idx) }
      map
    }
  }

  override fun readFile(path: String): String = sandboxManager.readTextFile(projectDir, path)

  override fun writeFile(path: String, content: String): Boolean {
    sandboxManager.writeTextFile(projectDir, path, content)
    return true
  }

  override fun listFiles(): List<String> = sandboxManager.listAllRelativeFiles(projectDir)

  override fun reply(text: String) = onReply(text)

  override fun sendToPeer(target: String, text: String): Boolean = onSendToPeer(target, text)
}

/**
 * Pure-Kotlin Python 3 subset interpreter (zero native binaries / DCL, Play Store safe).
 * Supports variables, arithmetic/logic, lists, dicts, slicing, f-strings, if/elif/else,
 * for/while/break/continue, def/return, try/except, and math/json/sqlite3/fs/bluenet modules.
 */
class MiniPythonInterpreter {

  private enum class TokType {
    NEWLINE,
    INDENT,
    DEDENT,
    IDENT,
    NUMBER,
    STRING,
    FSTRING,
    OP,
    EOF,
  }

  private data class Token(val type: TokType, val text: String, val line: Int)

  private class ReturnSignal(val value: Any?) : RuntimeException()

  private class BreakSignal : RuntimeException()

  private class ContinueSignal : RuntimeException()

  private data class PyFunc(
    val name: String,
    val params: List<String>,
    val body: List<Stmt>,
    val closure: MutableMap<String, Any?>,
  )

  private data class ModuleRef(val name: String)

  private data class BoundMethod(val target: Any?, val method: String)

  private sealed interface Stmt {
    val line: Int
  }

  private data class ExprStmt(override val line: Int, val expr: Expr) : Stmt

  private data class AssignStmt(
    override val line: Int,
    val target: Expr,
    val op: String,
    val value: Expr,
  ) : Stmt

  private data class IfStmt(
    override val line: Int,
    val branches: List<Pair<Expr, List<Stmt>>>,
    val elseBody: List<Stmt>,
  ) : Stmt

  private data class WhileStmt(override val line: Int, val cond: Expr, val body: List<Stmt>) : Stmt

  private data class ForStmt(
    override val line: Int,
    val varName: String,
    val iterable: Expr,
    val body: List<Stmt>,
  ) : Stmt

  private data class DefStmt(
    override val line: Int,
    val name: String,
    val params: List<String>,
    val body: List<Stmt>,
  ) : Stmt

  private data class ReturnStmt(override val line: Int, val expr: Expr?) : Stmt

  private data class BreakStmt(override val line: Int) : Stmt

  private data class ContinueStmt(override val line: Int) : Stmt

  private data class ImportStmt(override val line: Int, val module: String) : Stmt

  private data class TryExceptStmt(
    override val line: Int,
    val tryBody: List<Stmt>,
    val excVar: String?,
    val exceptBody: List<Stmt>,
  ) : Stmt

  private sealed interface Expr

  private data class LitExpr(val value: Any?) : Expr

  private data class FStringExpr(val template: String) : Expr

  private data class VarExpr(val name: String) : Expr

  private data class ListExpr(val items: List<Expr>) : Expr

  private data class DictExpr(val entries: List<Pair<Expr, Expr>>) : Expr

  private data class UnaryExpr(val op: String, val inner: Expr) : Expr

  private data class BinExpr(val left: Expr, val op: String, val right: Expr) : Expr

  private data class CallExpr(val callee: Expr, val args: List<Expr>) : Expr

  private data class AttrExpr(val obj: Expr, val attr: String) : Expr

  private data class IndexExpr(val obj: Expr, val index: Expr?, val endIndex: Expr?, val isSlice: Boolean) :
    Expr

  fun execute(
    source: String,
    bridge: PythonHostBridge,
    globalsSeed: Map<String, Any?> = emptyMap(),
    maxSteps: Int = 25_000,
  ): ScriptExecutionResult {
    val start = System.currentTimeMillis()
    val out = StringBuilder()
    return try {
      val tokens = tokenize(source)
      val stmts = Parser(tokens).parseProgram()
      val globals = LinkedHashMap<String, Any?>()
      globals["True"] = true
      globals["False"] = false
      globals["None"] = null
      globalsSeed.forEach { (k, v) -> globals[k] = v }

      val ctx = EvalContext(globals, bridge, out, maxSteps)
      for (s in stmts) ctx.execStmt(s, globals)

      ScriptExecutionResult(
        success = true,
        stdout = out.toString().trimEnd(),
        returnValue = "",
        durationMs = System.currentTimeMillis() - start,
      )
    } catch (t: Throwable) {
      ScriptExecutionResult(
        success = false,
        stdout = out.toString().trimEnd(),
        stderr = t.message ?: "Error en Python",
        durationMs = System.currentTimeMillis() - start,
      )
    }
  }

  private fun tokenize(raw: String): List<Token> {
    val tokens = ArrayList<Token>()
    val indentStack = ArrayDeque<Int>().apply { addLast(0) }
    val lines = raw.replace("\r\n", "\n").split('\n')

    for ((idx, lineText) in lines.withIndex()) {
      val lineNo = idx + 1
      var pos = 0
      while (pos < lineText.length && (lineText[pos] == ' ' || lineText[pos] == '\t')) {
        pos += if (lineText[pos] == '\t') 4 else 1
      }
      val spaces = lineText.takeWhile { it == ' ' || it == '\t' }.sumOf { if (it == '\t') 4 else 1 }
      val trimmed = lineText.trim()
      if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

      val prevIndent = indentStack.last()
      if (spaces > prevIndent) {
        indentStack.addLast(spaces)
        tokens.add(Token(TokType.INDENT, "", lineNo))
      } else if (spaces < prevIndent) {
        while (indentStack.last() > spaces) {
          indentStack.removeLast()
          tokens.add(Token(TokType.DEDENT, "", lineNo))
        }
        if (indentStack.last() != spaces) {
          throw IllegalArgumentException("Indentación inválida en línea $lineNo")
        }
      }

      var i = lineText.indexOfFirst { it != ' ' && it != '\t' }
      if (i < 0) continue
      while (i < lineText.length) {
        val c = lineText[i]
        when {
          c == ' ' || c == '\t' -> i++
          c == '#' -> break
          (c == 'f' || c == 'F') && i + 1 < lineText.length && (lineText[i + 1] == '"' || lineText[i + 1] == '\'') -> {
            val quote = lineText[i + 1]
            val (str, next) = readStringLiteral(lineText, i + 1, quote, lineNo)
            tokens.add(Token(TokType.FSTRING, str, lineNo))
            i = next
          }
          c == '"' || c == '\'' -> {
            val (str, next) = readStringLiteral(lineText, i, c, lineNo)
            tokens.add(Token(TokType.STRING, str, lineNo))
            i = next
          }
          c.isDigit() -> {
            var end = i
            var dotSeen = false
            while (end < lineText.length && (lineText[end].isDigit() || (lineText[end] == '.' && !dotSeen))) {
              if (lineText[end] == '.') dotSeen = true
              end++
            }
            tokens.add(Token(TokType.NUMBER, lineText.substring(i, end), lineNo))
            i = end
          }
          c.isLetter() || c == '_' -> {
            var end = i
            while (end < lineText.length && (lineText[end].isLetterOrDigit() || lineText[end] == '_')) end++
            tokens.add(Token(TokType.IDENT, lineText.substring(i, end), lineNo))
            i = end
          }
          else -> {
            val two = if (i + 1 < lineText.length) lineText.substring(i, i + 2) else ""
            if (two in setOf("==", "!=", "<=", ">=", "//", "**", "+=", "-=", "*=", "/=")) {
              tokens.add(Token(TokType.OP, two, lineNo))
              i += 2
            } else {
              tokens.add(Token(TokType.OP, c.toString(), lineNo))
              i++
            }
          }
        }
      }
      tokens.add(Token(TokType.NEWLINE, "", lineNo))
    }

    while (indentStack.size > 1) {
      indentStack.removeLast()
      tokens.add(Token(TokType.DEDENT, "", lines.size))
    }
    tokens.add(Token(TokType.EOF, "", lines.size))
    return tokens
  }

  private fun readStringLiteral(line: String, start: Int, quote: Char, lineNo: Int): Pair<String, Int> {
    val sb = StringBuilder()
    var i = start + 1
    while (i < line.length) {
      val ch = line[i]
      if (ch == '\\' && i + 1 < line.length) {
        val nxt = line[i + 1]
        sb.append(
          when (nxt) {
            'n' -> '\n'
            't' -> '\t'
            'r' -> '\r'
            else -> nxt
          }
        )
        i += 2
      } else if (ch == quote) {
        return sb.toString() to (i + 1)
      } else {
        sb.append(ch)
        i++
      }
    }
    throw IllegalArgumentException("Cadena sin cerrar en línea $lineNo")
  }

  private inner class Parser(private val tokens: List<Token>) {
    private var pos = 0

    private fun peek(): Token = tokens[pos]

    private fun consume(): Token = tokens[pos++]

    private fun match(type: TokType, text: String? = null): Boolean {
      val t = peek()
      if (t.type == type && (text == null || t.text == text)) {
        pos++
        return true
      }
      return false
    }

    private fun expect(type: TokType, text: String? = null): Token {
      val t = peek()
      if (t.type != type || (text != null && t.text != text)) {
        throw IllegalArgumentException("Error de sintaxis en línea ${t.line}: se esperaba '${text ?: type}', encontrado '${t.text}'")
      }
      pos++
      return t
    }

    fun parseProgram(): List<Stmt> {
      val out = ArrayList<Stmt>()
      while (peek().type != TokType.EOF) {
        if (match(TokType.NEWLINE)) continue
        out.add(parseStmt())
      }
      return out
    }

    private fun parseBlock(): List<Stmt> {
      expect(TokType.NEWLINE)
      expect(TokType.INDENT)
      val out = ArrayList<Stmt>()
      while (peek().type != TokType.DEDENT && peek().type != TokType.EOF) {
        if (match(TokType.NEWLINE)) continue
        out.add(parseStmt())
      }
      match(TokType.DEDENT)
      return out
    }

    private fun parseStmt(): Stmt {
      val t = peek()
      if (t.type == TokType.IDENT) {
        when (t.text) {
          "if" -> return parseIf()
          "while" -> {
            consume()
            val cond = parseExpr()
            expect(TokType.OP, ":")
            return WhileStmt(t.line, cond, parseBlock())
          }
          "for" -> {
            consume()
            val varName = expect(TokType.IDENT).text
            expect(TokType.IDENT, "in")
            val iter = parseExpr()
            expect(TokType.OP, ":")
            return ForStmt(t.line, varName, iter, parseBlock())
          }
          "def" -> {
            consume()
            val name = expect(TokType.IDENT).text
            expect(TokType.OP, "(")
            val params = ArrayList<String>()
            if (!match(TokType.OP, ")")) {
              do {
                params.add(expect(TokType.IDENT).text)
              } while (match(TokType.OP, ","))
              expect(TokType.OP, ")")
            }
            expect(TokType.OP, ":")
            return DefStmt(t.line, name, params, parseBlock())
          }
          "return" -> {
            consume()
            val expr = if (peek().type == TokType.NEWLINE || peek().type == TokType.EOF) null else parseExpr()
            match(TokType.NEWLINE)
            return ReturnStmt(t.line, expr)
          }
          "break" -> {
            consume()
            match(TokType.NEWLINE)
            return BreakStmt(t.line)
          }
          "continue" -> {
            consume()
            match(TokType.NEWLINE)
            return ContinueStmt(t.line)
          }
          "pass" -> {
            consume()
            match(TokType.NEWLINE)
            return ExprStmt(t.line, LitExpr(null))
          }
          "import" -> {
            consume()
            val mod = expect(TokType.IDENT).text
            match(TokType.NEWLINE)
            return ImportStmt(t.line, mod)
          }
          "try" -> {
            consume()
            expect(TokType.OP, ":")
            val tryBody = parseBlock()
            expect(TokType.IDENT, "except")
            var excVar: String? = null
            if (peek().type == TokType.IDENT) {
              consume() // Exception type
              if (match(TokType.IDENT, "as")) excVar = expect(TokType.IDENT).text
            }
            expect(TokType.OP, ":")
            return TryExceptStmt(t.line, tryBody, excVar, parseBlock())
          }
        }
      }
      val left = parseExpr()
      val opTok = peek()
      if (opTok.type == TokType.OP && opTok.text in setOf("=", "+=", "-=", "*=", "/=")) {
        consume()
        val rhs = parseExpr()
        match(TokType.NEWLINE)
        return AssignStmt(t.line, left, opTok.text, rhs)
      }
      match(TokType.NEWLINE)
      return ExprStmt(t.line, left)
    }

    private fun parseIf(): IfStmt {
      val line = peek().line
      consume() // if
      val branches = ArrayList<Pair<Expr, List<Stmt>>>()
      val cond = parseExpr()
      expect(TokType.OP, ":")
      branches.add(cond to parseBlock())
      while (match(TokType.IDENT, "elif")) {
        val elifCond = parseExpr()
        expect(TokType.OP, ":")
        branches.add(elifCond to parseBlock())
      }
      val elseBody =
        if (match(TokType.IDENT, "else")) {
          expect(TokType.OP, ":")
          parseBlock()
        } else {
          emptyList()
        }
      return IfStmt(line, branches, elseBody)
    }

    private fun parseExpr(): Expr = parseIfExpr()

    private fun parseIfExpr(): Expr {
      val thenExpr = parseOr()
      if (match(TokType.IDENT, "if")) {
        val cond = parseOr()
        expect(TokType.IDENT, "else")
        val elseExpr = parseIfExpr()
        // Encode ternary cleanly via helper CallExpr or reuse BinExpr? Let's evaluate as inline if:
        return CallExpr(
          VarExpr("__ternary__"),
          listOf(cond, thenExpr, elseExpr),
        )
      }
      return thenExpr
    }

    private fun parseOr(): Expr {
      var e = parseAnd()
      while (match(TokType.IDENT, "or")) e = BinExpr(e, "or", parseAnd())
      return e
    }

    private fun parseAnd(): Expr {
      var e = parseNot()
      while (match(TokType.IDENT, "and")) e = BinExpr(e, "and", parseNot())
      return e
    }

    private fun parseNot(): Expr =
      if (match(TokType.IDENT, "not")) UnaryExpr("not", parseNot()) else parseCmp()

    private fun parseCmp(): Expr {
      var e = parseAdd()
      while (true) {
        val t = peek()
        val op =
          when {
            t.type == TokType.OP && t.text in setOf("==", "!=", "<", ">", "<=", ">=") -> {
              consume()
              t.text
            }
            match(TokType.IDENT, "in") -> "in"
            t.type == TokType.IDENT && t.text == "not" -> {
              consume()
              expect(TokType.IDENT, "in")
              "not in"
            }
            else -> break
          }
        e = BinExpr(e, op, parseAdd())
      }
      return e
    }

    private fun parseAdd(): Expr {
      var e = parseMul()
      while (peek().type == TokType.OP && peek().text in setOf("+", "-")) {
        val op = consume().text
        e = BinExpr(e, op, parseMul())
      }
      return e
    }

    private fun parseMul(): Expr {
      var e = parseUnary()
      while (peek().type == TokType.OP && peek().text in setOf("*", "/", "//", "%", "**")) {
        val op = consume().text
        e = BinExpr(e, op, parseUnary())
      }
      return e
    }

    private fun parseUnary(): Expr {
      if (peek().type == TokType.OP && peek().text in setOf("-", "+")) {
        return UnaryExpr(consume().text, parseUnary())
      }
      return parsePostfix()
    }

    private fun parsePostfix(): Expr {
      var e = parsePrimary()
      while (true) {
        when {
          match(TokType.OP, "(") -> {
            val args = ArrayList<Expr>()
            if (!match(TokType.OP, ")")) {
              do {
                args.add(parseExpr())
              } while (match(TokType.OP, ","))
              expect(TokType.OP, ")")
            }
            e = CallExpr(e, args)
          }
          match(TokType.OP, ".") -> {
            val attr = expect(TokType.IDENT).text
            e = AttrExpr(e, attr)
          }
          match(TokType.OP, "[") -> {
            var startIdx: Expr? = null
            var endIdx: Expr? = null
            var isSlice = false
            if (!match(TokType.OP, ":")) {
              startIdx = parseExpr()
              if (match(TokType.OP, ":")) isSlice = true
            } else {
              isSlice = true
            }
            if (isSlice && peek().let { it.type != TokType.OP || it.text != "]" }) {
              endIdx = parseExpr()
            }
            expect(TokType.OP, "]")
            e = IndexExpr(e, startIdx, endIdx, isSlice)
          }
          else -> break
        }
      }
      return e
    }

    private fun parsePrimary(): Expr {
      val t = peek()
      return when (t.type) {
        TokType.NUMBER -> {
          consume()
          LitExpr(if ('.' in t.text) t.text.toDouble() else t.text.toLong())
        }
        TokType.STRING -> {
          consume()
          LitExpr(t.text)
        }
        TokType.FSTRING -> {
          consume()
          FStringExpr(t.text)
        }
        TokType.IDENT -> {
          consume()
          when (t.text) {
            "True" -> LitExpr(true)
            "False" -> LitExpr(false)
            "None" -> LitExpr(null)
            else -> VarExpr(t.text)
          }
        }
        TokType.OP -> {
          when (t.text) {
            "(" -> {
              consume()
              val inner = parseExpr()
              expect(TokType.OP, ")")
              inner
            }
            "[" -> {
              consume()
              val items = ArrayList<Expr>()
              if (!match(TokType.OP, "]")) {
                do {
                  if (peek().type == TokType.OP && peek().text == "]") break
                  items.add(parseExpr())
                } while (match(TokType.OP, ","))
                expect(TokType.OP, "]")
              }
              ListExpr(items)
            }
            "{" -> {
              consume()
              val entries = ArrayList<Pair<Expr, Expr>>()
              if (!match(TokType.OP, "}")) {
                do {
                  if (peek().type == TokType.OP && peek().text == "}") break
                  val k = parseExpr()
                  expect(TokType.OP, ":")
                  val v = parseExpr()
                  entries.add(k to v)
                } while (match(TokType.OP, ","))
                expect(TokType.OP, "}")
              }
              DictExpr(entries)
            }
            else -> throw IllegalArgumentException("Token inesperado '${t.text}' en línea ${t.line}")
          }
        }
        else -> throw IllegalArgumentException("Expresión inesperada en línea ${t.line}")
      }
    }
  }

  private inner class EvalContext(
    private val globals: MutableMap<String, Any?>,
    private val bridge: PythonHostBridge,
    private val out: StringBuilder,
    private val maxSteps: Int,
  ) {
    private var steps = 0

    private fun tick(line: Int) {
      steps++
      if (steps > maxSteps) {
        throw IllegalStateException("Límite de ejecución ($maxSteps pasos) alcanzado en línea $line")
      }
    }

    fun execStmt(stmt: Stmt, scope: MutableMap<String, Any?>) {
      tick(stmt.line)
      when (stmt) {
        is ExprStmt -> {
          val v = evalExpr(stmt.expr, scope)
          if (stmt.expr is CallExpr && (stmt.expr.callee as? VarExpr)?.name == "__ternary__") Unit
          else Unit
          @Suppress("UNUSED_VARIABLE") val unused = v
        }
        is AssignStmt -> {
          val rhs = evalExpr(stmt.value, scope)
          when (val tgt = stmt.target) {
            is VarExpr -> {
              val finalVal =
                if (stmt.op == "=") rhs
                else applyBinOp(lookup(tgt.name, scope), stmt.op.dropLast(1), rhs)
              scope[tgt.name] = finalVal
            }
            is IndexExpr -> {
              val container = evalExpr(tgt.obj, scope)
              val idxVal = tgt.index?.let { evalExpr(it, scope) }
              if (container is MutableList<*>) {
                @Suppress("UNCHECKED_CAST")
                val list = container as MutableList<Any?>
                val idx = normalizeIndex((idxVal as Number).toInt(), list.size)
                list[idx] = rhs
              } else if (container is MutableMap<*, *>) {
                @Suppress("UNCHECKED_CAST")
                val map = container as MutableMap<Any?, Any?>
                map[idxVal] = rhs
              }
            }
            else -> throw IllegalArgumentException("Objetivo de asignación inválido en línea ${stmt.line}")
          }
        }
        is IfStmt -> {
          for ((cond, body) in stmt.branches) {
            if (isTruthy(evalExpr(cond, scope))) {
              body.forEach { execStmt(it, scope) }
              return
            }
          }
          stmt.elseBody.forEach { execStmt(it, scope) }
        }
        is WhileStmt -> {
          while (isTruthy(evalExpr(stmt.cond, scope))) {
            tick(stmt.line)
            try {
              stmt.body.forEach { execStmt(it, scope) }
            } catch (_: ContinueSignal) {
              continue
            } catch (_: BreakSignal) {
              break
            }
          }
        }
        is ForStmt -> {
          val items = toIterable(evalExpr(stmt.iterable, scope))
          for (item in items) {
            tick(stmt.line)
            scope[stmt.varName] = item
            try {
              stmt.body.forEach { execStmt(it, scope) }
            } catch (_: ContinueSignal) {
              continue
            } catch (_: BreakSignal) {
              break
            }
          }
        }
        is DefStmt -> scope[stmt.name] = PyFunc(stmt.name, stmt.params, stmt.body, scope)
        is ReturnStmt -> throw ReturnSignal(stmt.expr?.let { evalExpr(it, scope) })
        is BreakStmt -> throw BreakSignal()
        is ContinueStmt -> throw ContinueSignal()
        is ImportStmt -> scope[stmt.module] = ModuleRef(stmt.module)
        is TryExceptStmt -> {
          try {
            stmt.tryBody.forEach { execStmt(it, scope) }
          } catch (r: ReturnSignal) {
            throw r
          } catch (b: BreakSignal) {
            throw b
          } catch (c: ContinueSignal) {
            throw c
          } catch (t: Throwable) {
            if (!stmt.excVar.isNullOrBlank()) scope[stmt.excVar] = t.message ?: "error"
            stmt.exceptBody.forEach { execStmt(it, scope) }
          }
        }
      }
    }

    private fun evalExpr(expr: Expr, scope: MutableMap<String, Any?>): Any? =
      when (expr) {
        is LitExpr -> expr.value
        is FStringExpr -> interpolateFString(expr.template, scope)
        is VarExpr -> lookup(expr.name, scope)
        is ListExpr -> expr.items.mapTo(ArrayList()) { evalExpr(it, scope) }
        is DictExpr ->
          LinkedHashMap<Any?, Any?>().apply {
            expr.entries.forEach { (k, v) -> put(evalExpr(k, scope), evalExpr(v, scope)) }
          }
        is UnaryExpr -> {
          val v = evalExpr(expr.inner, scope)
          when (expr.op) {
            "not" -> !isTruthy(v)
            "-" -> if (v is Double) -v else -(v as Number).toLong()
            else -> v
          }
        }
        is BinExpr -> {
          if (expr.op == "and") {
            val l = evalExpr(expr.left, scope)
            if (!isTruthy(l)) l else evalExpr(expr.right, scope)
          } else if (expr.op == "or") {
            val l = evalExpr(expr.left, scope)
            if (isTruthy(l)) l else evalExpr(expr.right, scope)
          } else {
            applyBinOp(evalExpr(expr.left, scope), expr.op, evalExpr(expr.right, scope))
          }
        }
        is AttrExpr -> {
          val obj = evalExpr(expr.obj, scope)
          BoundMethod(obj, expr.attr)
        }
        is IndexExpr -> {
          val obj = evalExpr(expr.obj, scope)
          if (expr.isSlice) {
            val s = (expr.index?.let { evalExpr(it, scope) } as? Number)?.toInt()
            val e = (expr.endIndex?.let { evalExpr(it, scope) } as? Number)?.toInt()
            when (obj) {
              is String -> {
                val from = (s ?: 0).let { if (it < 0) (obj.length + it).coerceAtLeast(0) else it }
                val to = (e ?: obj.length).let { if (it < 0) (obj.length + it).coerceAtLeast(0) else it }.coerceAtMost(obj.length)
                if (from >= to) "" else obj.substring(from, to)
              }
              is List<*> -> {
                val from = (s ?: 0).let { if (it < 0) (obj.size + it).coerceAtLeast(0) else it }
                val to = (e ?: obj.size).let { if (it < 0) (obj.size + it).coerceAtLeast(0) else it }.coerceAtMost(obj.size)
                if (from >= to) ArrayList<Any?>() else ArrayList(obj.subList(from, to))
              }
              else -> throw IllegalArgumentException("Tipo no soportado para slice")
            }
          } else {
            val idxVal = expr.index?.let { evalExpr(it, scope) }
            when (obj) {
              is String -> obj[normalizeIndex((idxVal as Number).toInt(), obj.length)].toString()
              is List<*> -> obj[normalizeIndex((idxVal as Number).toInt(), obj.size)]
              is Map<*, *> -> obj[idxVal]
              else -> throw IllegalArgumentException("No se puede indexar ${obj?.javaClass?.simpleName}")
            }
          }
        }
        is CallExpr -> {
          if (expr.callee is VarExpr && expr.callee.name == "__ternary__") {
            val cond = evalExpr(expr.args[0], scope)
            if (isTruthy(cond)) evalExpr(expr.args[1], scope) else evalExpr(expr.args[2], scope)
          } else {
            val callee =
              if (expr.callee is VarExpr) scope[expr.callee.name] ?: globals[expr.callee.name] ?: expr.callee.name
              else evalExpr(expr.callee, scope)
            val argValues = expr.args.map { evalExpr(it, scope) }
            invokeCallee(callee, argValues, scope)
          }
        }
      }

    private fun interpolateFString(template: String, scope: MutableMap<String, Any?>): String {
      val sb = StringBuilder()
      var i = 0
      while (i < template.length) {
        val ch = template[i]
        if (ch == '{') {
          val close = template.indexOf('}', i + 1)
          if (close > i) {
            val exprText = template.substring(i + 1, close).trim()
            val subTokens = tokenize(exprText)
            val expr = Parser(subTokens).parseProgram().firstOrNull() as? ExprStmt
            val value = expr?.let { evalExpr(it.expr, scope) }
            sb.append(pyStr(value))
            i = close + 1
            continue
          }
        }
        sb.append(ch)
        i++
      }
      return sb.toString()
    }

    private fun invokeCallee(
      callee: Any?,
      args: List<Any?>,
      scope: MutableMap<String, Any?>,
    ): Any? {
      when (callee) {
        is PyFunc -> {
          val fnScope = LinkedHashMap(callee.closure)
          callee.params.forEachIndexed { idx, p -> fnScope[p] = args.getOrNull(idx) }
          return try {
            callee.body.forEach { execStmt(it, fnScope) }
            null
          } catch (r: ReturnSignal) {
            r.value
          }
        }
        is BoundMethod -> return invokeMethod(callee.target, callee.method, args)
        is String -> {
          return when (callee) {
            "print" -> {
              out.appendLine(args.joinToString(" ") { pyStr(it) })
              null
            }
            "len" ->
              when (val x = args.firstOrNull()) {
                is String -> x.length.toLong()
                is Collection<*> -> x.size.toLong()
                is Map<*, *> -> x.size.toLong()
                else -> 0L
              }
            "range" -> {
              val (start, stop, step) =
                when (args.size) {
                  1 -> Triple(0L, (args[0] as Number).toLong(), 1L)
                  2 -> Triple((args[0] as Number).toLong(), (args[1] as Number).toLong(), 1L)
                  else ->
                    Triple(
                      (args[0] as Number).toLong(),
                      (args[1] as Number).toLong(),
                      (args[2] as Number).toLong(),
                    )
                }
              val outList = ArrayList<Any?>()
              var cur = start
              while (if (step > 0) cur < stop else cur > stop) {
                outList.add(cur)
                cur += step
                if (outList.size > 10_000) break
              }
              outList
            }
            "int" ->
              when (val x = args.firstOrNull()) {
                is Number -> x.toLong()
                is Boolean -> if (x) 1L else 0L
                else -> x.toString().trim().toLong()
              }
            "float" ->
              when (val x = args.firstOrNull()) {
                is Number -> x.toDouble()
                else -> x.toString().trim().toDouble()
              }
            "str" -> pyStr(args.firstOrNull())
            "bool" -> isTruthy(args.firstOrNull())
            "list" -> toIterable(args.firstOrNull()).toMutableList()
            "abs" -> {
              val n = args.firstOrNull() as Number
              if (n is Double) abs(n) else abs(n.toLong())
            }
            "round" -> {
              val d = (args.firstOrNull() as Number).toDouble()
              val digits = (args.getOrNull(1) as? Number)?.toInt() ?: 0
              if (digits == 0) d.roundToLong()
              else {
                val factor = 10.0.pow(digits)
                (d * factor).roundToLong() / factor
              }
            }
            "sum" -> toIterable(args.firstOrNull()).sumOf { (it as Number).toDouble() }.let {
              if (it % 1.0 == 0.0) it.toLong() else it
            }
            "min" -> {
              val list = if (args.size == 1) toIterable(args[0]) else args
              list.minByOrNull { (it as Number).toDouble() }
            }
            "max" -> {
              val list = if (args.size == 1) toIterable(args[0]) else args
              list.maxByOrNull { (it as Number).toDouble() }
            }
            "sorted" -> toIterable(args.firstOrNull()).sortedBy { pyStr(it) }.toMutableList()
            "enumerate" ->
              toIterable(args.firstOrNull()).mapIndexed { idx, v -> mutableListOf<Any?>(idx.toLong(), v) }.toMutableList()
            "globals" -> scope
            else -> throw IllegalArgumentException("Función no definida: $callee")
          }
        }
        else -> throw IllegalArgumentException("Objeto no invocable")
      }
    }

    private fun invokeMethod(target: Any?, method: String, args: List<Any?>): Any? {
      if (target is ModuleRef) {
        return when (target.name) {
          "math" ->
            when (method) {
              "sqrt" -> sqrt((args[0] as Number).toDouble())
              "sin" -> sin((args[0] as Number).toDouble())
              "cos" -> cos((args[0] as Number).toDouble())
              "floor" -> floor((args[0] as Number).toDouble()).toLong()
              "ceil" -> ceil((args[0] as Number).toDouble()).toLong()
              "pow" -> (args[0] as Number).toDouble().pow((args[1] as Number).toDouble())
              else -> throw IllegalArgumentException("math.$method no soportado")
            }
          "json" ->
            when (method) {
              "dumps" -> toJsonValue(args.firstOrNull()).toString()
              "loads" -> fromJsonString(args[0].toString())
              else -> throw IllegalArgumentException("json.$method no soportado")
            }
          "sqlite3" ->
            when (method) {
              "query", "exec", "execute" -> bridge.sqliteQuery(args[0].toString())
              else -> throw IllegalArgumentException("sqlite3.$method no soportado")
            }
          "fs" ->
            when (method) {
              "read" -> bridge.readFile(args[0].toString())
              "write" -> bridge.writeFile(args[0].toString(), args[1].toString())
              "list" -> bridge.listFiles().toMutableList()
              else -> throw IllegalArgumentException("fs.$method no soportado")
            }
          "bluenet" ->
            when (method) {
              "node_id" -> bridge.nodeId()
              "reply" -> {
                bridge.reply(pyStr(args.firstOrNull()))
                null
              }
              "send" -> bridge.sendToPeer(pyStr(args[0]), pyStr(args[1]))
              else -> throw IllegalArgumentException("bluenet.$method no soportado")
            }
          else -> throw IllegalArgumentException("Módulo '${target.name}' no disponible offline")
        }
      }

      return when (target) {
        is String ->
          when (method) {
            "lower" -> target.lowercase()
            "upper" -> target.uppercase()
            "strip" -> target.trim()
            "split" -> target.split(args.firstOrNull()?.toString() ?: " ").toMutableList()
            "replace" -> target.replace(args[0].toString(), args[1].toString())
            "join" -> toIterable(args[0]).joinToString(target) { pyStr(it) }
            "startswith" -> target.startsWith(args[0].toString())
            "endswith" -> target.endsWith(args[0].toString())
            else -> throw IllegalArgumentException("str.$method no soportado")
          }
        is MutableList<*> -> {
          @Suppress("UNCHECKED_CAST")
          val list = target as MutableList<Any?>
          when (method) {
            "append" -> {
              list.add(args.firstOrNull())
              null
            }
            "pop" -> if (list.isEmpty()) null else list.removeAt(list.lastIndex)
            "clear" -> {
              list.clear()
              null
            }
            else -> throw IllegalArgumentException("list.$method no soportado")
          }
        }
        is MutableMap<*, *> ->
          when (method) {
            "get" -> target[args[0]] ?: args.getOrNull(1)
            "keys" -> target.keys.toMutableList()
            "values" -> target.values.toMutableList()
            else -> throw IllegalArgumentException("dict.$method no soportado")
          }
        else -> throw IllegalArgumentException("Método '$method' no soportado")
      }
    }

    private fun lookup(name: String, scope: Map<String, Any?>): Any? =
      if (scope.containsKey(name)) scope[name]
      else if (globals.containsKey(name)) globals[name]
      else if (name == "math" || name == "json" || name == "sqlite3" || name == "fs" || name == "bluenet") {
        ModuleRef(name)
      } else {
        throw IllegalArgumentException("Nombre no definido: '$name'")
      }

    private fun applyBinOp(l: Any?, op: String, r: Any?): Any? {
      return when (op) {
        "+" ->
          when {
            l is String || r is String -> pyStr(l) + pyStr(r)
            l is List<*> && r is List<*> -> (l + r).toMutableList()
            l is Double || r is Double -> (l as Number).toDouble() + (r as Number).toDouble()
            else -> (l as Number).toLong() + (r as Number).toLong()
          }
        "-" ->
          if (l is Double || r is Double) (l as Number).toDouble() - (r as Number).toDouble()
          else (l as Number).toLong() - (r as Number).toLong()
        "*" ->
          when {
            l is String && r is Number -> l.repeat(r.toInt().coerceIn(0, 5000))
            l is Double || r is Double -> (l as Number).toDouble() * (r as Number).toDouble()
            else -> (l as Number).toLong() * (r as Number).toLong()
          }
        "/" -> (l as Number).toDouble() / (r as Number).toDouble()
        "//" -> (l as Number).toLong() / (r as Number).toLong()
        "%" -> (l as Number).toLong() % (r as Number).toLong()
        "**" -> (l as Number).toDouble().pow((r as Number).toDouble())
        "==" -> l == r || (l is Number && r is Number && l.toDouble() == r.toDouble())
        "!=" -> !(l == r || (l is Number && r is Number && l.toDouble() == r.toDouble()))
        "<" -> compareNumOrStr(l, r) < 0
        ">" -> compareNumOrStr(l, r) > 0
        "<=" -> compareNumOrStr(l, r) <= 0
        ">=" -> compareNumOrStr(l, r) >= 0
        "in" -> containsValue(r, l)
        "not in" -> !containsValue(r, l)
        else -> throw IllegalArgumentException("Operador no soportado: $op")
      }
    }

    private fun containsValue(container: Any?, item: Any?): Boolean =
      when (container) {
        is String -> container.contains(item?.toString() ?: "")
        is Collection<*> -> container.contains(item)
        is Map<*, *> -> container.containsKey(item)
        else -> false
      }

    private fun compareNumOrStr(l: Any?, r: Any?): Int =
      if (l is Number && r is Number) l.toDouble().compareTo(r.toDouble())
      else pyStr(l).compareTo(pyStr(r))

    private fun isTruthy(v: Any?): Boolean =
      when (v) {
        null -> false
        is Boolean -> v
        is Number -> v.toDouble() != 0.0
        is String -> v.isNotEmpty()
        is Collection<*> -> v.isNotEmpty()
        is Map<*, *> -> v.isNotEmpty()
        else -> true
      }

    private fun toIterable(v: Any?): List<Any?> =
      when (v) {
        is List<*> -> v.toList()
        is String -> v.map { it.toString() }
        is Map<*, *> -> v.keys.toList()
        else -> throw IllegalArgumentException("Objeto no iterable")
      }

    private fun normalizeIndex(idx: Int, size: Int): Int {
      val resolved = if (idx < 0) size + idx else idx
      if (resolved < 0 || resolved >= size) throw IndexOutOfBoundsException("Índice fuera de rango: $idx")
      return resolved
    }

    private fun pyStr(v: Any?): String =
      when (v) {
        null -> "None"
        true -> "True"
        false -> "False"
        is List<*> -> "[${v.joinToString(", ") { pyStr(it) }}]"
        is Map<*, *> ->
          "{${v.entries.joinToString(", ") { (k, vl) -> "${pyStr(k)}: ${pyStr(vl)}" }}}"
        else -> v.toString()
      }

    private fun toJsonValue(v: Any?): Any? =
      when (v) {
        null -> JSONObject.NULL
        is List<*> -> JSONArray().apply { v.forEach { put(toJsonValue(it)) } }
        is Map<*, *> ->
          JSONObject().apply { v.forEach { (k, vl) -> put(k.toString(), toJsonValue(vl)) } }
        else -> v
      }

    private fun fromJsonString(raw: String): Any? {
      val trimmed = raw.trim()
      return when {
        trimmed.startsWith("{") -> jsonObjToMap(JSONObject(trimmed))
        trimmed.startsWith("[") -> jsonArrToList(JSONArray(trimmed))
        else -> trimmed
      }
    }

    private fun jsonObjToMap(obj: JSONObject): MutableMap<String, Any?> {
      val map = LinkedHashMap<String, Any?>()
      obj.keys().forEach { key ->
        val v = obj.get(key)
        map[key] =
          when (v) {
            JSONObject.NULL -> null
            is JSONObject -> jsonObjToMap(v)
            is JSONArray -> jsonArrToList(v)
            is Int -> v.toLong()
            else -> v
          }
      }
      return map
    }

    private fun jsonArrToList(arr: JSONArray): MutableList<Any?> {
      val list = ArrayList<Any?>()
      for (i in 0 until arr.length()) {
        val v = arr.get(i)
        list.add(
          when (v) {
            JSONObject.NULL -> null
            is JSONObject -> jsonObjToMap(v)
            is JSONArray -> jsonArrToList(v)
            is Int -> v.toLong()
            else -> v
          }
        )
      }
      return list
    }
  }
}
