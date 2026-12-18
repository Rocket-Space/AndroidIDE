package org.rocket.bridgeclient;

import android.app.Activity;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Log;
import org.json.JSONObject;

public class BridgeActivity extends Activity {

  private static final String TAG = "RocketBridgeClient";
  private static final int MAX_PAYLOAD = 64 * 1024;

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    Bundle extras = getIntent() == null ? null : getIntent().getExtras();
    handle(extras);
    finish();
  }

  private void handle(Bundle extras) {
    String requestId = extras == null ? null : extras.getString("request_id");
    String protocol = extras == null ? null : extras.getString("protocol_version");
    String method = extras == null ? null : extras.getString("method");
    String payload = extras == null ? null : extras.getString("payload");
    String nonce = extras == null ? null : extras.getString("nonce");

    JSONObject response = new JSONObject();
    try {
      response.put("protocol_version", "1.0");
      response.put("request_id", requestId == null ? JSONObject.NULL : requestId);
      response.put("nonce", nonce == null ? JSONObject.NULL : nonce);

      if (requestId == null || requestId.isEmpty()) {
        throw new IllegalArgumentException("request_id missing");
      }
      if (!"1.0".equals(protocol)) {
        throw new IllegalArgumentException("protocol_version unsupported");
      }
      if (method == null || method.isEmpty()) {
        throw new IllegalArgumentException("method missing");
      }
      if (payload != null && payload.getBytes("UTF-8").length > MAX_PAYLOAD) {
        throw new IllegalArgumentException("payload too large");
      }

      JSONObject result = new JSONObject();
      result.put("message", "Rocket Bridge Client recibio la solicitud");
      result.put("method", method);
      result.put("payload_echo", payload == null ? JSONObject.NULL : payload);
      response.put("status", "success");
      response.put("result", result);
      response.put("error", JSONObject.NULL);
    } catch (Exception error) {
      try {
        response.put("status", "error");
        response.put("result", JSONObject.NULL);
        JSONObject jsonError = new JSONObject();
        jsonError.put("code", "INVALID_REQUEST");
        jsonError.put("message", String.valueOf(error.getMessage()));
        response.put("error", jsonError);
      } catch (Exception ignored) {
      }
    }

    publish(requestId, nonce, response);
  }

  private void publish(String requestId, String nonce, JSONObject response) {
    String name = "bridge-response-"
        + (requestId == null ? "invalid" : requestId.replaceAll("[^A-Za-z0-9._-]", "_"))
        + "-"
        + (nonce == null ? "none" : nonce.replaceAll("[^A-Za-z0-9._-]", "_"))
        + ".json";

    ContentValues values = new ContentValues();
    values.put(MediaStore.Downloads.DISPLAY_NAME, name);
    values.put(MediaStore.Downloads.MIME_TYPE, "application/json");
    values.put(MediaStore.Downloads.IS_PENDING, 1);

    Uri collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
    Uri uri = getContentResolver().insert(collection, values);
    if (uri == null) {
      Log.e(TAG, "MediaStore insert failed");
      return;
    }

    try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
      out.write(response.toString().getBytes("UTF-8"));
    } catch (Exception error) {
      Log.e(TAG, "MediaStore write failed", error);
    }

    values.clear();
    values.put(MediaStore.Downloads.IS_PENDING, 0);
    getContentResolver().update(uri, values, null, null);
    Log.i(TAG, "response published: " + uri);
  }
}
