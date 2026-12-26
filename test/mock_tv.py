"""A pretend Chromecast with Google TV. Uses the protocol definitions of the open-source androidtvremote2 project,
so it checks this app's messages independently of this app's own code."""
import re, sys, socket, threading, hashlib, json, time, select, os
REF = os.environ.get("ATVREMOTE2", os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "ref", "androidtvremote2"))
import importlib.util
def load(n):
    spec = importlib.util.spec_from_file_location(n, os.path.join(REF, "src", "androidtvremote2", f"{n}.py"))
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m); return m
polo, rm = load("polo_pb2"), load("remotemessage_pb2")
from OpenSSL import SSL, crypto
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography import x509
from cryptography.x509.oid import NameOID
from cryptography.hazmat.primitives import hashes, serialization
import datetime

tls = sys.argv[1] if len(sys.argv) > 1 else "1.3"
base = int(sys.argv[2]) if len(sys.argv) > 2 else 16466
key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
nm = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "atvremote/mock")])
now = datetime.datetime(2024, 1, 1)
cert = x509.CertificateBuilder().subject_name(nm).issuer_name(nm).public_key(key.public_key()).serial_number(7).not_valid_before(now).not_valid_after(now + datetime.timedelta(days=9999)).sign(key, hashes.SHA256())
paired = {}  # Like a real TV: one certificate per name, and pairing the same name again replaces it.
log = []
S = dict(box=None, on=True, app="com.google.android.apps.tv.launcherx", market_broken=True, refuse=[], ignore=[], report=True, text="", wakeup_works=True, store_page=None, drop=False, helper=False, hangup=False, helper_request="")
INSTALLED = {"stremio:": "com.stremio.one", "netflix:": "com.netflix.ninja", "vnd.youtube:": "org.smarttube.beta", "https://www.youtube.com": "android"}
conns = []

def ctx(check):
    c = SSL.Context(SSL.TLS_SERVER_METHOD)
    v = SSL.TLS1_3_VERSION if tls == "1.3" else SSL.TLS1_2_VERSION
    c.set_min_proto_version(v); c.set_max_proto_version(v)
    c.use_privatekey(crypto.PKey.from_cryptography_key(key)); c.use_certificate(crypto.X509.from_cryptography(cert))
    fp = lambda x: x.digest("sha256")
    c.set_verify(SSL.VERIFY_PEER | SSL.VERIFY_FAIL_IF_NO_PEER_CERT, (lambda conn, x, e, d, ok: (not check) or fp(x) in paired.values()))
    c.set_session_cache_mode(SSL.SESS_CACHE_OFF)
    return c

class Conn:
    def __init__(s, c): s.c = c; s.buf = b""; s.lock = threading.Lock()
    def send(s, m):
        d = m.SerializeToString(); n = len(d); o = b""
        while True:
            b = n & 127; n >>= 7
            o += bytes([b | (128 if n else 0)])
            if not n: break
        with s.lock: s.c.sendall(o + d)
    def recv(s, cls, timeout=30):
        end = time.time() + timeout
        while True:
            n = shift = 0
            for i, b in enumerate(s.buf):
                n |= (b & 127) << shift; shift += 7
                if not b & 128:
                    if len(s.buf) >= i + 1 + n:
                        m = cls(); m.ParseFromString(s.buf[i+1:i+1+n]); s.buf = s.buf[i+1+n:]; return m
                    break
            s.c.settimeout  # noqa
            s.buf += s.c.recv(65536)

def outer(**k):
    m = polo.OuterMessage(); m.protocol_version = 2; m.status = 200; return m

def ints(cert_):
    n = cert_.to_cryptography().public_key().public_numbers()
    f = lambda v: v.to_bytes((v.bit_length() + 7) // 8, "big")
    return f(n.n) + f(n.e)

def pairing(raw):
    c = SSL.Connection(ctx(False), raw); c.set_accept_state(); c.do_handshake(); k = Conn(c)
    peer = c.get_peer_certificate()
    m = k.recv(polo.OuterMessage); assert m.IsInitialized() and m.pairing_request.service_name == "atvremote", m
    log.append("pair-request:" + m.pairing_request.client_name)
    r = outer(); r.pairing_request_ack.server_name = "Mock TV"; k.send(r)
    m = k.recv(polo.OuterMessage); o = m.options
    assert o.preferred_role == 1 and o.input_encodings[0].type == 3 and o.input_encodings[0].symbol_length == 6, m
    r = outer(); e = r.options.output_encodings.add(); e.type = 3; e.symbol_length = 6; r.options.preferred_role = 2; k.send(r)
    m = k.recv(polo.OuterMessage); assert m.configuration.client_role == 1 and m.configuration.encoding.type == 3, m
    nonce = os.urandom(2)
    h = hashlib.sha256(ints(peer) + ints(crypto.X509.from_cryptography(cert)) + nonce).digest()
    S["code"] = (h[:1] + nonce).hex().upper()
    r = outer(); r.configuration_ack.SetInParent(); k.send(r)
    m = k.recv(polo.OuterMessage)
    r = outer()
    if m.secret.secret == h:
        paired[peer.get_subject().CN] = peer.digest("sha256"); r.secret_ack.secret = h; log.append("paired")
    else: r.status = 402; log.append("bad-secret")
    k.send(r); time.sleep(.2); c.shutdown()

def report(k):
    if not S["report"]: return
    m = rm.RemoteMessage(); a = m.remote_ime_key_inject.app_info; a.app_package = S["app"]
    b = S["box"]
    if b:
        a.counter = b["id"]; a.int2 = b.get("type", 1); a.label = b.get("hint", "")
        status(m.remote_ime_key_inject.text_field_status)
    k.send(m)
    m = rm.RemoteMessage(); e = m.remote_ime_batch_edit; e.SetInParent()
    if b and b.get("shown", True): e.ime_counter = 1; e.field_counter = 3
    k.send(m)

def status(t):
    """The text box as the TV reports it. S["box"]: id, text, and the test's settings for how the TV behaves."""
    b = S["box"]; b["n"] = b.get("n", 60) + 1; t.counter_field = b["n"]
    t.value = "\u2022" * len(b["text"]) if b.get("dots") else b["text"]; t.start = t.end = len(b["text"]); t.int5 = 1

def changed(k):
    if S["box"].get("silent"): return
    def go():
        time.sleep(.03); m = rm.RemoteMessage()
        with textlock:
            if not S["box"]: return
            status(m.remote_ime_show_request.remote_text_field_status)
        for c in list(conns):
            try: c.send(m)
            except Exception: pass
    threading.Thread(target=go, daemon=True).start()
textlock = threading.RLock()

def openapp(k, pkg, delay=.15):
    def go():
        time.sleep(delay); S["app"] = pkg; report(k)
    threading.Thread(target=go, daemon=True).start()

def remote(raw):
    c = SSL.Connection(ctx(True), raw); c.set_accept_state()
    try: c.do_handshake()
    except SSL.Error: log.append("rejected"); raw.close(); return
    k = Conn(c); conns.append(k)
    m = rm.RemoteMessage(); m.remote_configure.code1 = 639; m.remote_configure.device_info.model = "Chromecast"; m.remote_configure.device_info.vendor = "Google"; k.send(m)
    m = k.recv(rm.RemoteMessage); assert m.HasField("remote_configure") and m.remote_configure.device_info.package_name == "atvremote", m
    S["features"] = m.remote_configure.code1
    m = rm.RemoteMessage(); m.remote_set_active.SetInParent(); k.send(m)
    m = k.recv(rm.RemoteMessage); assert m.remote_set_active.active == S["features"], m
    def start():
        m = rm.RemoteMessage(); m.remote_start.started = S["on"]; k.send(m)
    start()
    m = rm.RemoteMessage(); v = m.remote_set_volume_level; v.volume_max = 100; v.volume_level = 30; k.send(m)
    report(k)
    def ping():
        i = 0
        while k in conns:
            time.sleep(1); i += 1
            try: m = rm.RemoteMessage(); m.remote_ping_request.val1 = i; k.send(m)
            except Exception: return
    threading.Thread(target=ping, daemon=True).start()
    while True:
        m = k.recv(rm.RemoteMessage); w = m.WhichOneof("x") if False else [f.name for f, _ in m.ListFields()][0]
        if w == "remote_ping_response": S["pong"] = m.remote_ping_response.val1; continue
        if w == "remote_key_inject":
            kc = m.remote_key_inject.key_code; log.append(f"key:{kc}:{m.remote_key_inject.direction}")
            how = m.remote_key_inject.direction
            # A pointer, as in Downloader or TV Bro, starts with key down and stops with key up. SHORT is both at the same moment.
            if 19 <= kc <= 22:
                if how == 1: S.setdefault("down", {}).setdefault(kc, time.time())
                elif how == 2 and kc in S.get("down", {}): S["moved"] = S.get("moved", 0) + int(1000 * (time.time() - S["down"].pop(kc)))
            if not S["on"] and (kc == 26 or (kc == 224 and S["wakeup_works"])): S["on"] = True; time.sleep(.1); start()
            elif kc == 67 and S["box"]:
                with textlock: S["box"]["text"] = S["box"]["text"][:-1]
                changed(k)
            elif kc == 26: S["on"] = False; start()
            elif kc == 3: openapp(k, "com.google.android.apps.tv.launcherx", 0)
            elif kc == 23 and S["app"] == "com.android.vending" and S["store_page"]: openapp(k, S["store_page"]); S["store_page"] = None
        elif w == "remote_ime_batch_edit":
            b = m.remote_ime_batch_edit; e = b.edit_info[0].text_field_status; box = S["box"]
            if b.ime_counter == 0: S["text"] += e.value; log.append("text:" + e.value)
            elif not box or b.ime_counter != box["id"]: log.append("ignored:" + e.value)
            else:
                with textlock:
                    # setComposingRegion(start, end) and commitText: equal ends mean "at the cursor", which is at the end here.
                    t = box["text"]; a, z = min(e.start, len(t)), min(e.end, len(t))
                    t = t[:a] + e.value + t[z:] if e.start != e.end and not box.get("insert_only") else t + e.value
                    if box.get("digits"): t = "".join(c for c in t if c.isdigit())
                    box["text"] = t; log.append(f"edit:{e.start}:{e.end}:{e.value}")
                changed(k)
        elif w == "remote_app_link_launch_request":
            u = m.remote_app_link_launch_request.app_link; log.append("link:" + u)
            # Like SmartTube's own IntentExtractor.isRootUrl
            if u.startswith("vnd.youtube") and not u.endswith((".com/", ".com")) and not re.match(r"vnd\.youtube://([\w-]{11}(\?t=\d+)?|www\.youtube\.com/(playlist\?list=[\w-]+|@\S+|channel/UC[\w-]+))$", u): log.append("toast:Can't process intent " + u)
            if u.startswith("https://www.youtube"): log.append("browser-chooser")
            if any(u.startswith(x) for x in S["ignore"]): continue
            if u.startswith("tapremotetv://") and S["helper"]:
                if u.startswith("tapremotetv://open?app="):
                    openapp(k, "app.tapremote", 0.02); openapp(k, u.split("app=")[1])
                else: S["helper_request"] = u; openapp(k, "app.tapremote", 0.02)
                continue
            pk = next((p for s, p in INSTALLED.items() if u.startswith(s)), None)
            if u.startswith("market://launch"):
                pk = None if S["market_broken"] else u.split("id=")[1]
                if not pk: continue
            if u.startswith("market://details"): S["store_page"] = u.split("id=")[1]; pk = "com.android.vending"
            if not pk or any(u.startswith(x) for x in S["refuse"]):
                if S["hangup"]: raw.shutdown(2); return
                r = rm.RemoteMessage(); r.remote_error.value = True; r.remote_error.message.CopyFrom(m); k.send(r)
            else: openapp(k, pk)
        else: log.append("other:" + w)

def serve(port, fn):
    s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(("127.0.0.1", port)); s.listen(8)
    while True:
        raw, _ = s.accept()
        def run(raw=raw):
            try: fn(raw)
            except (SSL.Error, OSError): pass
            except AssertionError as e: log.append("ASSERT:" + repr(e))
            finally:
                for k in list(conns):
                    if k.c._socket is raw: conns.remove(k)
        threading.Thread(target=run, daemon=True).start()

def control():
    """Line-based control port for the tests: a JSON dict updates the state, the reply is state plus log."""
    s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(("127.0.0.1", base + 9)); s.listen(8)
    while True:
        c, _ = s.accept(); d = json.loads(c.makefile().readline() or "{}")
        if d.pop("clear", 0): log.clear()
        if d.pop("forget", 0): paired.clear()
        if d.pop("drop", 0):
            for k in list(conns): k.c._socket.shutdown(2)
        S.update(d)
        if "box" in d:
            for k in list(conns):
                try: report(k)
                except Exception: pass  # A phone that has just been cut off.
        if "tvtypes" in d:
            with textlock: S["box"]["text"] = d["tvtypes"]
            changed(None)
        c.sendall((json.dumps(dict(S, log=log)) + "\n").encode()); c.close()

for a in ((base, remote), (base + 1, pairing)): threading.Thread(target=serve, args=a, daemon=True).start()
print("ready", flush=True); control()
