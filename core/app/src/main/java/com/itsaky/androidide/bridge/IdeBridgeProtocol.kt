package com.itsaky.androidide.bridge

import org.json.JSONException
import org.json.JSONObject

object IdeBridgeProtocol {

  const val VERSION = "1.0"
  const val SOCKET_NAME = "rocket.androidide.bridge.v1"
  const val MAX_MESSAGE_BYTES = 1024 * 1024

  sealed class Request {
    data class Valid(val id: Any?, val method: String, val params: JSONObject) : Request()
    data class Invalid(
      val id: Any?,
      val code: Int,
      val message: String,
      val data: Any? = null
    ) : Request()
  }

  fun parse(line: String): Request {
    if (line.toByteArray(Charsets.UTF_8).size > MAX_MESSAGE_BYTES) {
      return Request.Invalid(null, -32600, "Request exceeds 1 MiB")
    }

    val json = try {
      JSONObject(line)
    } catch (error: JSONException) {
      return Request.Invalid(null, -32700, "Parse error", error.message)
    }

    val id = json.opt("id")
    if (json.optString("jsonrpc") != "2.0" || !json.has("method")) {
      return Request.Invalid(null, -32600, "Invalid Request")
    }

    if (id != null && id !is String && id !is Number) {
      return Request.Invalid(null, -32600, "Request id must be a string or number")
    }

    val method = json.optString("method")
    if (method.isEmpty()) {
      return Request.Invalid(id, -32600, "Invalid Request")
    }

    val params = json.opt("params") ?: JSONObject()
    if (params !is JSONObject) {
      return Request.Invalid(id, -32602, "params must be an object")
    }

    return Request.Valid(id, method, params)
  }

  fun result(id: Any?, result: Any): String {
    return JSONObject()
      .put("jsonrpc", "2.0")
      .put("id", id ?: JSONObject.NULL)
      .put("result", result)
      .toString()
  }

  fun error(id: Any?, code: Int, message: String, data: Any? = null): String {
    val error = JSONObject().put("code", code).put("message", message)
    if (data != null) {
      error.put("data", data)
    }

    return JSONObject()
      .put("jsonrpc", "2.0")
      .put("id", id ?: JSONObject.NULL)
      .put("error", error)
      .toString()
  }
}
