// Sends one module RPC call to a gateway exactly as a Vision client does (tests/vision.js): POST
// /data/rpc/<module>/<package>/<function>, headers X-Ignition-Session and X-Ignition-Scope: C, the arguments written by
// Ignition's own ProtoRpcSerializer, gzip'd. Prints one JSON line: {"status": <http status>, "result": ..., "error": ...}.
// Compiled and run against the gateway's own lib/core/common jars, so the wire format is Ignition's, not a copy of it.
//
//   java -cp <jars>:. VisionRpc <gatewayUrl> <sessionId or ""> <function> <argsJson>   (calls python3.scriptingCall)
import com.inductiveautomation.ignition.common.rpc.RpcCall;
import com.inductiveautomation.ignition.common.rpc.proto.ProtoRpcSerializer;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

public final class VisionRpc {
    public static void main(String[] a) throws Exception {
        RpcCall call = new RpcCall("com.gaskony.python3", "python3", "scriptingCall");
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(body)) {
            ProtoRpcSerializer.DEFAULT_INSTANCE.writeParameters(gz, call, a[2], a[3]);
        }
        HttpURLConnection c = (HttpURLConnection) URI.create(a[0] + "/data/rpc/com.gaskony.python3/python3/scriptingCall").toURL().openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("User-Agent", "Ignition Client - 8.3.10");
        if (!a[1].isEmpty()) {
            c.setRequestProperty("X-Ignition-Session", a[1]);
        }
        c.setRequestProperty("X-Ignition-Scope", "C");
        c.setRequestProperty("Content-Type", "application/octet-stream");
        c.setRequestProperty("Content-Encoding", "gzip");
        c.setRequestProperty("Accept-Encoding", "gzip");
        c.getOutputStream().write(body.toByteArray());
        int status = c.getResponseCode();
        String result = null;
        String error = null;
        if (status == 200) {
            InputStream in = c.getInputStream();
            if ("gzip".equalsIgnoreCase(c.getContentEncoding())) {
                in = new GZIPInputStream(in);
            }
            try {
                result = String.valueOf(ProtoRpcSerializer.DEFAULT_INSTANCE.readReturnValue(in, call));
            } catch (Exception e) {
                error = e.toString();
            }
        } else {
            InputStream err = c.getErrorStream();
            String page = err == null ? "" : new String(err.readAllBytes(), StandardCharsets.UTF_8);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("HTTP ERROR \\d+ ([^<]*)").matcher(page);
            error = m.find() ? m.group(1) : c.getResponseMessage(); // Jetty's error page: "HTTP ERROR 403 Missing session ID"
        }
        System.out.println("{\"status\":" + status + ",\"result\":" + q(result) + ",\"error\":" + q(error) + "}");
    }

    private static String q(String s) {
        if (s == null) {
            return "null";
        }
        StringBuilder b = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            if (ch == '"' || ch == '\\') {
                b.append('\\').append(ch);
            } else if (ch < 0x20) {
                b.append(String.format("\\u%04x", (int) ch));
            } else {
                b.append(ch);
            }
        }
        return b.append('"').toString();
    }
}
