package dev.maagent.provider;

import java.net.URI;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Endpoints, model parameters, and response shapes owned by the client. */
enum ProviderApi {
    GATEWAY("Gateway", null), OPENAI("OpenAI", "https://api.openai.com/v1/chat/completions"),
    GEMINI("Gemini", "https://generativelanguage.googleapis.com/v1beta/models/"),
    CLAUDE("Claude", "https://api.anthropic.com/v1/messages"),
    DEEPSEEK("DeepSeek", "https://api.deepseek.com/chat/completions"),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1/chat/completions"),
    AUTOGLM("AutoGLM", null), CUSTOM("OpenAI-compatible", null), LOCAL("Paired local HTTPS", null);

    final String label, fixed;
    ProviderApi(String label, String fixed) { this.label = label; this.fixed = fixed; }
    @Override public String toString() { return label; }

    URI endpoint(String origin, String model) {
        if (this == GATEWAY) return Scope.endpoint(origin);
        if (!model.matches("[A-Za-z0-9][A-Za-z0-9._:/-]{0,119}") || model.contains(".."))
            throw new IllegalArgumentException();
        if (this == GEMINI) {
            if (!model.matches("[A-Za-z0-9._-]{1,100}")) throw new IllegalArgumentException();
            return URI.create(fixed + model + ":generateContent");
        }
        if (fixed != null) return URI.create(fixed);
        URI u = URI.create(origin);
        if (!"https".equals(u.getScheme()) || u.getHost() == null || u.getUserInfo() != null ||
            u.getFragment() != null || u.getQuery() != null || u.getPort() == 0 || u.getPort() > 65535 ||
            !(u.getRawPath().isEmpty() || u.getRawPath().equals("/"))) throw new IllegalArgumentException();
        return u.resolve("/v1/chat/completions");
    }

    static final String PLAN_INSTRUCTION = "Suggest a JSON object with a single steps array of one to five actions. " +
        "Use only {\"research\":\"public HTTPS URL\"}, {\"note\":\"single line up to 500 characters\"}, {\"focus\":seconds from 1 to 120}, " +
        "or {\"wifi_settings\":true} as the final step. Return plain text if the goal is unsupported. " +
        "A suggestion is always subject to device validation and user approval.";

    JSONObject body(String model, String text, boolean planning) throws JSONException {
        JSONObject body = new JSONObject();
        if (this == GATEWAY) {
            body.put("text", text);
            if (planning) body.put("plan", true);
            return body;
        }
        if (this == GEMINI) {
            if (planning) body.put("system_instruction", parts(PLAN_INSTRUCTION));
            return body.put("contents", new JSONArray().put(parts(text).put("role", "user")))
                    .put("generationConfig", new JSONObject().put("maxOutputTokens", 600));
        }
        JSONArray messages = new JSONArray();
        if (planning) {
            if (this == CLAUDE) body.put("system", PLAN_INSTRUCTION);
            else messages.put(message("system", PLAN_INSTRUCTION));
        }
        if (this == OPENAI) body.put("store", false);
        return body.put("model", model).put(this == OPENAI ? "max_completion_tokens" : "max_tokens", 600)
                .put("messages", messages.put(message("user", text)));
    }

    private static JSONObject message(String role, String text) throws JSONException {
        return new JSONObject().put("role", role).put("content", text);
    }
    private static JSONObject parts(String text) throws JSONException {
        return new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", text)));
    }

    ReturnSession.Reply reply(JSONObject body, String secret) throws JSONException {
        String text;
        if (this == GEMINI) {
            JSONObject candidate = body.getJSONArray("candidates").getJSONObject(0);
            if (!"STOP".equals(candidate.getString("finishReason"))) throw new JSONException("incomplete");
            text = textParts(candidate.getJSONObject("content").getJSONArray("parts"), false);
        } else if (this == CLAUDE) {
            if (!"end_turn".equals(body.getString("stop_reason"))) throw new JSONException("incomplete");
            text = textParts(body.getJSONArray("content"), true);
        } else {
            JSONObject choice = body.getJSONArray("choices").getJSONObject(0);
            JSONObject output = choice.getJSONObject("message");
            if (!"stop".equals(choice.getString("finish_reason")) || !"assistant".equals(output.getString("role")) ||
                output.has("tool_calls") || !(output.get("content") instanceof String)) throw new JSONException("incomplete");
            text = output.getString("content");
        }
        JSONObject usage = body.optJSONObject(this == GEMINI ? "usageMetadata" : "usage");
        Integer input = usageCount(usage, this == GEMINI ? "promptTokenCount" : this == CLAUDE ? "input_tokens" : "prompt_tokens");
        Integer output = usageCount(usage, this == GEMINI ? "candidatesTokenCount" : this == CLAUDE ? "output_tokens" : "completion_tokens");
        return ReturnSession.Reply.validate(text, secret, input != null && output != null ? input : null,
                input != null && output != null ? output : null);
    }
    private static Integer usageCount(JSONObject obj, String key) {
        Object n = obj == null ? null : obj.opt(key);
        return n instanceof Integer && (Integer)n >= 0 ? (Integer)n : null;
    }
    private static String textParts(JSONArray list, boolean typed) throws JSONException {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < list.length(); i++) {
            JSONObject part = list.getJSONObject(i);
            if (part.optBoolean("thought")) continue;
            if (typed && !"text".equals(part.getString("type")) || !(part.get("text") instanceof String))
                throw new JSONException("unsupported response");
            out.append(part.getString("text"));
        }
        return out.toString();
    }
}
