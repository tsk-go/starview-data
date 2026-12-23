"""Galaxy's Export segment through routes.html against the stand-in Galaxy (real Galaxy components), in two worlds:
EXPORT=1 - it renders and its MP4 link comes; CAR_ON=1 / STORAGE_LOW=1 - the comma refuses (the car on, its free space),
and the page's banner says why (Galaxy's own page clears that error at once). python3 check_exports.py GALAXY_WEB_DIR routes.html"""
import os, subprocess, sys, time
from playwright.sync_api import sync_playwright
HERE = os.path.dirname(os.path.abspath(__file__))
WEB, PAGE = sys.argv[1], sys.argv[2]
BRIDGE = open(os.path.join(HERE, "bridge.js")).read()
fails = []
def check(cond, what):
  print(("ok   " if cond else "FAIL ") + what)
  if not cond: fails.append(what)

def world(env):
  srv = subprocess.Popen([sys.executable, os.path.join(HERE, "server.py"), WEB, PAGE, "8082"], env={**os.environ, **env})
  time.sleep(1.2)
  return srv

def open_drive(p):
  b = p.chromium.launch(executable_path="/usr/bin/google-chrome", args=["--no-sandbox"])
  pg = b.new_context(viewport={"width": 1472, "height": 920}).new_page()
  pg.add_init_script("window.__prefs = {screen:'comma'};" + BRIDGE)
  pg.goto("http://127.0.0.1:8082/sv-routes.html"); pg.wait_for_timeout(2000)
  pg.click("[data-route-id] >> nth=0"); pg.wait_for_timeout(1200)
  pg.click("text=Replay with UI >> nth=0"); pg.wait_for_timeout(2500)
  return b, pg

with sync_playwright() as p:
  srv = world({"EXPORT": "1"})
  try:
    b, pg = open_drive(p)
    pg.click("button:has-text('Export segment')"); pg.wait_for_timeout(1500)
    rows = lambda: pg.locator(".gx-route-workspace__downloads").inner_text()
    check("Rendering segment 0" in rows(), "Export segment renders (Galaxy's progress)")
    pg.wait_for_timeout(4500)
    check(pg.locator("a:has-text('Download replay segment 0 (.mp4)')").count() == 1, "then Galaxy's MP4 link")
    check(pg.locator("#sv-refusal").count() == 0, "no refusal banner")
    b.close()
  finally:
    srv.terminate(); srv.wait()
  for env, words in (({"CAR_ON": "1"}, "Force Drive State"), ({"STORAGE_LOW": "1"}, "free space")):
    srv = world(env)
    try:
      b, pg = open_drive(p)
      check(pg.locator("#sv-refusal").count() == 0, "%s: no banner before" % list(env)[0])
      pg.click("button:has-text('Export segment')"); pg.wait_for_timeout(1500)
      check(pg.locator("a:has-text('.mp4')").count() == 0, "%s: no MP4" % list(env)[0])
      text = pg.locator("#sv-refusal").inner_text() if pg.locator("#sv-refusal").count() else "(no banner)"
      check("The export didn't start" in text and words in text, "%s: the banner says why: %s" % (list(env)[0], text))
      if list(env)[0] == "STORAGE_LOW": pg.screenshot(path=os.environ.get("PIC", "/tmp/routes_refusal.png"))
      pg.click("#sv-refusal button"); pg.wait_for_timeout(300)
      check(pg.locator("#sv-refusal").count() == 0, "%s: and closes" % list(env)[0])
      b.close()
    finally:
      srv.terminate(); srv.wait()
print("FAILED: %d" % len(fails) if fails else "all passed")
sys.exit(1 if fails else 0)
