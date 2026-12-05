#!/usr/bin/env python3
"""Server di Horizon Account (Horizon Workspace).

Solo libreria standard di Python e SQLite. Tiene gli account, i dispositivi collegati (PC, iPhone,
Apple Watch), il catalogo che ogni PC pubblica e inoltra ai PC le richieste firmate dei dispositivi
quando non sono nella stessa rete (il PC le prende con una richiesta lunga, quindi non serve aprire
porte sul router di casa).

Il server non può far eseguire nulla da solo: il PC accetta solo richieste firmate con la chiave del
dispositivo, solo da dispositivi approvati sul PC e solo per azioni pubblicate.

Avvio:  python3 horizon_account.py --port 8080 --db /dati/account.db
In Internet mettilo dietro un proxy HTTPS (es. Caddy, vedi README): le password viaggiano nelle richieste.
"""
import argparse
import base64
import hashlib
import hmac
import json
import os
import re
import secrets
import sqlite3
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

VERSION = "0.1.0"
MAX_BODY = 256 * 1024
PBKDF2_ROUNDS = 310_000
TOKEN_DAYS = 365
COMMAND_TTL = 30          # secondi entro cui il PC deve prendere una richiesta
ONLINE_WINDOW = 70        # il PC è "in linea" se si è fatto sentire negli ultimi 70 s
EMAIL_RE = re.compile(r"^[^@\s]{1,64}@[^@\s]{1,190}\.[^@\s]{2,}$")

SCHEMA = """
CREATE TABLE IF NOT EXISTS users (id TEXT PRIMARY KEY, email TEXT UNIQUE NOT NULL, pw TEXT NOT NULL, created INTEGER);
CREATE TABLE IF NOT EXISTS devices (id TEXT PRIMARY KEY, user_id TEXT NOT NULL, name TEXT, kind TEXT,
    token_hash TEXT UNIQUE, created INTEGER, last_seen INTEGER, expires INTEGER);
CREATE TABLE IF NOT EXISTS pcs (id TEXT PRIMARY KEY, user_id TEXT NOT NULL, device_id TEXT UNIQUE, name TEXT,
    secret TEXT NOT NULL, catalog TEXT, lan TEXT, updated INTEGER, last_poll INTEGER);
"""


class ApiError(Exception):
    def __init__(self, status, code, message=""):
        super().__init__(code)
        self.status, self.code, self.message = status, code, message or code


def now():
    return int(time.time())


def hash_pw(pw, salt=None):
    salt = salt or secrets.token_bytes(16)
    dk = hashlib.pbkdf2_hmac("sha256", pw.encode(), salt, PBKDF2_ROUNDS)
    return f"pbkdf2_sha256${PBKDF2_ROUNDS}${base64.b64encode(salt).decode()}${base64.b64encode(dk).decode()}"


def check_pw(pw, stored):
    try:
        _, rounds, salt, dk = stored.split("$")
        got = hashlib.pbkdf2_hmac("sha256", pw.encode(), base64.b64decode(salt), int(rounds))
        return hmac.compare_digest(got, base64.b64decode(dk))
    except (ValueError, TypeError):
        return False


def token_hash(t):
    return hashlib.sha256(t.encode()).hexdigest()


def lan_key(pc_secret_b64, device_id):
    """Stessa formula del PC (hwcrypto.account_lan_key)."""
    return hmac.new(base64.b64decode(pc_secret_b64), b"lan-key:" + device_id.encode(), hashlib.sha256).digest()


class RateLimit:
    """Al massimo n tentativi per chiave in una finestra (contro chi prova le password)."""

    def __init__(self, n, window):
        self.n, self.window, self.hits, self.lock = n, window, {}, threading.Lock()

    def check(self, key):
        t = time.time()
        with self.lock:
            h = [x for x in self.hits.get(key, []) if t - x < self.window]
            if len(h) >= self.n:
                self.hits[key] = h
                raise ApiError(429, "too_many_attempts", "troppi tentativi, riprova tra qualche minuto")
            h.append(t)
            self.hits[key] = h
            if len(self.hits) > 10000:
                self.hits = {k: v for k, v in self.hits.items() if v and t - v[-1] < self.window}


class Relay:
    """Richieste in attesa per ogni PC e risposte in attesa per ogni dispositivo (in memoria)."""

    def __init__(self):
        self.cond = threading.Condition()
        self.queues = {}      # pc_id -> [command]
        self.commands = {}    # command_id -> {pc_id, device_id, request, created, status, result}

    def submit(self, pc_id, device_id, request):
        cid = secrets.token_urlsafe(12)
        with self.cond:
            self._expire()
            cmd = {"id": cid, "pc_id": pc_id, "device_id": device_id, "request": request,
                   "created": time.time(), "status": "queued", "result": None}
            self.commands[cid] = cmd
            self.queues.setdefault(pc_id, []).append(cmd)
            self.cond.notify_all()
        return cid

    def event(self, pc_id, name):
        """Avviso per il PC (es. l'elenco dei dispositivi è cambiato): arriva con la prossima richiesta lunga."""
        with self.cond:
            q = self.queues.setdefault(pc_id, [])
            if not any(c.get("event") == name for c in q):
                q.append({"id": "", "event": name, "created": time.time()})
            self.cond.notify_all()

    def next_for(self, pc_id, wait):
        end = time.time() + wait
        with self.cond:
            while True:
                q = self.queues.get(pc_id, [])
                while q:
                    cmd = q.pop(0)
                    if time.time() - cmd["created"] <= COMMAND_TTL:
                        if cmd.get("event"):
                            return cmd
                        cmd["status"] = "delivered"
                        return cmd
                left = end - time.time()
                if left <= 0:
                    return None
                self.cond.wait(left)

    def complete(self, cid, pc_id, result):
        with self.cond:
            cmd = self.commands.get(cid)
            if not cmd or cmd["pc_id"] != pc_id:
                raise ApiError(404, "unknown_command")
            cmd["status"], cmd["result"] = "done", result
            self.cond.notify_all()

    def wait_result(self, cid, device_id, wait):
        end = time.time() + wait
        with self.cond:
            cmd = self.commands.get(cid)
            if not cmd or cmd["device_id"] != device_id:
                raise ApiError(404, "unknown_command")
            while cmd["status"] != "done":
                left = end - time.time()
                if left <= 0 or time.time() - cmd["created"] > COMMAND_TTL + 30:
                    break
                self.cond.wait(left)
            return cmd

    def _expire(self):
        t = time.time()
        self.commands = {k: c for k, c in self.commands.items() if t - c["created"] < 300}


class Server:
    def __init__(self, db_path):
        self.db_path = db_path
        self.local = threading.local()
        self.relay = Relay()
        self.login_limit = RateLimit(10, 600)
        self.register_limit = RateLimit(5, 3600)
        with self.db() as c:
            c.executescript(SCHEMA)

    def db(self):
        c = getattr(self.local, "c", None)
        if c is None:
            c = sqlite3.connect(self.db_path, timeout=10, isolation_level=None)
            c.row_factory = sqlite3.Row
            c.execute("PRAGMA journal_mode=WAL")
            c.execute("PRAGMA foreign_keys=ON")
            self.local.c = c
        return c

    # ---------- autenticazione ----------

    def auth(self, headers):
        h = headers.get("Authorization", "")
        if not h.startswith("Bearer "):
            raise ApiError(401, "unauthorized", "accedi a Horizon Account")
        row = self.db().execute("SELECT * FROM devices WHERE token_hash=?", (token_hash(h[7:].strip()),)).fetchone()
        if not row or row["expires"] < now():
            raise ApiError(401, "unauthorized", "accesso scaduto: accedi di nuovo")
        if now() - (row["last_seen"] or 0) > 60:
            self.db().execute("UPDATE devices SET last_seen=? WHERE id=?", (now(), row["id"]))
        return row

    def register(self, b, ip):
        self.register_limit.check(ip)
        email = str(b.get("email", "")).strip().lower()
        pw = str(b.get("password", ""))
        if not EMAIL_RE.match(email):
            raise ApiError(400, "bad_email", "indirizzo email non valido")
        if len(pw) < 8 or len(pw) > 200:
            raise ApiError(400, "weak_password", "la password deve avere almeno 8 caratteri")
        try:
            self.db().execute("INSERT INTO users VALUES (?,?,?,?)", ("u-" + secrets.token_hex(8), email, hash_pw(pw), now()))
        except sqlite3.IntegrityError:
            raise ApiError(409, "email_taken", "esiste già un account con questa email")
        return 201, {"ok": True}

    def login(self, b, ip):
        email = str(b.get("email", "")).strip().lower()
        self.login_limit.check(ip)
        self.login_limit.check("email:" + email)
        u = self.db().execute("SELECT * FROM users WHERE email=?", (email,)).fetchone()
        if not u or not check_pw(str(b.get("password", "")), u["pw"]):
            raise ApiError(401, "bad_credentials", "email o password sbagliate")
        dev = b.get("device") or {}
        kind = dev.get("kind") if dev.get("kind") in ("pc", "phone", "watch", "tablet") else "phone"
        name = str(dev.get("name", "")).strip()[:60] or {"pc": "PC", "watch": "Apple Watch"}.get(kind, "iPhone")
        token = secrets.token_urlsafe(32)
        did = "d-" + secrets.token_hex(8)
        self.db().execute("INSERT INTO devices VALUES (?,?,?,?,?,?,?,?)",
                          (did, u["id"], name, kind, token_hash(token), now(), now(), now() + TOKEN_DAYS * 86400))
        self.devices_changed(u["id"])
        return 200, {"token": token, "device_id": did, "account": {"email": u["email"]}}

    # ---------- account ----------

    def account(self, dev):
        c = self.db()
        u = c.execute("SELECT email FROM users WHERE id=?", (dev["user_id"],)).fetchone()
        devices = [{"id": r["id"], "name": r["name"], "kind": r["kind"], "created": r["created"],
                    "last_seen": r["last_seen"], "this": r["id"] == dev["id"]}
                   for r in c.execute("SELECT * FROM devices WHERE user_id=? ORDER BY created", (dev["user_id"],))]
        return 200, {"email": u["email"], "devices": devices}

    def delete_device(self, dev, did):
        c = self.db()
        r = c.execute("SELECT * FROM devices WHERE id=? AND user_id=?", (did, dev["user_id"])).fetchone()
        if not r:
            raise ApiError(404, "unknown_device")
        c.execute("DELETE FROM pcs WHERE device_id=?", (did,))
        c.execute("DELETE FROM devices WHERE id=?", (did,))
        self.devices_changed(dev["user_id"])
        return 200, {"ok": True}

    def devices_changed(self, user_id):
        for pc in self.db().execute("SELECT id FROM pcs WHERE user_id=?", (user_id,)):
            self.relay.event(pc["id"], "devices_changed")

    def delete_account(self, dev, b):
        c = self.db()
        u = c.execute("SELECT * FROM users WHERE id=?", (dev["user_id"],)).fetchone()
        if not check_pw(str(b.get("password", "")), u["pw"]):
            raise ApiError(401, "bad_credentials", "password sbagliata")
        c.execute("DELETE FROM pcs WHERE user_id=?", (u["id"],))
        c.execute("DELETE FROM devices WHERE user_id=?", (u["id"],))
        c.execute("DELETE FROM users WHERE id=?", (u["id"],))
        return 200, {"ok": True}

    # ---------- PC ----------

    def _own_pc(self, dev, pc_id):
        pc = self.db().execute("SELECT * FROM pcs WHERE id=? AND user_id=?", (pc_id, dev["user_id"])).fetchone()
        if not pc:
            raise ApiError(404, "unknown_pc", "PC non trovato nell'account")
        return pc

    def _pc_device(self, dev, pc_id):
        pc = self._own_pc(dev, pc_id)
        if pc["device_id"] != dev["id"]:
            raise ApiError(403, "not_this_pc")
        return pc

    def register_pc(self, dev, b):
        if dev["kind"] != "pc":
            raise ApiError(403, "not_a_pc")
        c = self.db()
        pc = c.execute("SELECT * FROM pcs WHERE device_id=?", (dev["id"],)).fetchone()
        name = str(b.get("name", "")).strip()[:60] or dev["name"]
        if pc:  # il PC ha perso il segreto: ne riceve uno nuovo (le chiavi dei telefoni cambiano)
            secret = base64.b64encode(secrets.token_bytes(32)).decode()
            c.execute("UPDATE pcs SET secret=?, name=? WHERE id=?", (secret, name, pc["id"]))
            return 200, {"pc_id": pc["id"], "pc_secret": secret}
        pid = "pc-" + secrets.token_hex(8)
        secret = base64.b64encode(secrets.token_bytes(32)).decode()
        c.execute("INSERT INTO pcs VALUES (?,?,?,?,?,?,?,?,?)",
                  (pid, dev["user_id"], dev["id"], name, secret, "{}", "{}", now(), now()))
        return 201, {"pc_id": pid, "pc_secret": secret}

    def pc_state(self, dev, pc_id, b):
        self._pc_device(dev, pc_id)
        catalog = b.get("catalog") if isinstance(b.get("catalog"), dict) else {}
        lan = b.get("lan") if isinstance(b.get("lan"), dict) else {}
        name = str(b.get("name", "")).strip()[:60]
        self.db().execute("UPDATE pcs SET catalog=?, lan=?, name=COALESCE(NULLIF(?,''),name), updated=?, last_poll=? "
                          "WHERE id=?", (json.dumps(catalog), json.dumps(lan), name, now(), now(), pc_id))
        return 200, {"ok": True}

    def pc_devices(self, dev, pc_id):
        pc = self._pc_device(dev, pc_id)
        rows = self.db().execute("SELECT id, name, kind FROM devices WHERE user_id=? AND kind != 'pc'", (pc["user_id"],))
        return 200, {"devices": [dict(r) for r in rows]}

    def list_pcs(self, dev):
        out = []
        for pc in self.db().execute("SELECT * FROM pcs WHERE user_id=? ORDER BY name", (dev["user_id"],)):
            item = {"id": pc["id"], "name": pc["name"], "online": now() - (pc["last_poll"] or 0) < ONLINE_WINDOW,
                    "updated": pc["updated"], "catalog": json.loads(pc["catalog"] or "{}"),
                    "lan": json.loads(pc["lan"] or "{}")}
            if dev["kind"] != "pc":
                item["lan_key"] = base64.b64encode(lan_key(pc["secret"], dev["id"])).decode()
                item["device_id"] = dev["id"]
            out.append(item)
        return 200, {"pcs": out}

    # ---------- inoltro delle richieste ----------

    def submit_command(self, dev, pc_id, b):
        self._own_pc(dev, pc_id)
        req = b.get("request")
        if not isinstance(req, dict) or not str(req.get("path", "")).startswith("/v1/"):
            raise ApiError(400, "bad_request")
        clean = {"method": str(req.get("method", "GET"))[:8], "path": str(req["path"])[:200],
                 "headers": {k: str(v)[:200] for k, v in (req.get("headers") or {}).items() if k.startswith("X-HW-")},
                 "body": str(req.get("body", ""))[:MAX_BODY]}
        return 202, {"command_id": self.relay.submit(pc_id, dev["id"], clean)}

    def next_command(self, dev, pc_id, wait):
        self._pc_device(dev, pc_id)
        self.db().execute("UPDATE pcs SET last_poll=? WHERE id=?", (now(), pc_id))
        cmd = self.relay.next_for(pc_id, max(0, min(wait, 30)))
        if not cmd:
            return 200, {"command": None}
        if cmd.get("event"):
            return 200, {"command": None, "event": cmd["event"]}
        return 200, {"command": {"id": cmd["id"], "request": cmd["request"]}}

    def command_result(self, dev, cid, b):
        pc = self.db().execute("SELECT id FROM pcs WHERE device_id=?", (dev["id"],)).fetchone()
        if not pc:
            raise ApiError(403, "not_a_pc")
        self.relay.complete(cid, pc["id"], {"status": int(b.get("status", 500)), "body": b.get("body")})
        return 200, {"ok": True}

    def get_command(self, dev, cid, wait):
        cmd = self.relay.wait_result(cid, dev["id"], max(0, min(wait, 25)))
        if cmd["status"] != "done":
            return 200, {"status": "waiting" if time.time() - cmd["created"] <= COMMAND_TTL else "timeout"}
        return 200, {"status": "done", "result": cmd["result"]}

    # ---------- smistamento ----------

    def route(self, method, path, query, headers, body, ip):
        b = {}
        if body:
            try:
                b = json.loads(body)
            except ValueError:
                raise ApiError(400, "bad_json")
            if not isinstance(b, dict):
                raise ApiError(400, "bad_json")
        p = path.rstrip("/").split("/")[1:]
        if path == "/v1/health":
            return 200, {"ok": True, "app": "horizon-account", "version": VERSION}
        if method == "POST" and path == "/v1/auth/register":
            return self.register(b, ip)
        if method == "POST" and path == "/v1/auth/login":
            return self.login(b, ip)
        dev = self.auth(headers)
        if method == "POST" and path == "/v1/auth/logout":
            self.db().execute("DELETE FROM devices WHERE id=?", (dev["id"],))
            self.db().execute("DELETE FROM pcs WHERE device_id=?", (dev["id"],))
            self.devices_changed(dev["user_id"])
            return 200, {"ok": True}
        if method == "GET" and path == "/v1/account":
            return self.account(dev)
        if method == "POST" and path == "/v1/account/delete":
            return self.delete_account(dev, b)
        if method == "DELETE" and len(p) == 3 and p[:2] == ["v1", "devices"]:
            return self.delete_device(dev, p[2])
        if path == "/v1/pcs":
            return self.register_pc(dev, b) if method == "POST" else self.list_pcs(dev)
        if len(p) >= 4 and p[:2] == ["v1", "pcs"]:
            pc_id, rest = p[2], "/".join(p[3:])
            if method == "PUT" and rest == "state":
                return self.pc_state(dev, pc_id, b)
            if method == "GET" and rest == "devices":
                return self.pc_devices(dev, pc_id)
            if method == "POST" and rest == "commands":
                return self.submit_command(dev, pc_id, b)
            if method == "GET" and rest == "commands/next":
                return self.next_command(dev, pc_id, _int(query.get("wait"), 25))
        if len(p) == 4 and p[:2] == ["v1", "commands"] and p[3] == "result" and method == "POST":
            return self.command_result(dev, p[2], b)
        if len(p) == 3 and p[:2] == ["v1", "commands"] and method == "GET":
            return self.get_command(dev, p[2], _int(query.get("wait"), 15))
        raise ApiError(404, "not_found")


def _int(v, d):
    try:
        return int(v)
    except (TypeError, ValueError):
        return d


def make_handler(server, trust_proxy):
    class H(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"
        server_version = "HorizonAccount/" + VERSION

        def log_message(self, fmt, *args):
            pass

        def _do(self):
            n = int(self.headers.get("Content-Length") or 0)
            if n > MAX_BODY:
                return self._send(413, {"error": "too_large"})
            body = self.rfile.read(n) if n else b""
            path, _, qs = self.path.partition("?")
            query = dict(kv.split("=", 1) for kv in qs.split("&") if "=" in kv)
            ip = self.client_address[0]
            if trust_proxy and self.headers.get("X-Forwarded-For"):
                ip = self.headers["X-Forwarded-For"].split(",")[0].strip()
            try:
                st, out = server.route(self.command, path, query, self.headers, body, ip)
            except ApiError as e:
                st, out = e.status, {"error": e.code, "message": e.message}
            except Exception as e:  # noqa: BLE001
                print("errore:", repr(e), flush=True)
                st, out = 500, {"error": "internal", "message": "errore interno del server"}
            self._send(st, out)

        def _send(self, st, out):
            data = json.dumps(out, ensure_ascii=False).encode()
            self.send_response(st)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(data)

        do_GET = do_POST = do_PUT = do_DELETE = _do
    return H


def main():
    ap = argparse.ArgumentParser(description="Server di Horizon Account")
    ap.add_argument("--host", default=os.environ.get("HORIZON_ACCOUNT_HOST", "0.0.0.0"))
    ap.add_argument("--port", type=int, default=int(os.environ.get("HORIZON_ACCOUNT_PORT", "8080")))
    ap.add_argument("--db", default=os.environ.get("HORIZON_ACCOUNT_DB", "horizon-account.db"))
    ap.add_argument("--trust-proxy", action="store_true", default=os.environ.get("HORIZON_ACCOUNT_TRUST_PROXY") == "1",
                    help="usa X-Forwarded-For (solo dietro un proxy HTTPS)")
    args = ap.parse_args()
    os.makedirs(os.path.dirname(os.path.abspath(args.db)), exist_ok=True)
    srv = Server(args.db)
    ThreadingHTTPServer.allow_reuse_address = True
    ThreadingHTTPServer.daemon_threads = True
    httpd = ThreadingHTTPServer((args.host, args.port), make_handler(srv, args.trust_proxy))
    print(f"Horizon Account {VERSION} in ascolto su {args.host}:{args.port}, database {args.db}", flush=True)
    httpd.serve_forever()


if __name__ == "__main__":
    main()
