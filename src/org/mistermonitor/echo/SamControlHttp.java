package org.mistermonitor.echo;

import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;

/** One explicit command, no automatic retries and no redirect following. */
public final class SamControlHttp {
    public static JSONObject send(String base, String action, long seq, String path, Set<HttpURLConnection> connections) throws Exception {
        if (!SamControls.known(action)) throw new IOException("Unsupported SAM command.");
        JSONObject request = new JSONObject().put("action", action).put("expected_seq", seq)
                .put("game_path", path).put("request_id", UUID.randomUUID().toString());
        byte[] body = request.toString().getBytes(StandardCharsets.UTF_8);
        HttpURLConnection c = (HttpURLConnection) new URL(base + "/control/sam").openConnection();
        connections.add(c);
        try {
            c.setRequestMethod("POST"); c.setDoOutput(true); c.setConnectTimeout(4000); c.setReadTimeout(5000);
            c.setUseCaches(false); c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = c.getOutputStream()) { out.write(body); }
            int code = c.getResponseCode();
            if (code != 200) throw new IOException(code == 409 ? "The game or SAM state changed. Try again."
                : code == 404 || code == 405 || code == 501 ? "This server does not support SAM controls." : "SAM command failed (HTTP " + code + ").");
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[1024]; int size;
                while ((size = in.read(buffer)) != -1) { if (out.size() + size > 8192) throw new IOException("Invalid command response."); out.write(buffer, 0, size); }
                JSONObject response = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
                if (!response.optBoolean("ok", false)) throw new IOException("SAM did not accept the command.");
                return response;
            }
        } finally { connections.remove(c); c.disconnect(); }
    }
}
