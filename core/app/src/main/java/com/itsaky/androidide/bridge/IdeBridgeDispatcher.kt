package com.itsaky.androidide.bridge

import android.content.Context
import android.os.Build
import android.os.Process
import com.itsaky.androidide.buildinfo.BuildInfo
import com.itsaky.androidide.preferences.internal.GeneralPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class IdeBridgeException(
  val code: Int,
  message: String,
  val data: Any? = null
) : RuntimeException(message)

interface IdeBridgeEnvironment {
  fun status(): JSONObject
  fun projectInfo(): JSONObject
  fun runtimeStatus(): JSONObject
}

interface IdeBridgeLogs {
  fun read(limit: Int): JSONObject
  fun clear(): JSONObject
}

class IdeBridgeDispatcher(
  private val environment: IdeBridgeEnvironment,
  private val logs: IdeBridgeLogs
) {

  fun dispatch(method: String, params: JSONObject): Any {
    return when (method) {
      "ide.status" -> environment.status()
      "ide.project.info" -> environment.projectInfo()
      "ide.runtime.status" -> environment.runtimeStatus()
      "ide.logs.read" -> logs.read(parseLimit(params))
      "ide.logs.clear" -> logs.clear()
      else -> throw IdeBridgeException(-32601, "Method not found", mapOf("method" to method))
    }
  }

  private fun parseLimit(params: JSONObject): Int {
    if (!params.has("limit")) {
      return DEFAULT_LOG_LIMIT
    }

    val limit = params.opt("limit")
    if (limit !is Int || limit !in 1..MAX_LOG_LIMIT) {
      throw IdeBridgeException(
        -32602,
        "Invalid params",
        "limit must be an integer from 1 to $MAX_LOG_LIMIT"
      )
    }

    return limit
  }

  companion object {
    const val DEFAULT_LOG_LIMIT = 50
    const val MAX_LOG_LIMIT = 200
  }
}

class AndroidIdeEnvironment(private val context: Context) : IdeBridgeEnvironment {

  override fun status(): JSONObject {
    return JSONObject().apply {
      put("app", "AndroidIDE")
      put("package", context.packageName)
      put("version", BuildInfo.VERSION_NAME)
      put("protocol", IdeBridgeProtocol.VERSION)
      put("ready", true)
      put("pid", Process.myPid())
      put("uid", Process.myUid())
    }
  }

  override fun projectInfo(): JSONObject {
    val path = GeneralPreferences.lastOpenedProject
    val file = path?.takeIf { it.isNotEmpty() }?.let(::File)

    return JSONObject().apply {
      put("path", path ?: JSONObject.NULL)
      put("name", file?.name ?: JSONObject.NULL)
      put("open", file != null && file.isDirectory)
      put("buildSystem", "Gradle")
      put("uiToolkit", "Android Views + ViewBinding")
    }
  }

  override fun runtimeStatus(): JSONObject {
    return JSONObject().apply {
      put("state", "idle")
      put("renderer", "Views + ViewBinding")
      put("livePreview", false)
      put("abi", Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown")
      put("sdk", Build.VERSION.SDK_INT)
    }
  }
}

class LogcatLogs : IdeBridgeLogs {

  private val buffer = ArrayDeque<String>()
  private val lock = Any()

  override fun read(limit: Int): JSONObject {
    refresh()
    val items = synchronized(lock) { buffer.takeLast(limit) }
    return JSONObject()
      .put("items", JSONArray(items))
      .put("count", items.size)
  }

  override fun clear(): JSONObject {
    refresh()
    val cleared = synchronized(lock) {
      val size = buffer.size
      buffer.clear()
      size
    }
    return JSONObject().put("cleared", cleared)
  }

  private fun refresh() {
    val lines = try {
      val process = ProcessBuilder("logcat", "-d", "-t", "200")
        .redirectErrorStream(true)
        .start()
      process.inputStream.bufferedReader().readLines().also { process.waitFor() }
    } catch (_: Exception) {
      emptyList()
    }

    synchronized(lock) {
      for (line in lines) {
        if (line.isNotBlank()) {
          buffer.addLast(line)
        }
      }
      while (buffer.size > MAX_BUFFER) {
        buffer.removeFirst()
      }
    }
  }

  companion object {
    private const val MAX_BUFFER = 500
  }
}
