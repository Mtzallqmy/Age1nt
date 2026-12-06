package dev.maagent.provider;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReturnSessionTest {
    private static final String ID = "80ff02030405060708090a0b0c0d0e0f";
    private static final String TOKEN = "synthetic_demo_only_01234567890123";
    private ReturnSession fresh() { return new ReturnSession("dev.maagent", true, ID, 2); }
    private ReturnSession.Reply reply(String text) {
        return ReturnSession.Reply.validate(text, TOKEN, null, null);
    }
    private void assertBlocked(ReturnSession session) {
        ReturnSession.Reply r = reply("Read, do not run.");
        session.offer(r);
        assertNull(session.preview(3)); assertNull(session.consume(r, 3));
    }
    @Test public void requiresExactFrameworkCallerAndSigner() {
        assertBlocked(new ReturnSession(null, true, ID, 2));
        assertBlocked(new ReturnSession("dev.maagent.other", true, ID, 2));
        assertBlocked(new ReturnSession("dev.maagent", false, ID, 2));
    }
    @Test public void requiresNonceInCanonicalWireFormat() {
        for (Object v : new Object[]{null, 7, ID.toUpperCase(java.util.Locale.ROOT), ID+"0", ID.substring(1), "z".repeat(32)})
            assertBlocked(new ReturnSession("dev.maagent", true, v, 2));
    }
    @Test public void onlyReviewedObjectCanBeReturnedAndOnlyOnce() {
        ReturnSession session = fresh();
        ReturnSession.Reply r = reply("نص للعرض فقط\nSearch https://example.org");
        assertNull(session.consume(r, 2)); session.offer(r);
        assertNull(session.consume(reply(r.text), 5));
        assertSame(r, session.preview(5)); assertEquals(ID, session.consume(r, 5));
        assertBlocked(session);
    }
    @Test public void replacementRequestAndPauseInvalidateStaleResponse() {
        ReturnSession s = fresh();
        ReturnSession.Reply a = reply("first"), b = reply("second");
        s.offer(a); s.forgetReply(); assertNull(s.preview(5));
        s.offer(b); assertNull(s.consume(a, 6)); assertSame(b, s.preview(6));
        s.close(); assertBlocked(s);
    }
    @Test public void callbackHasMonotonicTenMinuteLimit() {
        ReturnSession valid = fresh(), expired = fresh(), backwards = fresh();
        ReturnSession.Reply r = reply("hi");
        valid.offer(r); expired.offer(r); backwards.offer(r);
        assertEquals(ID, valid.consume(r,600001)); assertNull(expired.consume(r,600002));
        assertNull(backwards.consume(r,1)); assertBlocked(expired); assertBlocked(backwards);
    }
    @Test public void utf16LimitsAndUnsafeControlsAreRejected() {
        assertEquals(6000, reply("😀".repeat(3000)).text.length());
        for (String text : new String[]{"😀".repeat(3000)+"!", " \n\t\u00a0", "a\0", "a\r", "a\u007f", "a\u202e", "a\u2066", "a\uD83D", "\uDE00"})
            assertThrows(IllegalArgumentException.class,()->reply(text));
    }
    @Test public void gatewayEchoAndRecognizableSecretsCannotReturn() {
        for (String text : new String[]{"this is "+TOKEN, "verification code: 123456", "Bearer "+"Z".repeat(40)})
            assertThrows(IllegalArgumentException.class,()->reply(text));
    }
    @Test public void optionalUsageMustBePairedNonnegativeInts() {
        assertNull(reply("no usage").inputTokens);
        ReturnSession.Reply r = ReturnSession.Reply.validate("usage", TOKEN, 0, Integer.MAX_VALUE);
        assertEquals(Integer.valueOf(0), r.inputTokens); assertEquals(Integer.valueOf(Integer.MAX_VALUE), r.outputTokens);
        for (Integer[] pair : new Integer[][]{{1,null},{null,0},{-1,0},{0,-1}})
            assertThrows(IllegalArgumentException.class,()->ReturnSession.Reply.validate("x",TOKEN,pair[0],pair[1]));
    }
}
