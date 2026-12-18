package com.itsaky.androidide.bridge

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class IdeBridgeProtocolTest {

  @Test
  fun parsesValidRequest() {
    val request = IdeBridgeProtocol.parse(
      """{"jsonrpc":"2.0","id":7,"method":"ide.status","params":{}}"""
    )

    assertTrue(request is IdeBridgeProtocol.Request.Valid)
    request as IdeBridgeProtocol.Request.Valid
    assertEquals(7, request.id)
    assertEquals("ide.status", request.method)
  }

  @Test
  fun rejectsMalformedJson() {
    val request = IdeBridgeProtocol.parse("{nope")

    assertTrue(request is IdeBridgeProtocol.Request.Invalid)
    assertEquals(-32700, (request as IdeBridgeProtocol.Request.Invalid).code)
  }

  @Test
  fun rejectsWrongVersion() {
    val request = IdeBridgeProtocol.parse("""{"jsonrpc":"1.0","id":1,"method":"ide.status"}""")

    assertTrue(request is IdeBridgeProtocol.Request.Invalid)
    assertEquals(-32600, (request as IdeBridgeProtocol.Request.Invalid).code)
  }

  @Test
  fun rejectsNonObjectParams() {
    val request = IdeBridgeProtocol.parse(
      """{"jsonrpc":"2.0","id":1,"method":"ide.status","params":[]}"""
    )

    assertTrue(request is IdeBridgeProtocol.Request.Invalid)
    assertEquals(-32602, (request as IdeBridgeProtocol.Request.Invalid).code)
    assertEquals(1, request.id)
  }

  @Test
  fun rejectsInvalidId() {
    val request = IdeBridgeProtocol.parse(
      """{"jsonrpc":"2.0","id":{"nested":1},"method":"ide.status"}"""
    )

    assertTrue(request is IdeBridgeProtocol.Request.Invalid)
    val invalid = request as IdeBridgeProtocol.Request.Invalid
    assertEquals(-32600, invalid.code)
    assertEquals(null, invalid.id)
  }

  @Test
  fun rejectsOversizedRequest() {
    val large = "a".repeat(IdeBridgeProtocol.MAX_MESSAGE_BYTES)
    val request = IdeBridgeProtocol.parse(
      """{"jsonrpc":"2.0","id":1,"method":"ide.status","params":{"x":"$large"}}"""
    )

    assertTrue(request is IdeBridgeProtocol.Request.Invalid)
    assertEquals(-32600, (request as IdeBridgeProtocol.Request.Invalid).code)
  }

  @Test
  fun encodesResultAndError() {
    val result = JSONObject(IdeBridgeProtocol.result(1, JSONObject().put("ready", true)))
    assertEquals("2.0", result.getString("jsonrpc"))
    assertEquals(1, result.getInt("id"))
    assertTrue(result.getJSONObject("result").getBoolean("ready"))

    val error = JSONObject(IdeBridgeProtocol.error(null, -32601, "Method not found"))
    assertTrue(error.isNull("id"))
    assertEquals(-32601, error.getJSONObject("error").getInt("code"))
  }
}
