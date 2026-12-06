package dev.maagent.provider;
import org.junit.Test;
import static org.junit.Assert.*;
public class ScopeTest {
 @Test public void fixedPath(){assertEquals("https://gateway.example.org/v1/public-text",Scope.endpoint("https://gateway.example.org/").toString());}
 @Test public void invalidOrigins(){for(String x:new String[]{"http://gateway.example.org","https://localhost","https://1.2.3.4","https://a.local","https://a.example.org/evil","https://x@example.org","https://x.example.org?a=q","https://api.openai.com","https://x.example.org:444","https://[::1]"}) assertThrows(IllegalArgumentException.class,()->Scope.endpoint(x));}
 @Test public void rejectsRecognizableSecretsWithoutBlockingOrdinaryNumbers(){
  assertFalse(Scope.prompt("verification code: 123456"));
  assertFalse(Scope.prompt("رمز التحقق: 123456"));
  assertFalse(Scope.prompt("رمز التحقق: ١٢٣٤٥٦"));
  assertFalse(Scope.prompt("sk-proj-"+"x".repeat(30)));
  assertFalse(Scope.prompt("-----BEGIN PRIVATE KEY-----"));
  assertTrue(Scope.prompt("صفحة 2026: مقال عام"));
 }
 @Test public void limits(){assertFalse(Scope.prompt(" "));assertFalse(Scope.prompt("a".repeat(2001)));assertTrue(Scope.prompt("مرحبا"));assertFalse(Scope.token("sk-"+"x".repeat(45)));assertTrue(Scope.token("x".repeat(32)));}
}
