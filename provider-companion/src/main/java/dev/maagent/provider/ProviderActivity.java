package dev.maagent.provider;

import android.app.*;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.HttpsURLConnection;

/** Manual-only, no result channel, no incoming extras, no storage, no service. */
public final class ProviderActivity extends Activity {
 private EditText host, token, prompt; private TextView result; private Button send;
 private LinearLayout box;
 private AlertDialog consent;
 private boolean ar, resumed;
 private volatile int generation;
 private final Handler handler=new Handler(Looper.getMainLooper());
 private final AtomicReference<HttpsURLConnection> connection=new AtomicReference<>();
 private String l(String en,String arabic){return ar?arabic:en;}
 @Override protected void onCreate(Bundle state){
   super.onCreate(null); ar="ar".equals(getResources().getConfiguration().getLocales().get(0).getLanguage());
   getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
   ScrollView scroll=new ScrollView(this); box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
   box.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
   if (android.os.Build.VERSION.SDK_INT >= 30) {
       box.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
   }
   box.setPadding(32,72,32,48); scroll.addView(box); setContentView(scroll);
   scroll.setOnApplyWindowInsetsListener((v,i)->{if(android.os.Build.VERSION.SDK_INT>=30){android.graphics.Insets b=i.getInsets(WindowInsets.Type.systemBars());v.setPadding(b.left,b.top,b.right,b.bottom);}return i;});
   label(l("Public text only","النص العام فقط")).setTextSize(25);
   label(l("Use only a gateway you trust. It forwards text to OpenAI and may incur charges. Never enter private information or an OpenAI key. No history is saved here.","استخدم بوابة تثق بها فقط. سترسل النص إلى OpenAI وقد تترتب رسوم. لا تدخل معلومات خاصة أو مفتاح OpenAI. لا يُحفظ سجل هنا."));
   host=field(l("Your gateway HTTPS origin","عنوان بوابتك بصيغة HTTPS"),256,17);
   token=field(l("Temporary gateway access token (not an OpenAI key)","رمز وصول مؤقت للبوابة (ليس مفتاح OpenAI)"),128,129);
   prompt=field(l("Type public text","اكتب نصًا عامًا"),2000,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
   send=new Button(this);send.setText(l("Review request","راجع الطلب"));box.addView(send);send.setOnClickListener(v->review());
   result=label("");
 }
 private TextView label(String s){TextView v=new TextView(this);v.setText(s);box.addView(v);return v;}
 private EditText field(String title,int max,int type){EditText e=new EditText(this);e.setHint(title);e.setContentDescription(title);e.setInputType(type|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);e.setSaveEnabled(false);e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});box.addView(e);return e;}
 private void review(){
   if (!resumed || !send.isEnabled() || consent != null) return;
   final URI uri;
   try{uri=Scope.endpoint(host.getText().toString().trim());}catch(IllegalArgumentException e){result.setText(l("Enter a public HTTPS gateway origin without a path or port.","أدخل عنوان HTTPS عامًا من دون مسار أو منفذ."));return;}
   final String t=token.getText().toString(), p=prompt.getText().toString();
   if(Scope.looksSensitive(p)){result.setText(l("The text looks like it contains a credential or verification code. Remove it first.","يبدو أن النص يحتوي على بيانات دخول أو رمز تحقق. احذفها أولًا."));return;}
   if(!Scope.token(t)||!Scope.prompt(p)){result.setText(l("Check the gateway token and public text (1–2000 characters).","تحقق من رمز البوابة والنص العام (حتى ٢٠٠٠ حرف)."));return;}
   AlertDialog d=new AlertDialog.Builder(this).setTitle(l("Send once?","إرسال مرة واحدة؟")).setMessage(uri.getHost()+" → OpenAI\n\n"+p+"\n\n"+l("The token is sent only to this gateway.","سيُرسل رمز الوصول إلى هذه البوابة فقط.")).setNegativeButton(android.R.string.cancel,null).setPositiveButton(l("Send","إرسال"),(a,b)->{if (resumed && consent==a && send.isEnabled()) request(uri,t,p);}).create();
   consent=d; d.setOnDismissListener(closed->{if (consent==closed) consent=null;});
   d.show();d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
 }
 private void request(URI uri,String t,String p){
   final int g=++generation; send.setEnabled(false);token.setText("");result.setText(l("Waiting…","بانتظار الرد…"));
   handler.postDelayed(()->{if(generation==g){++generation;disconnect();send.setEnabled(true);result.setText(l("Timed out. Delivery is unknown; no automatic retry.","انتهت المهلة. حالة التسليم غير معلومة، ولن يُعاد الإرسال تلقائيًا."));}},25000);
   new Thread(()->{
    String outcome;
    HttpsURLConnection c=null;
    try{
     c=(HttpsURLConnection)uri.toURL().openConnection(); if(!connection.compareAndSet(null,c))throw new IOException();
     c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(5000);c.setReadTimeout(15000);c.setRequestMethod("POST");c.setDoOutput(true);
     c.setRequestProperty("Content-Type","application/json");c.setRequestProperty("Authorization","Bearer "+t);c.setRequestProperty("Accept-Encoding","identity");
     byte[] body=new JSONObject().put("text",p).toString().getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(body.length);
     synchronized(this){if(generation!=g)throw new IOException();}
     try(OutputStream out=c.getOutputStream()){out.write(body);}
     if(c.getResponseCode()!=200)throw new IOException();
     try(InputStream in=c.getInputStream();ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
      byte[] buf=new byte[2048];int n;
      while((n=in.read(buf))!=-1){if(bytes.size()+n>32768)throw new IOException();bytes.write(buf,0,n);}
      JSONObject obj=new JSONObject(bytes.toString("UTF-8"));String reply=obj.getString("text");if(reply.isEmpty()||reply.length()>6000)throw new IOException();
      JSONObject usage=obj.optJSONObject("usage");String extra="";
      if(usage!=null&&usage.optLong("input_tokens",-1)>=0&&usage.optLong("output_tokens",-1)>=0)
       extra=String.format(Locale.ROOT,l("\n\nTokens: input %d · output %d","\n\nالرموز: الإدخال %d · الإخراج %d"),usage.getLong("input_tokens"),usage.getLong("output_tokens"));
      outcome=reply+extra;
     }
    }catch(Exception e){outcome=l("No verified response. Check the gateway; do not assume a failed delivery.","لا يوجد رد مؤكد. تحقق من البوابة؛ قد يكون الطلب وصل.");}
    finally{if(c!=null){connection.compareAndSet(c,null);c.disconnect();}}
    final String message=outcome;handler.post(()->{if(generation==g&&!isDestroyed()){++generation;result.setText(message);send.setEnabled(true);}});
   },"manual-public-text").start();
 }
 private void disconnect(){HttpsURLConnection c=connection.getAndSet(null);if(c!=null)c.disconnect();}
 @Override protected void onResume(){super.onResume();resumed=true;}
 @Override protected void onPause(){
   resumed=false;
   if(consent!=null){AlertDialog stale=consent;consent=null;stale.dismiss();}
   ++generation;disconnect();token.setText("");prompt.setText("");result.setText("");
   send.setEnabled(true);handler.removeCallbacksAndMessages(null);
   super.onPause();
 }
 @Override protected void onSaveInstanceState(Bundle state){/* Never persist form or response. */}
}
