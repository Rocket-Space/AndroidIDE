package com.itsaky.androidide.bridge

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class IdeBridgeDispatcherTest {

  private val environment = object : IdeBridgeEnvironment {
    override fun status(): JSONObject = JSONObject().put("ready", true)
    override fun projectInfo(): JSONObject = JSONObject().put("name", "Demo")
    override fun runtimeStatus(): JSONObject = JSONObject().put("state", "idle")
  }

  private class FakeLogs : IdeBridgeLogs {
    var lastLimit = -1
    var clearCount = 0

    override fun read(limit: Int): JSONObject {
      lastLimit = limit
      return JSONObject().put("count", limit)
    }

    override fun clear(): JSONObject {
      clearCount++
      return JSONObject().put("cleared", 3)
    }
  }

  private val logs = FakeLogs()
  private val dispatcher = IdeBridgeDispatcher(environment, logs)

  @Test
  fun dispatchesEnvironmentMethods() {
    assertTrue((dispatcher.dispatch("ide.status", JSONObject()) as JSONObject).getBoolean("ready"))
    assertEquals("Demo", (dispatcher.dispatch("ide.project.info", JSONObject()) as JSONObject).getString("name"))
    assertEquals("idle", (dispatcher.dispatch("ide.runtime.status", JSONObject()) as JSONObject).getString("state"))
  }

  @Test
  fun usesDefaultAndValidatedLogLimit() {
    dispatcher.dispatch("ide.logs.read", JSONObject())
    assertEquals(IdeBridgeDispatcher.DEFAULT_LOG_LIMIT, logs.lastLimit)

    dispatcher.dispatch("ide.logs.read", JSONObject().put("limit", 120))
    assertEquals(120, logs.lastLimit)
  }

  @Test
  fun rejectsInvalidLogLimits() {
    for (limit in listOf(0, -1, 201, 5.5, "10", true)) {
      val error = assertThrows(IdeBridgeException::class.java) {
        dispatcher.dispatch("ide.logs.read", JSONObject().put("limit", limit))
      }
      assertEquals(-32602, error.code)
    }
  }

  @Test
  fun clearsLogs() {
    dispatcher.dispatch("ide.logs.clear", JSONObject())
    assertEquals(1, logs.clearCount)
  }

  @Test
  fun rejectsUnknownMethod() {
    val error = assertThrows(IdeBridgeException::class.java) {
      dispatcher.dispatch("ide.method.does.not.exist", JSONObject())
    }
    assertEquals(-32601, error.code)
  }

  @Test
  fun authorizesOnlyTheIdeUid() {
    assertTrue(IdeBridgeServer.isPeerUidAuthorized(10323, 10323))
    assertFalse(IdeBridgeServer.isPeerUidAuthorized(10278, 10323))
    assertFalse(IdeBridgeServer.isPeerUidAuthorized(0, 10323))
  }
}
