package dev.maagent.provider;

/** A single-use capability to return reviewed text, never to act on text. No storage. */
final class ReturnSession {
    static final String MAIN = "dev.maagent";
    static final String REQUEST_ID = "dev.maagent.provider.REQUEST_ID";
    static final String RESULT_TEXT = "dev.maagent.provider.RESULT_TEXT";
    static final String INPUT_TOKENS = "dev.maagent.provider.INPUT_TOKENS";
    static final String OUTPUT_TOKENS = "dev.maagent.provider.OUTPUT_TOKENS";
    private static final long TTL_MS = 600_000;
    private final long openedAt;
    private String id;
    private Reply current;

    ReturnSession(String caller, boolean sameSigner, Object nonce, long now) {
        this.openedAt = now;
        if (MAIN.equals(caller) && sameSigner && nonce instanceof String && ((String) nonce).matches("[0-9a-f]{32}"))
            this.id = (String) nonce;
    }
    void forgetReply() { current = null; }
    void close() { id = null; forgetReply(); }
    void offer(Reply reply) { current = id == null ? null : reply; }
    Reply preview(long now) {
        if (now < openedAt || now - openedAt >= TTL_MS) close();
        return current;
    }
    String consume(Reply confirmed, long now) {
        if (confirmed == null || preview(now) != confirmed) return null;
        String ticket = id;
        close();
        return ticket;
    }

    static final class Reply {
        final String text;
        final Integer inputTokens, outputTokens;
        private Reply(String text, Integer input, Integer output) {
            this.text = text; this.inputTokens = input; this.outputTokens = output;
        }
        static Reply validate(String text, String gatewayToken, Integer input, Integer output) {
            if (text == null || text.isEmpty() || text.length() > 6000 ||
                (input == null) != (output == null) || (input != null && (input < 0 || output < 0)) ||
                gatewayToken == null || gatewayToken.isEmpty() || text.contains(gatewayToken) ||
                Scope.looksSensitive(text)) throw new IllegalArgumentException();
            boolean nonBlank = false;
            for (int i = 0; i < text.length(); ) {
                int cp = text.codePointAt(i);
                if (cp >= 0xd800 && cp <= 0xdfff || cp >= 0x202a && cp <= 0x202e ||
                    cp >= 0x2066 && cp <= 0x2069 || Character.isISOControl(cp) && cp != '\n' && cp != '\t')
                    throw new IllegalArgumentException();
                if (!Character.isWhitespace(cp) && !Character.isSpaceChar(cp)) nonBlank = true;
                i += Character.charCount(cp);
            }
            if (!nonBlank) throw new IllegalArgumentException();
            return new Reply(text, input, output);
        }
    }
}
