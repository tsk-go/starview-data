"""Pictures of routes.html with StarView's theme (as RoutesPage injects it) against the mock Galaxy."""
import json, os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
from playwright.sync_api import sync_playwright
BRIDGE = open(os.path.join(HERE, "bridge.js")).read()
CSS = open(os.path.join(HERE, "theme.css")).read()
THEME = "(function(){var s=document.createElement('style');s.id='starview-theme';s.textContent=" + json.dumps(CSS) + ";document.documentElement.appendChild(s);})();"
out = sys.argv[1]
with sync_playwright() as p:
  b = p.chromium.launch(executable_path="/usr/bin/google-chrome", args=["--no-sandbox"])
  for screen in ("comma", "tablet"):
    ctx = b.new_context(viewport={"width":1472,"height":920}, device_scale_factor=1.5)
    pg = ctx.new_page()
    pg.add_init_script("window.__prefs = {screen:'%s'};" % screen + BRIDGE)
    pg.goto("http://127.0.0.1:8082/sv-routes.html")
    pg.evaluate(THEME)
    pg.wait_for_timeout(2200)
    if screen == "comma": pg.screenshot(path=out + "/routes_list.png")
    pg.click("[data-route-id] >> nth=0"); pg.wait_for_timeout(1200)
    pg.click("text=Replay with UI >> nth=0"); pg.wait_for_timeout(2500)
    pg.screenshot(path=out + f"/routes_{screen}.png")
    ctx.close()
  b.close()
