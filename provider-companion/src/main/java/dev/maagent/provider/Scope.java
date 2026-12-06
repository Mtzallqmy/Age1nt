package dev.maagent.provider;
import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

final class Scope {
  private Scope() {}
  static URI endpoint(String origin) {
    URI u = URI.create(origin);
    String h = u.getHost();
    if (!"https".equals(u.getScheme()) || h == null || u.getUserInfo()!=null || u.getPort()!=-1 ||
        u.getRawFragment()!=null || u.getRawQuery()!=null || !("".equals(u.getRawPath()) || "/".equals(u.getRawPath()))) throw new IllegalArgumentException();
    h = h.toLowerCase(Locale.ROOT);
    if (h.length()>253 || !h.matches("(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}") ||
        h.endsWith(".local") || h.endsWith(".internal") || h.endsWith(".localhost") || h.endsWith(".test") || h.endsWith(".lan") ||
        h.equals("api.openai.com")) throw new IllegalArgumentException();
    return URI.create("https://"+h+"/v1/public-text");
  }
  static boolean token(String t) {return t!=null && t.matches("[A-Za-z0-9_-]{32,128}") && !t.startsWith("sk-");}
  static boolean prompt(String t) {return t!=null && !t.trim().isEmpty() && t.length()<=2000 && !looksSensitive(t);}
  // High-confidence patterns only. A match blocks rather than silently rewriting the prompt.
  private static final Pattern SECRET = Pattern.compile(
      "-----BEGIN [A-Z0-9 ]{0,45}PRIVATE KEY-----|\\b(?:sk-|gh[pousr]_|github_pat_)[A-Za-z0-9_-]{18,}" +
      "|\\b(?:AKIA|ASIA)[A-Z0-9]{16}\\b|\\bbearer[ \\t]+[A-Za-z0-9._~-]{18,}" +
      "|(?:\\botp\\b|verification code|one.time code|رمز التحقق)[ \\t:=#-]{0,8}[0-9٠-٩۰-۹]{4,8}(?![0-9٠-٩۰-۹])",
      Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  static boolean looksSensitive(String text) {return SECRET.matcher(text).find();}
}
