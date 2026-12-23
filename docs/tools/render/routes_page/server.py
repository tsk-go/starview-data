"""A stand-in Galaxy for routes.html: serves Galaxy's real web folder, the page at /sv-routes.html and made-up
API answers (seven drives, an idle replay owner). python3 server.py GALAXY_WEB_DIR routes.html 8082 (HANG_START=1: a
replay start never answers, for pictures of Galaxy's viewer before it plays; EXPORT=1: an export renders for 4 s, then its
MP4 is ready; CAR_ON=1: the owner refuses as with the ignition on, "Turn off the vehicle before replaying a drive"; STORAGE_LOW=1: an
export is refused for free space, as on a comma kept full by its deleter)."""
import json, sys, time, os, re
from http.server import ThreadingHTTPServer, SimpleHTTPRequestHandler
from urllib.parse import urlsplit, parse_qs
WEB = sys.argv[1]; PAGE = sys.argv[2]; PORT = int(sys.argv[3])
FILES = ["rlog", "qlog", "fcamera", "dcamera", "ecamera", "qcamera"]
def route(i, n, t, preserved=False):
  rid = "%08x--%010x" % (0x1c0 + i, 0x84094640 + i * 7919)
  segs = [{"number": k, "segmentName": f"{rid}--{k}", "files": {f: True for f in FILES}} for k in range(n)]
  return {"routeId": rid, "displayName": rid, "segments": segs, "segmentCount": n, "startTime": t, "fileTime": t, "preserved": preserved}
NOW = 1798063260  # Dec 22 2026 ~ 5:41 PM ET
ROUTES = [route(0, 22, NOW), route(1, 38, NOW - 34000, True), route(2, 14, NOW - 79000), route(3, 51, NOW - 103000),
          route(4, 9, NOW - 170000), route(5, 26, NOW - 200000), route(6, 33, NOW - 260000)]
OWNER = "f" * 32
JOB = {}
CAR_ON = os.environ.get("CAR_ON") == "1"
def export():
  if not JOB: return None
  p = min(1.0, (time.time() - JOB["t0"]) / 4.0)
  ready = p >= 1.0
  return {"id": "e" * 32, "routeId": JOB["routeId"], "segment": JOB["segment"], "state": "ready" if ready else "rendering",
          "owned": True, "progress": p, "bytes": 2048 if ready else 0, "expiresInSeconds": 1800,
          "filename": JOB["routeId"].replace("--", "-") + ("-%d" % JOB["segment"] if JOB["segment"] is not None else "") + "-replay.mp4"}
def status():
  return {"schemaVersion": 1, "ownerId": OWNER, "state": "idle", "sessionId": None, "revision": 0, "epoch": 0, "position": 0,
          "start": 0, "end": 0, "rate": 1, "paused": False, "offroad": not CAR_ON, "owned": False, "export": export()}
class H(SimpleHTTPRequestHandler):
  def __init__(self, *a, **k): super().__init__(*a, directory=WEB, **k)
  def log_message(self, *a): pass
  def j(self, code, body):
    raw = json.dumps(body).encode(); self.send_response(code); self.send_header("Content-Type", "application/json")
    self.send_header("Content-Length", str(len(raw))); self.end_headers(); self.wfile.write(raw)
  def do_GET(self):
    u = urlsplit(self.path); q = {k: v[0] for k, v in parse_qs(u.query).items()}
    p = u.path
    if p == "/sv-routes.html":
      raw = open(PAGE, "rb").read(); self.send_response(200); self.send_header("Content-Type", "text/html"); self.end_headers(); self.wfile.write(raw); return
    if p == "/api/auth/session": return self.j(200, {"authenticated": True, "localAccess": True})
    if p == "/api/recordings/local":
      return self.j(200, {"schemaVersion": 1, "source": "local", "partialHistory": True, "scanIncomplete": False, "routes": ROUTES})
    if p == "/api/recordings/detail":
      r = next((x for x in ROUTES if x["routeId"] == q.get("routeId")), None)
      if not r: return self.j(404, {"error": "no route"})
      return self.j(200, {"schemaVersion": 1, "source": "local", "route": {**r, "inventoryComplete": True, "playable": True,
               "footageDownloads": {"qcamera": True, "fcamera": True}, "logArchiveAvailable": True}})
    if p == "/api/replay/status": return self.j(200, status())
    if p == "/api/replay/detail": return self.j(200, {"routeId": q.get("routeId"), "playable": True, "reason": ""})
    if p == "/api/replay/export-download" and JOB:
      raw = b"\0" * 2048; self.send_response(200); self.send_header("Content-Type", "video/mp4")
      self.send_header("Content-Disposition", 'attachment; filename="%s"' % export()["filename"]); self.end_headers(); self.wfile.write(raw); return
    if p.startswith("/api/"): return self.j(404, {"error": "mock"})
    return super().do_GET()
  def do_POST(self):
    n = int(self.headers.get("Content-Length") or 0); body = json.loads(self.rfile.read(n) or b"{}")
    p = urlsplit(self.path).path
    if p in ("/api/replay/start", "/api/replay/export-start") and CAR_ON:
      return self.j(409, {"error": "Turn off the vehicle before replaying a drive", "code": "not_offroad"})
    if p == "/api/replay/export-start" and os.environ.get("STORAGE_LOW") == "1":
      return self.j(409, {"error": "Not enough free recording storage; export individual segments instead", "code": "storage_low"})
    if p == "/api/replay/export-start" and os.environ.get("EXPORT") == "1":
      JOB.update(t0=time.time(), routeId=body.get("routeId"), segment=body.get("segment")); return self.j(200, status())
    if p == "/api/replay/start" and os.environ.get("HANG_START") == "1": time.sleep(90); return self.j(503, {"error": "late"})
    if p == "/api/replay/start": return self.j(503, {"error": "Mock comma: no replay here", "code": "owner_unavailable"})
    return self.j(404, {"error": "mock"})
ThreadingHTTPServer(("127.0.0.1", PORT), H).serve_forever()
