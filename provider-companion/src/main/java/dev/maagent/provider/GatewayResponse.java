package dev.maagent.provider;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

/** Strict JSON shape; no coercion, trailing values, duplicate fields, tool calls or raw errors. */
final class GatewayResponse {
    private GatewayResponse() {}
    static ReturnSession.Reply parse(byte[] body, String token) throws IOException {
        if (body.length > 32768) throw new IOException();
        try (JsonReader in = new JsonReader(new InputStreamReader(new ByteArrayInputStream(body),
                StandardCharsets.UTF_8.newDecoder()))) {
            in.setLenient(false);
            String text = null;
            Integer input = null, output = null;
            boolean hasUsage = false;
            in.beginObject();
            while (in.hasNext()) {
                String name = in.nextName();
                if (name.equals("text") && text == null && in.peek() == JsonToken.STRING) {
                    text = in.nextString();
                } else if (name.equals("usage") && !hasUsage) {
                    hasUsage = true;
                    in.beginObject();
                    while (in.hasNext()) {
                        String key = in.nextName();
                        if (in.peek() != JsonToken.NUMBER) throw new IOException();
                        String value = in.nextString();
                        if (!value.matches("0|[1-9][0-9]{0,9}")) throw new IOException();
                        int n = Integer.parseInt(value);
                        if (key.equals("input_tokens") && input == null) input = n;
                        else if (key.equals("output_tokens") && output == null) output = n;
                        else throw new IOException();
                    }
                    in.endObject();
                    if (input == null || output == null) throw new IOException();
                } else throw new IOException();
            }
            in.endObject();
            if (in.peek() != JsonToken.END_DOCUMENT) throw new IOException();
            return ReturnSession.Reply.validate(text, token, input, output);
        }
    }
}
