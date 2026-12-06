import http.client, json, threading, time, unittest
from server import BoundedLoopbackServer, make_handler, single_fields
class GatewayTest(unittest.TestCase):
    def setUp(self):
        self.calls=[]
        def upstream(body):
            self.calls.append(body)
            return {"status":"completed","output":[{"type":"message","role":"assistant","content":[{"type":"output_text","text":"answer"}]}],"usage":{"input_tokens":3,"output_tokens":2}}
        self.s=BoundedLoopbackServer(("127.0.0.1",0),make_handler("unused","z"*32,"example",time.time()+15,upstream))
        threading.Thread(target=self.s.serve_forever, daemon=True).start()
    def tearDown(self):
        self.s.shutdown();self.s.server_close()
    def post(self, payload, token=None, path="/v1/public-text"):
        c=http.client.HTTPConnection("127.0.0.1",self.s.server_port,timeout=3)
        try:
            c.request("POST",path,json.dumps(payload),{"Authorization":"Bearer "+(token or "z"*32),"Content-Type":"application/json"})
            r=c.getresponse();return r.status,json.loads(r.read())
        finally:c.close()
    def test_success(self):
        code,body=self.post({"text":"مرحبا"})
        self.assertEqual((200,"answer",3),(code,body["text"],body["usage"]["input_tokens"]))
        self.assertEqual(self.calls,[{"model":"example","input":"مرحبا","store":False,"max_output_tokens":350}])
    def test_plan_requests_are_bounded_and_typed(self):
        self.assertEqual(400, self.post({"text": "x", "plan": "true"})[0])
        self.assertEqual(200, self.post({"text": "x", "plan": True})[0])
        self.assertIn("instructions", self.calls[0])
        self.assertEqual(1, len(self.calls))

    def test_per_token_budget(self):
        for _ in range(20): self.assertEqual(200,self.post({"text":"x"})[0])
        self.assertEqual(429,self.post({"text":"x"})[0])
        self.assertEqual(20,len(self.calls))
    def test_sensitive_text_is_not_sent_upstream(self):
        for sample in ("verification code: 123456", "رمز التحقق: 123456", "رمز التحقق: ١٢٣٤٥٦", "sk-proj-" + "x"*30):
            self.assertEqual(400,self.post({"text":sample})[0])
        self.assertFalse(self.calls)

    def test_rejects_duplicate_structured_fields_and_nonlocal_listeners(self):
        with self.assertRaises(ValueError): single_fields([("text","one"),("text","two")])
        with self.assertRaises(ValueError): BoundedLoopbackServer(("0.0.0.0",0), None)

    def test_denials(self):
        self.assertEqual(401,self.post({"text":"x"},"wrong")[0])
        self.assertEqual(400,self.post({"text":"x","tools":[]})[0])
        self.assertEqual(400,self.post({"text":"a"*2001})[0])
        self.assertEqual(404,self.post({"text":"x"},path="/v1/responses")[0])
        self.assertFalse(self.calls)
if __name__=="__main__":unittest.main()
