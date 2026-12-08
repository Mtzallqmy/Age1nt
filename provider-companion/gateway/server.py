"""MA public-text gateway. Use a configured TLS proxy in front; never bind publicly."""
import hashlib
import hmac
import http.client
import json
import os
import re
import socket
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

LIMIT = 16384
SECRET = re.compile(
    r"-----BEGIN [A-Z0-9 ]{0,45}PRIVATE KEY-----|\b(?:sk-|gh[pousr]_|github_pat_)[A-Za-z0-9_-]{18,}"
    r"|\b(?:AKIA|ASIA)[A-Z0-9]{16}\b|\bbearer[ \t]+[A-Za-z0-9._~-]{18,}"
    r"|(?:\botp\b|verification code|one.time code|رمز التحقق)[ \t:=#-]{0,8}[0-9٠-٩۰-۹]{4,8}(?![0-9٠-٩۰-۹])",
    re.IGNORECASE,
)


class BoundedLoopbackServer(ThreadingHTTPServer):
    """Limit accepted work before creating any worker and apply an absolute connection age."""
    request_queue_size = 8
    daemon_threads = True

    def __init__(self, address, handler):
        if address[0] != "127.0.0.1":
            raise ValueError("the gateway binds only to IPv4 loopback")
        self.slots = threading.BoundedSemaphore(4)
        super().__init__(address, handler)

    def process_request(self, request, address):
        if not self.slots.acquire(blocking=False):
            self.shutdown_request(request)
            return
        try:
            super().process_request(request, address)
        except BaseException:
            self.slots.release()
            raise

    def process_request_thread(self, request, address):
        timer = threading.Timer(28, self.shutdown_socket, (request,))
        timer.daemon = True
        try:
            timer.start()
            super().process_request_thread(request, address)
        finally:
            timer.cancel()
            self.slots.release()

    @staticmethod
    def shutdown_socket(request):
        try:
            request.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass

    def handle_error(self, request, client_address):
        # Do not print request context, exception details or addresses.
        pass


def single_fields(pairs):
    out = {}
    for k, v in pairs:
        if k in out:
            raise ValueError("duplicated request field")
        out[k] = v
    return out

def run(payload, model, invoke):
    if (type(payload) is not dict or set(payload) not in ({"text"}, {"text", "plan"})
            or type(payload.get("plan", False)) is not bool):
        raise ValueError("invalid fields")
    t = payload["text"]
    if not isinstance(t, str) or not t.strip() or len(t.encode("utf-16-le")) // 2 > 2000 or SECRET.search(t):
        raise ValueError("invalid text")
    params = {"model": model, "input": t, "max_output_tokens": 350, "store": False}
    if payload.get("plan"):
        params["instructions"] = (
            'Suggest a JSON object with a single steps array of one to five actions. '
            'Use only {"research":"public HTTPS URL"}, {"note":"single line up to 500 characters"}, {"focus":seconds from 1 to 120}, '
            'or {"wifi_settings":true} as the final step. Return plain text if the goal is unsupported. '
            'A suggestion is always subject to device validation and user approval.'
        )
    reply = invoke(params)
    if type(reply) is not dict or reply.get("status") != "completed":
        raise RuntimeError("unverified response")
    # Never relay tools, reasoning, annotations or raw service errors.
    parts = [c["text"] for m in reply.get("output", []) if m.get("type") == "message"
             and m.get("role") == "assistant" for c in m.get("content", [])
             if c.get("type") == "output_text" and isinstance(c.get("text"), str)]
    result = "\n".join(parts)
    if not result or len(result.encode("utf-16-le")) // 2 > 6000:
        raise RuntimeError("missing or oversized reply")
    out = {"text": result}
    u = reply.get("usage")
    if isinstance(u, dict) and all(type(u.get(k)) is int and 0 <= u[k] < 2**31 for k in ("input_tokens","output_tokens")):
        out["usage"] = {k: u[k] for k in ("input_tokens","output_tokens")}
    return out

def make_handler(key, token, model, expires, invoke=None):
    if not re.fullmatch(r"[A-Za-z0-9_-]{32,128}", token) or token.startswith("sk-") or not key or not model or not time.time()<expires<=time.time()+3600:
        raise ValueError("set independent gateway token, model, key and expiry within 1h")
    expected = hashlib.sha256(("Bearer "+token).encode()).digest()
    lock = threading.Lock()
    budget = [20]  # per process/token, including failed upstream requests
    def call(body):
        c = http.client.HTTPSConnection("api.openai.com", timeout=10)
        deadline = time.monotonic()+15
        timer = None
        try:
            c.connect()
            sock = c.sock
            def stop_read():
                try: sock.shutdown(socket.SHUT_RDWR)
                except OSError: pass
            remaining = deadline-time.monotonic()
            if remaining <= 0: raise TimeoutError()
            timer = threading.Timer(remaining, stop_read)
            timer.daemon = True
            timer.start()
            c.request("POST", "/v1/responses", json.dumps(body).encode(), {"Authorization":"Bearer "+key,"Content-Type":"application/json","Accept-Encoding":"identity"})
            r = c.getresponse()
            if r.status != 200:
                raise RuntimeError("upstream rejected")
            data = r.read(65537)
            if len(data)>65536:
                raise RuntimeError("too large")
            return json.loads(data)
        finally:
            if timer is not None: timer.cancel()
            c.close()
    class Handler(BaseHTTPRequestHandler):
        def setup(self):
            super().setup()
            self.connection.settimeout(5)
        def log_message(self,*args):
            pass
        def send_error(self,code,message=None,explain=None):
            self.answer(code, {})
        def answer(self,code,obj):
            b = json.dumps(obj,ensure_ascii=False).encode()
            self.send_response(code)
            self.send_header("Content-Type","application/json; charset=utf-8")
            self.send_header("Cache-Control","no-store")
            self.send_header("Content-Length",str(len(b)))
            self.end_headers()
            self.wfile.write(b)
        def do_POST(self):
            if self.path != "/v1/public-text": return self.answer(404,{})
            if time.time()>=expires or self.headers.get_all("Authorization") is None or len(self.headers.get_all("Authorization"))!=1 or not hmac.compare_digest(expected,hashlib.sha256(self.headers["Authorization"].encode()).digest()): return self.answer(401,{})
            if self.headers.get_content_type()!="application/json" or self.headers.get("Transfer-Encoding") or self.headers.get("Content-Encoding"): return self.answer(415,{})
            sizes = self.headers.get_all("Content-Length", [])
            if len(sizes)!=1 or not re.fullmatch(r"[0-9]{1,5}",sizes[0]) or not 1<=int(sizes[0])<=LIMIT:return self.answer(413,{})
            if not lock.acquire(False):return self.answer(429,{})
            try:
                body = self.rfile.read(int(sizes[0]))
                if len(body)!=int(sizes[0]): return self.answer(400,{})
                payload=json.loads(body.decode("utf-8"), object_pairs_hook=single_fields)
                def bounded(params):
                    if time.time()>=expires: raise PermissionError()
                    if budget[0]<=0: raise OverflowError()
                    budget[0]-=1
                    return (invoke or call)(params)
                obj=run(payload,model,bounded)
            except PermissionError:
                return self.answer(401,{})
            except OverflowError:
                return self.answer(429,{})
            except (UnicodeError, ValueError, RecursionError):
                return self.answer(400,{})
            except Exception:
                return self.answer(502,{})
            finally:
                lock.release()
            return self.answer(200,obj)
    return Handler

if __name__ == "__main__":
    h=make_handler(os.environ["OPENAI_API_KEY"],os.environ["MA_GATEWAY_TOKEN"],os.environ["MA_MODEL"],int(os.environ["MA_GATEWAY_EXPIRES"]))
    BoundedLoopbackServer(("127.0.0.1",8765),h).serve_forever()
