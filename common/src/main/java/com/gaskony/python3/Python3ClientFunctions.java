package com.gaskony.python3;

import com.inductiveautomation.ignition.common.gson.JsonArray;
import com.inductiveautomation.ignition.common.gson.JsonElement;
import com.inductiveautomation.ignition.common.gson.JsonNull;
import com.inductiveautomation.ignition.common.gson.JsonObject;
import com.inductiveautomation.ignition.common.gson.JsonParser;
import com.inductiveautomation.ignition.common.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * {@code system.python3.*} for scopes that are not the gateway: the Designer Script Console and
 * Vision clients. Every call goes to the gateway over module RPC ({@link Python3Rpc#scriptingCall}),
 * so the code runs in the same process pool as a gateway script and returns the same values.
 *
 * <p>Registered by DesignerHook and the client hook; the hints for it are
 * {@code Python3ClientFunctions.properties}, a copy of the gateway module's text.</p>
 */
public class Python3ClientFunctions {

    private final Supplier<Python3Rpc> rpc;

    public Python3ClientFunctions(Supplier<Python3Rpc> rpc) {
        this.rpc = rpc;
    }

    public Object exec(String code) throws Exception {
        return exec(code, null);
    }

    public Object exec(String code, Map<String, Object> variables) throws Exception {
        return call("exec", code, variables);
    }

    public Object eval(String expression) throws Exception {
        return eval(expression, null);
    }

    public Object eval(String expression, Map<String, Object> variables) throws Exception {
        return call("eval", expression, variables);
    }

    public Object callModule(String moduleName, String functionName, List<Object> args) throws Exception {
        return call("callModule", moduleName, functionName, args);
    }

    public Object callModule(String moduleName, String functionName, List<Object> args,
                             Map<String, Object> kwargs) throws Exception {
        return call("callModule", moduleName, functionName, args, kwargs);
    }

    public Object callScript(String scriptPath) throws Exception {
        return call("callScript", scriptPath);
    }

    public Object callScript(String scriptPath, List<Object> args) throws Exception {
        return call("callScript", scriptPath, args);
    }

    public Object callScript(String scriptPath, List<Object> args, Map<String, Object> kwargs) throws Exception {
        return call("callScript", scriptPath, args, kwargs);
    }

    public Object callScript(String scriptPath, List<Object> args, Map<String, Object> kwargs,
                             String pythonVersion) throws Exception {
        return call("callScript", scriptPath, args, kwargs, pythonVersion);
    }

    private Object call(String function, Object... args) throws Exception {
        JsonArray arr = new JsonArray();
        for (Object a : args) {
            arr.add(toJson(a));
        }
        JsonObject response = JsonParser.parseString(rpc.get().scriptingCall(function, arr.toString())).getAsJsonObject();
        if (!response.has("success") || !response.get("success").getAsBoolean()) {
            String error = response.has("error") && !response.get("error").isJsonNull()
                    ? response.get("error").getAsString() : "system.python3." + function + " failed";
            throw new RuntimeException(error);
        }
        return response.has("result") ? fromJson(response.get("result")) : null;
    }

    static JsonElement toJson(Object o) {
        if (o == null) {
            return JsonNull.INSTANCE;
        }
        if (o instanceof Number) {
            return new JsonPrimitive((Number) o);
        }
        if (o instanceof Boolean) {
            return new JsonPrimitive((Boolean) o);
        }
        if (o instanceof Map) {
            JsonObject obj = new JsonObject();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) {
                obj.add(String.valueOf(e.getKey()), toJson(e.getValue()));
            }
            return obj;
        }
        if (o instanceof Collection) {
            JsonArray arr = new JsonArray();
            for (Object v : (Collection<?>) o) {
                arr.add(toJson(v));
            }
            return arr;
        }
        if (o instanceof Object[]) {
            JsonArray arr = new JsonArray();
            for (Object v : (Object[]) o) {
                arr.add(toJson(v));
            }
            return arr;
        }
        return new JsonPrimitive(o.toString());
    }

    /** Numbers come back as they do from a gateway-scope call: an int as Integer (Long, BigInteger), a float as Double. */
    static Object fromJson(JsonElement e) {
        if (e == null || e.isJsonNull()) {
            return null;
        }
        if (e.isJsonPrimitive()) {
            JsonPrimitive p = e.getAsJsonPrimitive();
            if (p.isBoolean()) {
                return p.getAsBoolean();
            }
            if (p.isNumber()) {
                return PythonNumbers.toJavaNumber(p.getAsString());
            }
            return p.getAsString();
        }
        if (e.isJsonArray()) {
            List<Object> list = new ArrayList<>();
            for (JsonElement v : e.getAsJsonArray()) {
                list.add(fromJson(v));
            }
            return list;
        }
        Map<String, Object> map = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> en : e.getAsJsonObject().entrySet()) {
            map.put(en.getKey(), fromJson(en.getValue()));
        }
        return map;
    }
}
