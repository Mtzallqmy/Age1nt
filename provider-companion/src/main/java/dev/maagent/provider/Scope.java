package dev.maagent.provider;
import java.net.URI;
import java.util.Locale;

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
  static boolean prompt(String t) {return t!=null && !t.trim().isEmpty() && t.length()<=2000;}
}
