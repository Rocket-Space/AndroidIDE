package com.itsaky.androidide.bridge

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Build
import android.os.Process
import java.io.Closeable
import java.io.IOException
import java.io.Reader
import java.io.Writer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class IdeBridgeServer(
  private val dispatcher: IdeBridgeDispatcher,
  private val socketName: String = IdeBridgeProtocol.SOCKET_NAME,
  private val allowedUid: Int = Process.myUid()
) : Closeable {

  private val running = AtomicBoolean(false)
  private val clients = ConcurrentHashMap.newKeySet<LocalSocket>()

  private val acceptExecutor: ExecutorService =
    Executors.newSingleThreadExecutor { runnable ->
      Thread(runnable, "ide-bridge-accept").apply { isDaemon = true }
    }

  private val clientExecutor: ExecutorService =
    Executors.newFixedThreadPool(MAX_CLIENTS) { runnable ->
      Thread(runnable, "ide-bridge-client").apply { isDaemon = true }
    }

  @Volatile
  private var serverSocket: LocalServerSocket? = null

  fun start() {
    if (!running.compareAndSet(false, true)) {
      return
    }

    acceptExecutor.execute {
      val socket = try {
        LocalServerSocket(socketName)
      } catch (_: IOException) {
        running.set(false)
        return@execute
      }

      serverSocket = socket
      while (running.get()) {
        val client = try {
          socket.accept()
        } catch (_: IOException) {
          if (running.get()) continue else break
        }

        clientExecutor.execute { handleClient(client) }
      }
    }
  }

  private fun handleClient(client: LocalSocket) {
    if (!isPeerAuthorized(client)) {
      runCatching { client.close() }
      return
    }

    clients.add(client)
    try {
      val reader = client.inputStream.bufferedReader(Charsets.UTF_8)
      val writer = client.outputStream.bufferedWriter(Charsets.UTF_8)

      while (running.get()) {
        val line = readLine(reader) ?: break
        if (line.length > IdeBridgeProtocol.MAX_MESSAGE_BYTES) {
          write(writer, IdeBridgeProtocol.error(null, -32600, "Request exceeds 1 MiB"))
          break
        }
        if (line.isBlank()) {
          continue
        }

        write(writer, process(line))
      }
    } catch (_: IOException) {
    } finally {
      clients.remove(client)
      runCatching { client.close() }
    }
  }

  private fun process(line: String): String {
    return when (val request = IdeBridgeProtocol.parse(line)) {
      is IdeBridgeProtocol.Request.Invalid ->
        IdeBridgeProtocol.error(request.id, request.code, request.message, request.data)

      is IdeBridgeProtocol.Request.Valid -> {
        try {
          IdeBridgeProtocol.result(request.id, dispatcher.dispatch(request.method, request.params))
        } catch (error: IdeBridgeException) {
          IdeBridgeProtocol.error(
            request.id,
            error.code,
            error.message ?: "Error",
            error.data
          )
        } catch (_: Exception) {
          IdeBridgeProtocol.error(request.id, -32603, "Internal error")
        }
      }
    }
  }

  private fun isPeerAuthorized(client: LocalSocket): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
      return false
    }

    val peerUid = try {
      client.peerCredentials.uid
    } catch (_: IOException) {
      return false
    }

    return isPeerUidAuthorized(peerUid, allowedUid)
  }

  private fun readLine(reader: Reader): String? {
    val builder = StringBuilder()
    while (true) {
      val char = reader.read()
      if (char == -1) {
        return if (builder.isEmpty()) null else builder.toString()
      }
      if (char == '\n'.code) {
        return builder.toString()
      }

      builder.append(char.toChar())
      if (builder.length > IdeBridgeProtocol.MAX_MESSAGE_BYTES) {
        return builder.toString()
      }
    }
  }

  private fun write(writer: Writer, payload: String) {
    writer.write(payload)
    writer.write("\n")
    writer.flush()
  }

  override fun close() {
    if (!running.compareAndSet(true, false)) {
      return
    }

    runCatching { serverSocket?.close() }
    serverSocket = null

    clients.forEach { runCatching { it.close() } }
    clients.clear()

    acceptExecutor.shutdownNow()
    clientExecutor.shutdownNow()
  }

  companion object {
    private const val MAX_CLIENTS = 4

    fun isPeerUidAuthorized(peerUid: Int, allowedUid: Int): Boolean {
      return peerUid == allowedUid
    }
  }
}
