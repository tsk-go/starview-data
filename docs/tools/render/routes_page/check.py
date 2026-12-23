"""Interaction checks of routes.html against the mock Galaxy (real Galaxy components)."""
import json, os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
from playwright.sync_api import sync_playwright
BRIDGE = open(os.path.join(HERE, "bridge.js")).read().replace(
  "request(id, json){", "request(id, json){ window.__req = (window.__req||[]).concat([JSON.parse(json)]);")
LOG = """
window.__posts = [];
const _f = window.fetch;
"""
fails = []
def check(cond, what):
  print(("ok   " if cond else "FAIL ") + what)
  if not cond: fails.append(what)
with sync_playwright() as p:
  b = p.chromium.launch(executable_path="/usr/bin/google-chrome", args=["--no-sandbox"])
  ctx = b.new_context(viewport={"width":1472,"height":920})
  pg = ctx.new_page()
  errs = []
  pg.on("pageerror", lambda e: errs.append(str(e)))
  posts = []
  pg.on("request", lambda r: posts.append((r.method, r.url)) if r.method == "POST" else None)
  pg.add_init_script("window.__prefs = {screen:'comma'};" + BRIDGE)
  pg.goto("http://127.0.0.1:8082/sv-routes.html")
  pg.wait_for_timeout(2000)
  check(pg.locator("[data-route-id]").count() == 7, "Galaxy's list shows the 7 drives")
  check(pg.locator("#sv-panel").count() == 0, "no panel on the list")
  pg.click("[data-route-id] >> nth=0"); pg.wait_for_timeout(1200)
  check(pg.locator(".gx-route-workspace").count() == 1, "a drive opens Galaxy's route page")
  check(pg.locator("#sv-panel").count() == 0, "no panel with Footage")
  pg.click("text=Replay with UI >> nth=0"); pg.wait_for_timeout(1800)
  check(pg.locator("#sv-panel").count() == 1, "the panel with Replay with UI")
  reqs = pg.evaluate("window.__req || []")
  check(any(r.get("op") == "pieces" for r in reqs), "the comma's pieces asked")
  arms = [r for r in reqs if r.get("op") == "arm"]
  check(arms and arms[0]["purpose"] == "view" and arms[0]["off"] == ["clock", "pip_left"], f"Galaxy's start armed first with the comma's off pieces: {arms[:1]}")
  check(any(u.endswith("/api/replay/start") for m, u in posts), "then Galaxy's own start went out")
  pg.click("#sv-panel .sv-row:has-text('Alerts') .gx-switch"); pg.wait_for_timeout(300)
  check("alerts" in json.loads(pg.evaluate("window.__saved || '{}'")).get("offComma", []), "a switch saves the comma's choice")
  # tablet
  n_start = sum(1 for m, u in posts if u.endswith("/api/replay/start"))
  pg.click("text=Tablet's screen"); pg.wait_for_timeout(1200)
  calls = [json.loads(c) for c in pg.evaluate("window.__tablet || []")]
  ops = [c["op"] for c in calls]
  check("start" in ops and calls[ops.index("start")]["route"].startswith("000001c0"), f"the tablet's replay starts: {ops[:4]}")
  check("rect" in ops, "the page tells where the box is")
  rect = next(c for c in calls if c["op"] == "rect")
  check(rect.get("w", 0) > 300 and abs(rect["w"] / rect["h"] - 1472 / 920) < 0.01, f"the box has the tablet's shape: {rect}")
  check(pg.evaluate("document.body.classList.contains('sv-tablet')"), "Galaxy's viewer makes room")
  check(pg.locator("#sv-panel :text('Segment 0')").count() == 1 and pg.locator("#sv-panel :text('Whole route')").count() == 1, "the tablet's export buttons")
  pg.click("#sv-panel .sv-row:has-text('Speed limit sign') .gx-switch"); pg.wait_for_timeout(300)
  holds = [json.loads(c) for c in pg.evaluate("window.__tablet || []") if json.loads(c)["op"] == "hold"]
  check(holds and "speedSign" in holds[-1]["off"], "a tablet switch holds at once (no restart)")
  pg.click("text=Comma's screen"); pg.wait_for_timeout(1500)
  ops = [json.loads(c)["op"] for c in pg.evaluate("window.__tablet || []")]
  check(ops[-1] == "stop", "back to the comma's screen stops the tablet's preview")
  check(not pg.evaluate("document.body.classList.contains('sv-tablet')"), "Galaxy's viewer is back")
  check(sum(1 for m, u in posts if u.endswith("/api/replay/start")) > n_start, "and Galaxy's replay starts again")
  pg.click("text=Footage >> nth=0"); pg.wait_for_timeout(800)
  check(pg.locator("#sv-panel").count() == 0, "Footage hides the panel")
  check(pg.evaluate("sv.back()") and pg.locator("[data-route-id]").count() == 7, "back goes to Galaxy's list first")
  check(not errs, f"no page errors {errs[:3]}")
  b.close()
print("FAILED:", fails) if fails else print("all checks passed")
