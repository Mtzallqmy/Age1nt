package dev.maagent.provider;

import android.app.*;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.SystemClock;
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
import okhttp3.Call;
import okhttp3.Response;

/** Manual public-text gateway. An approved, same-signer caller may receive one reviewed reply. */
public final class ProviderActivity extends Activity {
 private Spinner providers; private EditText host, model, token, prompt; private CheckBox planning, rememberKey; private TextView result; private Button send, returnButton;
 private ReturnSession session;
 private LinearLayout box;
 private AlertDialog consent;
 private boolean ar, resumed;
 private volatile int generation;
 private final Handler handler=new Handler(Looper.getMainLooper());
 private final AtomicReference<Call> connection=new AtomicReference<>();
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
   label(l("AI provider","مزوّد الذكاء الاصطناعي")).setTextSize(25);
   label(l("Choose a provider and review each request. Its operator receives your text and may charge your account.",
       "اختر مزوّدًا وراجع كل طلب. يتلقى المشغّل نصك وقد تُحسب رسوم على حسابك."));
   providers = new Spinner(this); box.addView(providers);
   providers.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, ProviderApi.values()));
   host=field(l("HTTPS origin","عنوان HTTPS"),256,17);
   model=field(l("Model ID","معرّف النموذج"),120,1);
   token=field(l("Provider key or gateway token","مفتاح المزوّد أو رمز البوابة"),512,129);
   prompt=field(l("Type public text","اكتب نصًا عامًا"),2000,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
   planning = new CheckBox(this); planning.setText(l("Suggest local task steps", "اقتراح خطوات لمهمة محلية")); box.addView(planning);
   rememberKey = new CheckBox(this);
   rememberKey.setText(l("Save the credential for this destination after approval", "حفظ بيانات الدخول لهذه الوجهة بعد الموافقة"));
   box.addView(rememberKey);
   Button load = new Button(this); load.setText(l("Use saved credential", "استخدام بيانات الدخول المحفوظة"));
   Button erase = new Button(this); erase.setText(l("Forget saved credential", "حذف بيانات الدخول المحفوظة"));
   box.addView(load); box.addView(erase);
   load.setOnClickListener(v -> {
       try { token.setText(store().load()); }
       catch (Exception e) { result.setText(l("No accessible credential for this destination.", "لا تتوفر بيانات دخول لهذه الوجهة.")); }
   });
   erase.setOnClickListener(v -> {
       try { store().erase(); token.setText(""); result.setText(l("Credential removed.", "حُذفت بيانات الدخول.")); }
       catch (Exception e) { result.setText(l("Could not erase this credential.", "تعذّر حذف بيانات الدخول.")); }
   });
   TextWatcher changedDestination = new TextWatcher() {
       public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
       public void onTextChanged(CharSequence s, int start, int before, int count) { token.setText(""); rememberKey.setChecked(false); }
       public void afterTextChanged(Editable e) {}
   };
   host.addTextChangedListener(changedDestination); model.addTextChangedListener(changedDestination);
   providers.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
       public void onNothingSelected(AdapterView<?> parent) {}
       public void onItemSelected(AdapterView<?> parent, View view, int index, long id) {
           ProviderApi api = ProviderApi.values()[index];
           host.setVisibility(api.fixed == null ? View.VISIBLE : View.GONE);
           model.setVisibility(api == ProviderApi.GATEWAY ? View.GONE : View.VISIBLE);
           host.setText(""); token.setText(""); model.setText("");
       }
   });
   send=new Button(this);send.setText(l("Review request","راجع الطلب"));box.addView(send);send.setOnClickListener(v->review());
   result=label("");
   returnButton = new Button(this);
   returnButton.setText(l("Review reply for MA Agent","راجع الرد قبل إعادته إلى MA Agent"));
   returnButton.setFilterTouchesWhenObscured(true);
   returnButton.setVisibility(View.GONE); box.addView(returnButton);
   returnButton.setOnClickListener(v -> reviewReturn());
   session = openSession(state);
   setResult(RESULT_CANCELED);
 }
 private boolean trustedCaller() {
   String caller = getCallingPackage();
   String expectedCaller = getPackageName().endsWith(".qa") ? ReturnSession.MAIN + ".qa" : ReturnSession.MAIN;
   return expectedCaller.equals(caller) &&
       getPackageManager().checkSignatures(getPackageName(), caller) == PackageManager.SIGNATURE_MATCH;
 }
 private ReturnSession openSession(Bundle state) {
   long now = SystemClock.elapsedRealtime();
   try {
     Intent i = getIntent();
     int grants = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION |
         Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION;
     if (state == null && trustedCaller() && i != null && Intent.ACTION_MAIN.equals(i.getAction()) &&
         i.getComponent() != null && getComponentName().equals(i.getComponent()) && i.getData() == null &&
         i.getType() == null && i.getClipData() == null && i.getSelector() == null && (i.getFlags() & grants) == 0) {
       Bundle b = i.getExtras();
       if (b != null && b.size() == 1 && b.containsKey(ReturnSession.REQUEST_ID))
         return new ReturnSession(ReturnSession.MAIN, true, b.get(ReturnSession.REQUEST_ID), now);
     }
   } catch (RuntimeException malformedOrInvisible) { /* No caller capability. */ }
   return new ReturnSession(null, false, null, now);
 }
 @Override protected void onNewIntent(Intent intent) {
   super.onNewIntent(intent);
   // Never transfer an existing result capability to a relaunched activity instance.
   ++generation; disconnect(); handler.removeCallbacksAndMessages(null);
   if (consent != null) { AlertDialog old = consent; consent = null; old.dismiss(); }
   session.close(); forgetReply(); token.setText(""); prompt.setText(""); result.setText("");
   send.setEnabled(true);
   setResult(RESULT_CANCELED);
 }
 private void forgetReply() {
   session.forgetReply();
   returnButton.setVisibility(View.GONE);
 }
 private void reviewReturn() {
   if (!resumed || consent != null) return;
   ReturnSession.Reply candidate = session.preview(SystemClock.elapsedRealtime());
   if (candidate == null) { forgetReply(); return; }
   String note = l("Only this reply and any displayed token counts will be returned. No command is run.",
       "سيعود هذا الرد وعدد الرموز المعروض فقط. لن يُنفذ أي أمر.");
   AlertDialog d = new AlertDialog.Builder(this).setTitle(l("Return to MA Agent?","إعادة الرد إلى MA Agent؟"))
       .setMessage(note + "\n\n" + display(candidate)).setNegativeButton(android.R.string.cancel, null)
       .setPositiveButton(l("Return this reply","إعادة هذا الرد"), (dialog, which) -> {
         if (!resumed || consent != dialog) return;
         String id = session.consume(candidate, SystemClock.elapsedRealtime());
         if (id == null || !trustedCaller()) { forgetReply(); return; }
         Intent data = new Intent().putExtra(ReturnSession.REQUEST_ID, id)
             .putExtra(ReturnSession.RESULT_TEXT, candidate.text);
         if (candidate.inputTokens != null) {
           data.putExtra(ReturnSession.INPUT_TOKENS, candidate.inputTokens.intValue());
           data.putExtra(ReturnSession.OUTPUT_TOKENS, candidate.outputTokens.intValue());
         }
         setResult(RESULT_OK, data); finish();
       }).create();
   showConsent(d);
 }
 private String display(ReturnSession.Reply reply) {
   String extra = reply.inputTokens == null ? "" : String.format(Locale.ROOT,
       l("\n\nTokens: input %d · output %d", "\n\nالرموز: الإدخال %d · الإخراج %d"),
       reply.inputTokens, reply.outputTokens);
   return reply.text + extra;
 }
 private void showConsent(AlertDialog d) {
   consent = d;
   d.setOnDismissListener(closed -> { if (consent == closed) consent = null; });
   d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
   d.show();
   d.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
 }
 private TextView label(String s){TextView v=new TextView(this);v.setText(s);box.addView(v);return v;}
 private EditText field(String title,int max,int type){EditText e=new EditText(this);e.setHint(title);e.setContentDescription(title);e.setInputType(type|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);e.setSaveEnabled(false);e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});box.addView(e);return e;}
 private CredentialStore store() throws Exception {
     ProviderApi api = (ProviderApi)providers.getSelectedItem();
     return new CredentialStore(this, api, api.endpoint(host.getText().toString().trim(), model.getText().toString().trim()));
 }
 private void review(){
   if (!resumed || !send.isEnabled() || consent != null) return;
   forgetReply();
   final ProviderApi api = (ProviderApi) providers.getSelectedItem();
   final String modelId = model.getText().toString().trim();
   final boolean plan = planning.isChecked();
   final URI uri;
   try { uri = api.endpoint(host.getText().toString().trim(), modelId); }
   catch (IllegalArgumentException e) { result.setText(l("Check the HTTPS origin and model ID.", "تحقق من عنوان HTTPS ومعرّف النموذج.")); return; }
   final String t=token.getText().toString(), p=prompt.getText().toString();
   boolean validKey = api == ProviderApi.GATEWAY ? Scope.token(t) : t.matches("[!-~]{8,512}");
   if (!validKey || !Scope.prompt(p) || p.contains(t)) {
       result.setText(l("Check the credential and remove sensitive text.", "تحقق من بيانات الدخول وأزل المعلومات الحساسة.")); return;
   }
   String preview = api.label + " · " + uri.toASCIIString() + "\n" +
       (api == ProviderApi.GATEWAY ? "" : modelId + "\n") + "\n" + p;
   if (plan) preview += "\n\n" + ProviderApi.PLAN_INSTRUCTION;
   if (api == ProviderApi.LOCAL) preview += "\n" + l("Allow this private-network destination once.", "السماح لوجهة الشبكة الخاصة هذه مرة واحدة.");
   AlertDialog d=new AlertDialog.Builder(this).setTitle(l("Send once?","إرسال مرة واحدة؟"))
       .setMessage(preview).setNegativeButton(android.R.string.cancel,null)
       .setPositiveButton(l("Send","إرسال"),(a,b)->{
           if (!resumed || consent != a || !send.isEnabled()) return;
           if (rememberKey.isChecked()) {
               try { new CredentialStore(this, api, uri).save(t); }
               catch (Exception ex) { result.setText(l("Could not save credential. Request cancelled.", "تعذّر حفظ بيانات الدخول. أُلغي الطلب.")); return; }
           }
           request(api, uri, modelId, t, p, plan);
       }).create();
   showConsent(d);
 }
 private void request(ProviderApi api, URI uri, String modelId, String t, String p, boolean plan){
   final int g=++generation; send.setEnabled(false);token.setText("");result.setText(l("Waiting…","بانتظار الرد…"));
   handler.postDelayed(()->{if(generation==g){++generation;disconnect();send.setEnabled(true);result.setText(l("Timed out. Delivery is unknown; no automatic retry.","انتهت المهلة. حالة التسليم غير معلومة، ولن يُعاد الإرسال تلقائيًا."));}},25000);
   new Thread(()->{
    ReturnSession.Reply outcome;
    Call call=null;
    try {
      byte[] body = api.body(modelId, p, plan).toString().getBytes(StandardCharsets.UTF_8);
      call = ProviderTransport.prepare(api, uri, t, body);
      if (!connection.compareAndSet(null,call) || generation != g) throw new IOException();
      try (Response response = call.execute()) {
        if (response.code() != 200 || response.body() == null || response.body().contentType() == null ||
            !"application".equals(response.body().contentType().type()) ||
            !"json".equals(response.body().contentType().subtype())) throw new IOException();
        try (InputStream in = response.body().byteStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buf=new byte[2048]; int n;
            while ((n=in.read(buf)) != -1) {
                if (bytes.size()+n>65536) throw new IOException();
                bytes.write(buf,0,n);
            }
            byte[] data = bytes.toByteArray();
            outcome = api == ProviderApi.GATEWAY ? GatewayResponse.parse(data,t) :
                    api.reply(new JSONObject(new String(data,StandardCharsets.UTF_8)), t);
        }
      }
    } catch(Exception e) { outcome=null; }
    finally { if(call!=null) { connection.compareAndSet(call,null); call.cancel(); } }
    final ReturnSession.Reply verified=outcome;
    handler.post(()->{
      if(generation!=g || !resumed || isDestroyed()) return;
      ++generation;
      send.setEnabled(true);
      if (verified == null) {
        forgetReply();
        result.setText(l("No verified response. Check the gateway; do not assume a failed delivery.",
            "لا يوجد رد مؤكد. تحقق من البوابة؛ قد يكون الطلب وصل."));
      } else {
        result.setText(display(verified)); session.offer(verified);
        returnButton.setVisibility(session.preview(SystemClock.elapsedRealtime()) == null ? View.GONE : View.VISIBLE);
      }
    });
   },"manual-public-text").start();
 }
 private void disconnect(){Call c=connection.getAndSet(null);if(c!=null)c.cancel();}
 @Override protected void onResume(){super.onResume();resumed=true;}
 @Override protected void onPause(){
   resumed=false; session.close(); forgetReply();
   if(consent!=null){AlertDialog stale=consent;consent=null;stale.dismiss();}
   ++generation;disconnect();token.setText("");prompt.setText("");result.setText("");
   send.setEnabled(true);handler.removeCallbacksAndMessages(null);
   super.onPause();
 }
 @Override protected void onSaveInstanceState(Bundle state){/* Never persist form or response. */}
}
