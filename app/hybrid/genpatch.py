"""genpatch.py ROOT OUT: writes app/hybrid/patches.py from anchor-based edit specs against 2.84.1's smali (apktool d -r output in ROOT).
Checks: anchors unique, p0 never written in a method whose edit uses p0, labels in deleted ranges only used there,
4-bit register limits for non-range invokes."""
import glob
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from smali import SmaliClass  # noqa: E402

ROOT = sys.argv[1]
OUT = sys.argv[2]
APP = "com/starpilot/starview/"
DIRECTIVE = re.compile(r"^\s*(\.|:|#|$)")
WRITES = re.compile(r"^\s*(move|const|iget|sget|aget|new-instance|new-array|check-cast|instance-of|array-length|neg|not|"
                    r"int-to|long-to|float-to|double-to|add|sub|mul|div|rem|and|or|xor|shl|shr|ushr|cmp)\S* (\S+?),")


def method_lines(cls, sig):
  for d in sorted(glob.glob(ROOT + "/smali*")):
    p = f"{d}/{APP}{cls}.smali"
    if os.path.exists(p):
      for s, ls in SmaliClass(open(p).read()).methods:
        if s == sig:
          return ls
  raise SystemExit(f"no {cls}->{sig}")


def instr_idx(ls):
  return [i for i, l in enumerate(ls) if not DIRECTIVE.match(l)]


class Method:
  def __init__(self, cls, sig):
    self.cls, self.sig = cls, sig
    self.lines = method_lines(cls, sig)
    self.edits = []
    m = re.match(r"\s*\.locals (\d+)", self.lines[1])
    self.locals = int(m.group(1))
    self.text = "".join(self.lines)

  def p_written(self, reg="p0"):
    return [l.strip() for l in self.lines if (m := WRITES.match(l)) and m.group(2) == reg]

  def find(self, anchor, nth=None):
    hits = [i for i, l in enumerate(self.lines) if l.strip() == anchor]
    if nth is None and len(hits) != 1:
      raise SystemExit(f"{self.cls}->{self.sig}: anchor {anchor!r} found {len(hits)} times")
    return hits[nth or 0]

  def context(self, i, j, before=True):
    """raw text lines[i:j], widened until it is unique in the method"""
    while self.text.count("".join(self.lines[i:j])) != 1:
      if before and i > 0:
        i -= 1
      elif j < len(self.lines):
        j += 1
      else:
        i -= 1
    return i, j

  def add(self, i, j, new_mid):
    """replace lines[i:j] by new_mid (list of raw lines), with unique context around"""
    a, b = self.context(i, j) if j > i else self.context(max(i - 1, 0), i)
    old = "".join(self.lines[a:b])
    new = "".join(self.lines[a:i]) + "".join(new_mid) + "".join(self.lines[j:b])
    self.edits.append((old, new))

  def insert_after(self, anchor, ins, nth=None):
    i = self.find(anchor, nth)
    a, b = self.context(i, i + 1)
    old = "".join(self.lines[a:b])
    self.edits.append((old, old + "".join("    " + x + "\n" for x in ins)))

  def insert_before(self, anchor, ins, nth=None):
    i = self.find(anchor, nth)
    a, b = self.context(i, i + 1, before=False)
    old = "".join(self.lines[a:b])
    pre = "".join(self.lines[a:i])
    self.edits.append((old, pre + "".join("    " + x + "\n" for x in ins) + "".join(self.lines[i:b])))

  def insert_at_start(self, ins):
    i = instr_idx(self.lines)[0]
    self.insert_before(self.lines[i].strip(), ins, nth=0 if self.text.count(self.lines[i]) > 1 else None)

  def replace_line(self, anchor, new, nth=None):
    i = self.find(anchor, nth)
    a, b = self.context(i, i + 1)
    old = "".join(self.lines[a:b])
    new_t = "".join(self.lines[a:i]) + "".join("    " + x + "\n" for x in new) + "".join(self.lines[i + 1:b])
    self.edits.append((old, new_t))

  def delete_range(self, start_anchor, end_anchor, ins=(), keep_end=True):
    """delete from the line start_anchor (inclusive) to end_anchor (exclusive if keep_end, else inclusive)"""
    i = self.find(start_anchor)
    j = self.find(end_anchor)
    j = j if keep_end else j + 1
    block = self.lines[i:j]
    defined = [l.strip()[1:] for l in block if l.strip().startswith(":")]
    rest = self.lines[:i] + self.lines[j:]
    for lab in defined:
      if any(re.search(r":" + re.escape(lab) + r"\b", l) for l in rest):
        raise SystemExit(f"{self.cls}->{self.sig}: label {lab} in the deleted block is used outside it")
    old = "".join(block)
    if self.text.count(old) != 1:
      raise SystemExit("deleted block not unique")
    self.edits.append((old, "".join("    " + x + "\n" for x in ins)))


def check_regs(m, ins):
  for x in ins:
    if x.startswith("invoke-") and "/range" not in x:
      for r in re.findall(r"\b([vp])(\d+)\b", x.split("}")[0]):
        n = int(r[1]) + (m.locals if r[0] == "p" else 0)
        if n > 15:
          raise SystemExit(f"{m.cls}->{m.sig}: {x}: register {r[0]}{r[1]} = v{n} needs /range")


METHODS = []


def M(cls, sig):
  for m in METHODS:            # one entry per method: later edits of the same method add to it
    if (m.cls, m.sig) == (cls, sig):
      return m
  m = Method(cls, sig)
  METHODS.append(m)
  return m


MA = "Lcom/starpilot/starview/MainActivity;"
# ---------------------------------------------------------------- MainActivity
m = M("MainActivity", "<init>()V")
m.insert_before("return-void", [f"invoke-virtual/range {{p0 .. p0}}, {MA}->hybInit()V"])
m = M("MainActivity", "onCreate(Landroid/os/Bundle;)V")
m.insert_after("invoke-super/range {p0 .. p1}, Landroidx/appcompat/app/AppCompatActivity;->onCreate(Landroid/os/Bundle;)V",
               [f"invoke-virtual/range {{p0 .. p0}}, {MA}->hybCreateEarly()V"])
m.insert_before("return-void", [f"invoke-virtual/range {{p0 .. p0}}, {MA}->hybCreateLate()V"])
m = M("MainActivity", "onNewIntent(Landroid/content/Intent;)V")
m.insert_after(f"invoke-virtual {{p0, p1}}, {MA}->setIntent(Landroid/content/Intent;)V",
               [f"invoke-virtual {{p0, p1}}, {MA}->hybNewIntent(Landroid/content/Intent;)Z", "move-result v0",
                "if-eqz v0, :hyb_go_on", "return-void", ":hyb_go_on"])
m = M("MainActivity", "navTick(J)V")
m.insert_after("move-object v0, p0", [f"invoke-virtual {{p0}}, {MA}->hybNavAlert()V"], nth=0)
m.insert_after("invoke-static/range {v5 .. v12}, Lcom/starpilot/starview/Nav;->poll$default(Lcom/starpilot/starview/Nav;"
               "Lcom/starpilot/starview/DataClient;ZJZILjava/lang/Object;)V", [f"invoke-virtual {{p0}}, {MA}->hybNavTrack()V"])
m.replace_line(f"invoke-virtual {{p0}}, {MA}->openMap()V", [])
m = M("MainActivity", "setupMapFrame()V")
m.insert_at_start([f"invoke-virtual {{p0}}, {MA}->hybMapFrame()V"])
# 2.87.0: the old 3D Scene is only made when "Scene: new style" is off (v6 free: set right after)
m = M("MainActivity", "syncScene(Z)V")
i = m.find("iget-object v6, p0, Lcom/starpilot/starview/MainActivity;->scene:Lcom/starpilot/starview/SceneView;", nth=0)
k = max(x for x in instr_idx(m.lines) if x < i)
assert m.lines[k].strip() == "if-eqz v4, :cond_7", m.lines[k]
m.add(i, i, [f"    invoke-virtual {{p0}}, {MA}->hybOldScene()Z\n", "    move-result v6\n", "    if-eqz v6, :cond_7\n\n"])
# ... and the road layout model (it only feeds the old Scene) runs only for it
i = m.find("iget-object v5, p0, Lcom/starpilot/starview/MainActivity;->layoutSeg:Lcom/starpilot/starview/LayoutSeg;", nth=0)
k = max(x for x in instr_idx(m.lines) if x < i)
assert m.lines[k].strip() == "if-eqz v5, :cond_16", m.lines[k]
m.add(i, i, [f"    invoke-virtual {{p0}}, {MA}->hybOldScene()Z\n", "    move-result v5\n", "    if-eqz v5, :cond_16\n\n"])
m = M("MainActivity", "startHudEdit()V")
m.insert_at_start([f"invoke-virtual {{p0}}, {MA}->hybEditStart()V"])
m = M("MainActivity", "stopHudEdit()V")
m.insert_at_start([f"invoke-virtual {{p0}}, {MA}->hybEditStop()V"])
for sig, cond in [("navigateTo$lambda$177$lambda$176(Lcom/starpilot/starview/MainActivity;Ljava/lang/String;Lorg/json/JSONObject;)Lkotlin/Unit;", None),
                  ("setDestinationNow$lambda$181(Lcom/starpilot/starview/MainActivity;Lorg/json/JSONObject;)Lkotlin/Unit;", None)]:
  m = M("MainActivity", sig)
  m.delete_range(f"invoke-virtual {{p0}}, {MA}->openMap()V",
                 "invoke-virtual {v0}, Lcom/starpilot/starview/MapPane;->expectRoutes()V", keep_end=False,
                 ins=[f"invoke-virtual {{p0}}, {MA}->closeMap()V"])
# ---------------------------------------------------------------- the screen tick
UT = "Lcom/starpilot/starview/MainActivity$uiTick$1;"
m = M("MainActivity$uiTick$1", "run()V")
# the turn card also shows when hybCardForced says so (the screen editor; 2.86.1: a held instruction without GPS)
m.insert_after(":cond_9c", [f"iget-object v3, v1, {UT}->this$0:{MA}", f"invoke-virtual {{v3}}, {MA}->hybCardForced()Z",
                            "move-result v3", "if-nez v3, :hyb_navcard_on"])
i = m.find("goto :goto_3f")
k = max(x for x in instr_idx(m.lines) if x < i)
assert m.lines[k].strip() == "const/4 v3, 0x0", m.lines[k]
m.add(k, k, [":hyb_navcard_on\n"])
m.insert_after("invoke-virtual {v0, v3}, Lcom/starpilot/starview/NavCardView;->setVisibility(I)V",
               [f"iget-object v0, v1, {UT}->this$0:{MA}", f"invoke-virtual {{v0}}, {MA}->hybNavMapTick()V"])
i = m.find(":cond_118")
first = min(x for x in instr_idx(m.lines) if x > i)
j = m.find(":cond_11d")
block = m.lines[first:j]
assert any("access$getMapBtn$p" in l for l in block) and any("setMarginStart" in l for l in block)
defined = [l.strip()[1:] for l in block if l.strip().startswith(":")]
rest = m.lines[:first] + m.lines[j:]
for lab in defined:
  assert not any(re.search(r":" + re.escape(lab) + r"\b", l) for l in rest), lab
a, b = m.context(i, j + 1)
old = "".join(m.lines[a:b])
new = "".join(m.lines[a:first]) + "    # 2.85.3: the map button is a screen-editor widget now (HudLayout places it)\n" + "".join(m.lines[j:b])
m.edits.append((old, new))
# 2.86.5: the big speed number from SpeedShown (true speed learned from GPS); v2 = Telemetry, v0 = the speed (m/s)
i = m.find(":goto_14")
k = min(x for x in instr_idx(m.lines) if x > i)
assert m.lines[k].strip() == "move/from16 v31, v0", m.lines[k]
assert "getVEgo()F" in "".join(m.lines[i - 6:i]) and "use_wheel_speed" in "".join(m.lines[i - 60:i])
a, b = m.context(k, k + 1, before=False)
old = "".join(m.lines[a:b])
m.edits.append((old, "".join(m.lines[a:k]) + "    invoke-static {v2, v0}, Lcom/starpilot/starview/SpeedShown;->mps(Lcom/starpilot/starview/Telemetry;F)F\n"
                "    move-result v0\n" + "".join(m.lines[k:b])))
# 2.87.1: the lanes between us and the exit's side (v99, In's exitSideLanes) go through ExitGuard: a lane that "appears"
# there right before the exit (the road widening) doesn't make the route signal. v43 = the exit's side (0 = none);
# v4 / v15 are written again before they're read on both ways on from :goto_6e
m.insert_after(":goto_6e", ["move/from16 v4, v43", "move/from16 v15, v99",
                            "invoke-static {v4, v15}, Lcom/starpilot/starview/ExitGuard;->side(II)I", "move-result v4",
                            "move/from16 v99, v4"])
i = m.find(":goto_6e")
k = max(x for x in instr_idx(m.lines) if x < i)
assert m.lines[k].strip() == "const/16 v99, -0x1", m.lines[k]
assert "sideLanes(I)Lkotlin/Pair;" in "".join(m.lines[i - 60:i]) and "move/from16 v99, v46" in "".join(m.lines[i - 12:i])
# 2.90.9: the "Where to?" button stays with a route on and reads "End" (hybWhereTick, after its visibility was set;
# v0 is written again right after - the map button)
i = m.find(":goto_7f")
k = min(x for x in instr_idx(m.lines) if x > i)
assert m.lines[k].strip() == "invoke-virtual {v0, v4}, Landroid/widget/TextView;->setVisibility(I)V", m.lines[k]
assert "access$getWhereBtn$p" in "".join(m.lines[i - 200:i])
nxt = min(x for x in instr_idx(m.lines) if x > k)
assert m.lines[nxt].strip() == f"iget-object v0, v1, {UT}->this$0:{MA}", m.lines[nxt]
m.add(k + 1, k + 1, [f"    iget-object v0, v1, {UT}->this$0:{MA}\n", f"    invoke-virtual {{v0}}, {MA}->hybWhereTick()V\n"])
# ---------------------------------------------------------------- LaneBrain
# 2.87.0: the lane from the map lined up with the camera weighs in after the road model (hybAnswer)
m = M("LaneBrain", "answer()V")
m.insert_before("return-void", ["invoke-virtual {p0}, Lcom/starpilot/starview/LaneBrain;->hybAnswer()V"])
# 2.89.3: a road edge past a sure lane count is a wide shoulder (hybEdgeRoom on the vote: v0 = the voted lo*10+hi,
# v9 = this$0, v10 = the side; null -> the edge says nothing, :cond_e returns)
m = M("LaneBrain", "edges$side$12(Lcom/starpilot/starview/LaneBrain;FJILcom/starpilot/starview/LaneBrain$Vote;FFF"
                   "Lcom/starpilot/starview/LaneMarks$Mark;F)V")
m.insert_before("if-eqz v0, :cond_e", ["invoke-virtual {v9, v0, v10}, Lcom/starpilot/starview/LaneBrain;->hybEdgeRoom"
                                       "(Ljava/lang/Integer;I)Ljava/lang/Integer;", "move-result-object v0"])
assert "LaneBrain;->vote(" in "".join(m.lines[m.find("if-eqz v0, :cond_e") - 4:m.find("if-eqz v0, :cond_e")])
# 2.90.6: with the RTK fix placing us, the card's count is the Scene's (hybCount) and its title counts through lanes and
# adds the turn lanes (hybLabel); null -> the card's own
m = M("LaneBrain", "laneCount()Lkotlin/Pair;")
m.insert_before("invoke-virtual {p0}, Lcom/starpilot/starview/LaneBrain;->total()Lkotlin/Pair;",
                ["invoke-virtual {p0}, Lcom/starpilot/starview/LaneBrain;->hybCount()Lkotlin/Pair;", "move-result-object v0",
                 "if-eqz v0, :hyb_count_own", "return-object v0", ":hyb_count_own"])
# 2.90.7: the road model as the card counts it - a ramp the route takes that opens straight off the edge lane is no exit
# lane beside us (hybModel); v6 = the model returned, v7 (the lane count) is free by then
m = M("LaneBrain", "roadModel(Lcom/starpilot/starview/LaneBrain$Road;Lcom/starpilot/starview/LaneBrain$RoadInfo;)"
                   "Lcom/starpilot/starview/LaneBrain$RoadModel;")
m.insert_before("return-object v6", ["move-object/from16 v7, p0",
                                     "invoke-virtual {v7, v6}, Lcom/starpilot/starview/LaneBrain;->hybModel"
                                     "(Lcom/starpilot/starview/LaneBrain$RoadModel;)Lcom/starpilot/starview/LaneBrain$RoadModel;",
                                     "move-result-object v6"])
m = M("LaneBrain", "label()Ljava/lang/String;")
m.insert_before("invoke-virtual {p0}, Lcom/starpilot/starview/LaneBrain;->laneFromLeft()Lkotlin/Pair;",
                ["invoke-virtual {p0}, Lcom/starpilot/starview/LaneBrain;->hybLabel()Ljava/lang/String;", "move-result-object v0",
                 "if-eqz v0, :hyb_label_own", "return-object v0", ":hyb_label_own"])
# ---------------------------------------------------------------- MapPane
MP = "Lcom/starpilot/starview/MapPane;"
m = M("MapPane", "<init>(Landroid/content/Context;Lcom/starpilot/starview/MapPane$Host;)V")
m.insert_before("return-void", [f"invoke-virtual/range {{p0 .. p0}}, {MP}->hybInit()V"])
m = M("MapPane", "goWithLooked$lambda$33(Lcom/starpilot/starview/MapPane;Ljava/lang/String;)Lkotlin/Unit;")
m.insert_after(f"invoke-direct {{p0}}, {MP}->refreshBars()V",
               [f"iget-object v0, p0, {MP}->host:Lcom/starpilot/starview/MapPane$Host;",
                "invoke-interface {v0}, Lcom/starpilot/starview/MapPane$Host;->closeMap()V"])
# 2.89.4: the map's arrival time and minutes left are the comma's (live traffic), like the turn card (NavEta)
m = M("MapPane", "refreshBars()V")
i = m.find("invoke-virtual {v2}, Lcom/starpilot/starview/Nav;->remaining()Lkotlin/Pair;")
k = next(j for j in range(i + 1, len(m.lines)) if m.lines[j].strip())
assert m.lines[k].strip() == "move-result-object v17"
m.add(k + 1, k + 1, ["    invoke-static/range {v17 .. v17}, Lcom/starpilot/starview/NavEta;->remaining(Lkotlin/Pair;)Lkotlin/Pair;\n",
                     "    move-result-object v17\n"])
# 2.90.9: a route's "via ..." from its steps when the router sent no summary (Google): NavVia.of in place of getVia
for sig, reg, n in (("fillRoutes(Landroid/widget/LinearLayout;)V", "v14", 2), ("fillLook(Landroid/widget/LinearLayout;)V", "v9", 2)):
  m = M("MapPane", sig)
  line = f"invoke-virtual {{{reg}}}, Lcom/starpilot/starview/Nav$Route;->getVia()Ljava/lang/String;"
  for nth in range(n):
    m.replace_line(line, [f"invoke-static {{{reg}}}, Lcom/starpilot/starview/NavVia;->of(Lcom/starpilot/starview/Nav$Route;)Ljava/lang/String;"],
                   nth=nth)
m = M("MapPane$Banner", "onDraw(Landroid/graphics/Canvas;)V")
m.replace_line("const v2, -0xfe891ba", ["sget-object v2, Lcom/starpilot/starview/NavOverlay;->INSTANCE:Lcom/starpilot/starview/NavOverlay;",
                                        "invoke-virtual {v2}, Lcom/starpilot/starview/NavOverlay;->getBG()I", "move-result v2"])
m.insert_after("invoke-virtual {v7, v1, v2, v3, v4}, Landroid/graphics/Canvas;->drawRoundRect(Landroid/graphics/RectF;FFLandroid/graphics/Paint;)V",
               ["invoke-virtual {v0, v7, v8, v9}, Lcom/starpilot/starview/MapPane$Banner;->hybEdge(Landroid/graphics/Canvas;FF)V"], nth=0)
# ---------------------------------------------------------------- SettingsActivity
SA = "Lcom/starpilot/starview/SettingsActivity;"
m = M("SettingsActivity", "tabletAboutPage()Landroid/view/View;")
m.insert_after("invoke-virtual {v3, v8, v9}, Landroid/widget/LinearLayout;->addView(Landroid/view/View;Landroid/view/ViewGroup$LayoutParams;)V",
               [f"invoke-virtual {{v1, v3}}, {SA}->hybAboutRows(Landroid/widget/LinearLayout;)V"], nth=0)
m = M("SettingsActivity", "tabletNavPage()Landroid/view/View;")
m.replace_line('const-string v2, "Open the map when a route starts"', ['const-string v2, "See-through map under the turn card"'])
m.replace_line('const-string v3, "Also a destination set in Galaxy or on the comma."',
               ['const-string v3, "Street lines over the road view while the car is on, and your route while one is set. Move or resize it, the turn card and every button in the screen editor (hold the road view). Tap the map or the card for the full navigation screen."'])
for sig in ["tabletNavPage$lambda$254(Lcom/starpilot/starview/UiSettings;)Z",
            "tabletNavPage$lambda$255(Lcom/starpilot/starview/UiSettings;Z)Lkotlin/Unit;"]:
  m = M("SettingsActivity", sig)
  m.replace_line('const-string v0, "map_auto_open"', ['const-string v0, "nav_map"'])
# 2.88.0: Settings > Widgets: the speed limit warning (SpeedAlertPage) under the switches; v0 = col, p1 = group
m = M("SettingsActivity", "uiGroupPage(Ljava/lang/String;)Landroid/view/View;")
assert m.lines[[x for x in instr_idx(m.lines) if x < m.find("return-object v2")][-1]].strip() == "check-cast v2, Landroid/view/View;"
m.insert_before("return-object v2", ["invoke-static {p0, p1, v0}, Lcom/starpilot/starview/SpeedAlertPage;->addTo("
                                     "Landroid/app/Activity;Ljava/lang/String;Landroid/widget/LinearLayout;)V"])
# 2.88.1: Tablet > Settings > "Speed limit warning": a Rail after "Voice alerts" (the tablet list's array grows to 20,
# the rails after it move one place) and its page from SpeedAlertPage.hybPage at the start of buildPageUnsafe
RAIL = "Lcom/starpilot/starview/SettingsActivity$Rail;"
m = M("SettingsActivity", "areas()Ljava/util/List;")
a = m.find('const-string v13, "tablet:connection"')
size = max(x for x in range(a) if m.lines[x].strip() == "const/16 v11, 0x13")
assert f"new-array v11, v11, [{RAIL}" in "".join(m.lines[size:a])
v = m.find('const-string v13, "tablet:voice"')
vend = next(x for x in range(v, len(m.lines)) if m.lines[x].strip() == "aput-object v0, v11, v7")
assert m.lines[max(x for x in instr_idx(m.lines) if x < vend)].strip() == "const/16 v7, 0xc"
ab = m.find('const-string v13, "tablet:about"')
aend = next(x for x in range(ab, len(m.lines)) if m.lines[x].strip() == "aput-object v0, v11, v7")
assert m.lines[max(x for x in instr_idx(m.lines) if x < aend)].strip() == "const/16 v7, 0x12"
out = []
for k in range(size, aend + 1):
  l = m.lines[k]
  if k == size:
    out.append(l.replace("0x13", "0x14"))
    continue
  mm = re.match(r"\s*const/16 v7, (0x[0-9a-f]+)$", l)
  if k > vend and mm:
    out.append(l.replace(mm.group(1), hex(int(mm.group(1), 16) + 1)))
    continue
  out.append(l)
  if k == vend:
    out += ["    nop\n", f"    new-instance v0, {RAIL}\n",
            "    sget v7, Lcom/starpilot/starview/R$drawable;->ic_limit:I\n",
            '    const-string v13, "tablet:speedalert"\n', '    const-string v14, "Speed limit warning"\n',
            f"    invoke-direct {{v0, v14, v7, v13}}, {RAIL}-><init>(Ljava/lang/String;ILjava/lang/String;)V\n",
            "    const/16 v7, 0xd\n", "    aput-object v0, v11, v7\n"]
m.add(size, aend + 1, out)
m = M("SettingsActivity", "buildPageUnsafe(Ljava/lang/String;)Landroid/view/View;")
m.insert_at_start(["invoke-static/range {p0 .. p1}, Lcom/starpilot/starview/SpeedAlertPage;->hybPage("
                   "Landroid/app/Activity;Ljava/lang/String;)Landroid/view/View;", "move-result-object v0",
                   "if-eqz v0, :hyb_speedalert_no", "return-object v0", ":hyb_speedalert_no"])
# ---------------------------------------------------------------- WheelButton
WB = "Lcom/starpilot/starview/WheelButton;"
m = M("WheelButton", "onDraw(Landroid/graphics/Canvas;)V")
m.replace_line(f"iget-object v6, p0, {WB}->exp:Landroid/graphics/Bitmap;", [f"iget-object v6, p0, {WB}->wheel:Landroid/graphics/Bitmap;"])
i = m.find("if-nez v9, :cond_d")
prev = [x for x in instr_idx(m.lines) if x < i][-1]
assert "move-result v9" in m.lines[prev]
prev2 = [x for x in instr_idx(m.lines) if x < prev][-1]
assert "getExperimentalMode" in m.lines[prev2], m.lines[prev2]
m.replace_line("if-nez v9, :cond_d", [])

# ---------------------------------------------------------------- HudEditor (the screen editor)
HE = "Lcom/starpilot/starview/HudEditor;"
PV = "Lcom/starpilot/starview/HudEditor$Preview;"
ST = "Lcom/starpilot/starview/HudLayout$State;"
m = M("HudEditor", "<init>(Landroid/content/Context;Landroid/widget/FrameLayout;Lcom/starpilot/starview/HudLayout;"
                   "Lkotlin/jvm/functions/Function0;Lkotlin/jvm/functions/Function0;)V")
m.replace_line("const v4, 0x3f147ae1    # 0.58f", ["invoke-static {}, Lcom/starpilot/starview/PhoneMode;->editorPreview()F",
                                                   "move-result v4"])     # 2.85.7: preview 80 % (2.98.0: 55 % on a phone held upright)
m.replace_line("const v4, 0x3ed70a3d    # 0.42f", ["invoke-static {}, Lcom/starpilot/starview/PhoneMode;->editorPanel()F",
                                                   "move-result v4"])     # panel 20 % (45 %)
m = M("HudEditor", "editTab$lambda$43(Lcom/starpilot/starview/HudEditor;Lcom/starpilot/starview/HudLayout$State;)Lkotlin/Unit;")
m.insert_before(f"invoke-direct {{p0}}, {HE}->changed()V",            # Reset: a free size goes back too
                ["const/high16 v0, 0x7fc00000    # Float.NaN", f"invoke-virtual {{p1, v0}}, {ST}->setW(F)V",
                 f"invoke-virtual {{p1, v0}}, {ST}->setH(F)V"])
m = M("HudEditor", "panel(Landroid/content/Context;)Landroid/view/View;")
i = m.find('const-string v10, "Done"')
k = min(x for x in range(i, len(m.lines)) if m.lines[x].strip() ==
        "invoke-virtual {v3, v4}, Landroid/widget/LinearLayout;->addView(Landroid/view/View;)V")
a, b = m.context(k, k + 1)
old = "".join(m.lines[a:b])
m.edits.append((old, old + f"    invoke-virtual {{v0, v3, v1}}, {HE}->hybButtonRows(Landroid/widget/LinearLayout;Landroid/content/Context;)V\n"))
m = M("HudEditor", "editTab()V")
i = m.find('const-string v5, "Size"')
k = min(x for x in range(i, len(m.lines)) if m.lines[x].strip() ==
        "invoke-virtual {v4, v5, v6}, Landroid/widget/LinearLayout;->addView(Landroid/view/View;Landroid/view/ViewGroup$LayoutParams;)V")
assert any("CarUi;->lp$default" in l for l in m.lines[k - 14:k]), "not the Size row's addView"
a, b = m.context(k, k + 1)
old = "".join(m.lines[a:b])
# 2.90.14: a widget with its own settings (the road arrow) stops after them (:cond_1 is the method's return-void)
assert m.lines[[x for x in instr_idx(m.lines) if x > m.find(":cond_1")][0]].strip() == "return-void"
m.edits.append((old, old + f"    invoke-virtual {{v0, v1, v2}}, {HE}->hybFreeSize(Lcom/starpilot/starview/HudLayout$Item;{ST})V\n"
                f"    invoke-virtual {{v0, v1, v2}}, {HE}->hybOwnPanel(Lcom/starpilot/starview/HudLayout$Item;{ST})Z\n"
                "    move-result v4\n    if-nez v4, :cond_1\n"))
m = M("HudEditor$Preview", "onTouchEvent(Landroid/view/MotionEvent;)Z")
m.insert_after(f"iput v7, v0, {PV}->startW:F", [f"invoke-virtual {{v0, v3}}, {PV}->hybStartH(Landroid/graphics/RectF;)V"])
i = m.find(":cond_7")
k = min(x for x in instr_idx(m.lines) if x > i)
assert m.lines[k].strip() == "move-object v7, v10", m.lines[k]
assert "startScale" in m.lines[min(x for x in instr_idx(m.lines) if x > k)]
a, b = m.context(k, k + 1)
old = "".join(m.lines[a:b])
m.edits.append((old, old + f"    invoke-virtual {{v0, v1, v10, v3, v11}}, {PV}->hybFreeResize(Lcom/starpilot/starview/HudLayout$Item;{ST}FF)Z\n"
                "    move-result v5\n    if-nez v5, :goto_0\n"))

# ---------------------------------------------------------------- LaneSuggest
# 2.86.6: the route's exit signals by itself only with exactly one lane to its side (was: unless 2 or more)
m = M("LaneSuggest", "exitDue(Lcom/starpilot/starview/LaneSuggest$In;J)Z")
i = m.find("invoke-virtual/range {p1 .. p1}, Lcom/starpilot/starview/LaneSuggest$In;->getExitSideLanes()I")
k = [x for x in instr_idx(m.lines) if x > i][:3]
assert [m.lines[x].strip() for x in k] == ["move-result v1", "const/4 v4, 0x2", "if-lt v1, v4, :cond_4"], k
m.replace_line("const/4 v4, 0x2", ["const/4 v4, 0x1"])
m.replace_line("if-lt v1, v4, :cond_4", ["if-eq v1, v4, :cond_4"])

# ---------------------------------------------------------------- VoiceNote
# 2.86.6: our listener (VoiceListen keeps every stretch of the note) and a segmented session
VN = "Lcom/starpilot/starview/VoiceNote;"
m = M("VoiceNote", "start(Ljava/io/File;Lkotlin/jvm/functions/Function1;)Ljava/lang/String;")
i = m.find("new-instance v9, Lcom/starpilot/starview/VoiceNote$start$1;")
j = m.find("invoke-direct {v9, p0}, Lcom/starpilot/starview/VoiceNote$start$1;-><init>(Lcom/starpilot/starview/VoiceNote;)V")
assert [x for x in instr_idx(m.lines) if x > i][0] == j
m.add(i, j + 1, [f"    invoke-virtual {{p0}}, {VN}->hybListener()Landroid/speech/RecognitionListener;\n", "\n",
                 "    move-result-object v9\n"])
m.insert_before("invoke-virtual {v4, v7}, Landroid/speech/SpeechRecognizer;->startListening(Landroid/content/Intent;)V",
                [f"invoke-virtual {{p0, v7}}, {VN}->hybIntent(Landroid/content/Intent;)V"])

# ---------------------------------------------------------------- 2.89.0: Galaxy's Google navigation (GoogleMaps)
GM = "Lcom/starpilot/starview/GoogleMaps;"
# the map's style: Google's when Galaxy's Map provider is Google (every path ends at :goto_0 / return-object v0)
m = M("MapPane$MapCanvas", "style()Ljava/lang/String;")
m.insert_before("return-object v0", [f"invoke-static {{v0}}, {GM}->style(Ljava/lang/String;)Ljava/lang/String;",
                                     "move-result-object v0"])
# the map's corner credit
m = M("MapPane$MapCanvas", "onDraw(Landroid/graphics/Canvas;)V")
m.insert_after('const-string v3, "\\u00a9 Mapbox \\u00a9 OpenStreetMap"',
               [f"invoke-static {{v3}}, {GM}->attribution(Ljava/lang/String;)Ljava/lang/String;", "move-result-object v3"])
# Tablet > Settings > Navigation map: the Google section at the end (v6 = this, v8 = col)
m = M("SettingsActivity", "tabletNavPage()Landroid/view/View;")
m.insert_before("return-object v4", [f"invoke-static {{v6, v8}}, {GM}->addTo(Landroid/app/Activity;Landroid/widget/LinearLayout;)V"])
# a shared link StarView couldn't read (Waze...): the comma's reading (p0 = the shared text, v4 = the place's ObjectRef)
m = M("MainActivity", "shareIntent$lambda$18(Ljava/lang/String;Ljava/lang/String;Lcom/starpilot/starview/MainActivity;)V")
m.insert_after(":cond_4", ["iget-object v1, v4, Lkotlin/jvm/internal/Ref$ObjectRef;->element:Ljava/lang/Object;",
                           "check-cast v1, Lcom/starpilot/starview/SharedPlace$Place;",
                           f"invoke-static {{p0, v1}}, {GM}->shared(Ljava/lang/String;Lcom/starpilot/starview/SharedPlace$Place;)"
                           "Lcom/starpilot/starview/SharedPlace$Place;",
                           "move-result-object v1",
                           "iput-object v1, v4, Lkotlin/jvm/internal/Ref$ObjectRef;->element:Ljava/lang/Object;"])

# ---------------------------------------------------------------- Galaxy's settings rows (StarPilot testing, Nov 18)
GMIR = "Lcom/starpilot/starview/GalaxyMirror;"
GROW = "Lcom/starpilot/starview/GalaxyRow;"
# the row's JSON as Galaxy presents it, before anything reads it (p2 = the JSON; "selected-profile", learnedValue)
m = M("GalaxyRow", "<init>(ILorg/json/JSONObject;)V")
m.insert_after(f"iput p1, p0, {GROW}->index:I",
               [f"invoke-static {{p0, p2}}, {GMIR}->row({GROW}Lorg/json/JSONObject;)Lorg/json/JSONObject;", "move-result-object p2"])
# the learned value beside a slider's value (v13 = the slider's header, v9 = the row)
m = M("GalaxySettingsView", "sliderRow(Lcom/starpilot/starview/GalaxyRow;)V")
i = m.find("invoke-direct {v8, v13, v9}, Lcom/starpilot/starview/GalaxySettingsView;->defaultButton(Landroid/widget/LinearLayout;"
           "Lcom/starpilot/starview/GalaxyRow;)V")
k = min(x for x in instr_idx(m.lines) if x > i and "addView" in m.lines[x])
assert m.lines[k].strip() == "invoke-virtual {v13, v0}, Landroid/widget/LinearLayout;->addView(Landroid/view/View;)V", m.lines[k]
m.add(k + 1, k + 1, [f"\n    invoke-static {{v13, v9}}, {GMIR}->learned(Landroid/widget/LinearLayout;{GROW})V\n"])
# Nov 18 (2) sync: Galaxy's settings pages have a wiki guide link in their header - after the back bar (v9 = this,
# v8 = the page's name)
m = M("GalaxySettingsView", "draw(Lorg/json/JSONObject;)V")
m.insert_after("invoke-direct/range {p0 .. p0}, Lcom/starpilot/starview/GalaxySettingsView;->backBar()V",
               ["invoke-virtual {v9, v8}, Lcom/starpilot/starview/GalaxySettingsView;->hybGuide(Ljava/lang/String;)V"])

# Nov 29 sync: Galaxy's Simple / Advanced - what GalaxyRow.visible gives goes through GalaxyMirror.visible (v4 = the
# list it returns; p1 = the page is above v15 with .locals 16, so v0 takes it first: nothing reads v0 after)
m = M("GalaxyRow$Companion", "visible(Ljava/lang/String;Ljava/util/List;)Ljava/util/List;")
i = m.find("return-object v4")
m.add(i, i, ["    move-object/from16 v0, p1\n\n",
             f"    invoke-static {{v0, v4}}, {GMIR}->visible(Ljava/lang/String;Ljava/util/List;)Ljava/util/List;\n\n",
             "    move-result-object v4\n\n"])
# the root page: the mode chip right after the screen is cleared (v9 = this), and its page links through
# GalaxyMirror.hubRows (v0 = parse's list or the empty one, both arrive at :cond_c)
m = M("GalaxySettingsView", "drawRoot(Ljava/lang/String;)V")
m.insert_after("invoke-virtual {v0}, Landroid/widget/LinearLayout;->removeAllViews()V",
               ["invoke-virtual {v9}, Lcom/starpilot/starview/GalaxySettingsView;->hybMode()V"])
m.insert_after(":cond_c", [f"invoke-static {{v0}}, {GMIR}->hubRows(Ljava/util/List;)Ljava/util/List;", "move-result-object v0"])

# ---------------------------------------------------------------- Nov 20 sync: the update's AGNOS step and its percent
# right before from70 stores progressPercent (v1 = the percent, v6 = the updater's "fast" progress, never reassigned)
FU = "Lcom/starpilot/starview/FastUpdate;"
m = M("FastUpdate", "from70(Lorg/json/JSONObject;)Lorg/json/JSONObject;")
m.insert_after(":goto_a", [f"invoke-static {{v6, v1}}, {FU}->hybPct(Lorg/json/JSONObject;I)I", "move-result v1"])

# ---------------------------------------------------------------- Nov 22 sync: automatic turns have their own switch
# (upstream's Automatic Turn Initiation, off by default) - the blinker page's two texts name it
m = M("SettingsActivity", "tabletBlinkerPage()Landroid/view/View;")
line = next(l.strip() for l in m.lines if l.strip().startswith('const-string v3, "With a destination: signals before each'))
assert line.endswith('Cancel on the blue card."')
m.replace_line(line, [line[:-1] + " The comma steers into the turn itself only with StarPilot\\'s Automatic Turn Initiation on"
                      " (Steering \\u203a Steering & Torque; off until you turn it on).\""])
line = next(l.strip() for l in m.lines if l.strip().startswith('const-string v2, "StarPilot\\\'s Turn Signal Guidance'))
old = "StarPilot\\'s Turn Signal Guidance (Steering \\u203a Steering and Torque, its on/off)"
assert old in line
m.replace_line(line, [line.replace(old, "StarPilot\\'s Automatic Turn Initiation (Steering \\u203a Steering & Torque, its on/off;"
                                        " off until you turn it on)")])
# 3.2.0: the switch "Follow StarPilot's prompts", right under the page's first note (v11 = the activity, v13 = the page)
m.insert_after(".line 1365", ["invoke-static {v11, v13}, Lcom/starpilot/starview/RoutePrompt;->hybRow("
                              "Landroid/app/Activity;Landroid/widget/LinearLayout;)V"])

# 3.2.1: the terminal takes the whole screen on a phone (TermRoom), right after it went into the frame (v0)
m = M("SettingsActivity", "open(Ljava/lang/String;)V")
m.insert_after("invoke-virtual {v3}, Landroid/webkit/WebView;->requestFocus()Z",
               ["invoke-static {v0}, Lcom/starpilot/starview/TermRoom;->opened(Landroid/widget/FrameLayout;)V"])

# ---------------------------------------------------------------- Nov 24 sync: Galaxy's row links (Tesla's add-on cable
# status row): the buttons go under a readout row, after it is added (p1 = the row; v1 is free after the addView)
m = M("GalaxySettingsView", "readoutRow(Lcom/starpilot/starview/GalaxyRow;)V")
m.insert_after("invoke-virtual {v1, v4, v2}, Landroid/widget/LinearLayout;->addView(Landroid/view/View;"
               "Landroid/view/ViewGroup$LayoutParams;)V",
               ["iget-object v1, p0, Lcom/starpilot/starview/GalaxySettingsView;->col:Landroid/widget/LinearLayout;",
                f"invoke-static {{v1, p1}}, {GMIR}->links(Landroid/widget/LinearLayout;{GROW})V"])

# ---------------------------------------------------------------- 2.95.3: a stop in the middle of a turn (TurnStop)
TS = "Lcom/starpilot/starview/TurnSignal;"
TSTOP = "Lcom/starpilot/starview/TurnStop;"
m = M("TurnSignal", "update(Lcom/starpilot/starview/TurnSignal$In;)V")
m.insert_at_start([f"invoke-static/range {{p0 .. p1}}, {TSTOP}->seen({TS}Lcom/starpilot/starview/TurnSignal$In;)V"])
m = M("TurnSignal", "finish(Ljava/lang/String;J)V")
m.insert_at_start([f"invoke-static {{p0, p1}}, {TSTOP}->veto({TS}Ljava/lang/String;)Z", "move-result v0",
                   "if-eqz v0, :hyb_finish", "return-void", ":hyb_finish"])

# ---------------------------------------------------------------- 2.98.1: the route turn's blinker ~105 ft before the turn
# (TurnLead.start answers for the whole method: 2.84.1's body is dropped, so no code is left unreachable)
m = M("TurnSignal$Companion", "startDistance(DDZD)D")
m.delete_range("invoke-virtual {p0, p1, p2}, Lcom/starpilot/starview/TurnSignal$Companion;->window(D)D", "return-wide v2",
               ["invoke-static/range {p1 .. p7}, Lcom/starpilot/starview/TurnLead;->start(DDZD)D", "move-result-wide v0",
                "return-wide v0"], keep_end=False)

# ---------------------------------------------------------------- 2.96.0: the comma's logs in the bookmark export
# (BookmarkLogs.hybExport does the whole export; null would fall through to 2.84.1's own)
BOOK = "Lcom/starpilot/starview/Bookmarks;"
BLOGS = "Lcom/starpilot/starview/BookmarkLogs;"
m = M("Bookmarks", "export(Landroid/content/Context;Z)Lkotlin/Pair;")
# after the ctx null check (an annotation comes first; v0 is free once the check is done, v1 is left alone)
m.insert_after("invoke-static {v1, v0}, Lkotlin/jvm/internal/Intrinsics;->checkNotNullParameter(Ljava/lang/Object;"
               "Ljava/lang/String;)V",
               [f"invoke-static/range {{p0 .. p2}}, {BLOGS}->hybExport({BOOK}Landroid/content/Context;Z)Lkotlin/Pair;",
                "move-result-object v0", "if-eqz v0, :hyb_export", "return-object v0", ":hyb_export"])

# ---------------------------------------------------------------- 2.96.0: the street check at a red light (BlinkerHold)
# v19 = the van's position (OsmRoads' local frame), v12/v13 = the heading; v5 - v7 are free until "blinker_turn"
BHOLD = "Lcom/starpilot/starview/BlinkerHold;"
m = M("BlinkerTurn", "tick(Lcom/starpilot/starview/Telemetry;Lcom/starpilot/starview/UiSettings;J)V")
m.insert_before('const-string v5, "blinker_turn"',
                ["move-object/from16 v5, v19", "move-wide v6, v12",
                 f"invoke-static {{v5, v6, v7}}, {BHOLD}->heading(Lkotlin/Pair;D)D", "move-result-wide v12"])
m.replace_line("sget-boolean v3, Lcom/starpilot/starview/BlinkerTurn;->mapped:Z",
               [f"invoke-static {{}}, {BHOLD}->mappedForNone()Z", "move-result v3"])

# ---------------------------------------------------------------- 2.97.0: End to End always on; the torque history
TH = "Lcom/starpilot/starview/TorqueHistory;"
E2E = "Lcom/starpilot/starview/EndToEnd;"
# the wheel's tap: the torque history instead of the End to End switch (the JSON it built is left unused)
m = M("MainActivity", "wireControls$lambda$134(Lcom/starpilot/starview/MainActivity;Landroid/view/View;Landroid/view/MotionEvent;)Z")
m.replace_line("invoke-virtual {v4, v0}, Lcom/starpilot/starview/DataClient;->control(Lorg/json/JSONObject;)V",
               [f"invoke-static {{p0}}, {TH}->hybWheelTap({MA})V"])
# voice "experimental" / "chill": no switch, the answer says why
m = M("MainActivity", "runVoice(Ljava/lang/String;)V")
for word in ("Chill mode", "Experimental on"):
  i = m.find(f'const-string v4, "{word}"')
  j = max(k for k in range(i) if "DataClient;->control(Lorg/json/JSONObject;)V" in m.lines[k])
  assert i - j < 6, (word, i, j)
  m.add(j, j + 1, ["    nop\n"])
  m.replace_line(f'const-string v4, "{word}"', ['const-string v4, "End to End is always on now"'])
# the Quick menu without its End to End tile
m = M("QuickPanel", "paint()V")
m.replace_line("invoke-static {v14}, Lkotlin/collections/CollectionsKt;->listOf([Ljava/lang/Object;)Ljava/util/List;",
               [f"invoke-static {{v14}}, {E2E}->quickTiles([Landroid/view/View;)Ljava/util/List;"])
# the parked home screen's mode button hidden right after its click listener is set (v0 = expBtn)
m = M("OffroadHome", "<init>(Landroid/content/Context;Lcom/starpilot/starview/OffroadHome$Actions;)V")
k = m.find("invoke-direct {v1, v6}, Lcom/starpilot/starview/OffroadHome$$ExternalSyntheticLambda5;-><init>(Lcom/starpilot/starview/OffroadHome;)V")
k = next(x for x in range(k, len(m.lines)) if "TextView;->setOnClickListener" in m.lines[x])
assert m.lines[k].strip().startswith("invoke-virtual {v0, v1}"), m.lines[k]
m.add(k + 1, k + 1, [f"    invoke-static {{v0}}, {E2E}->hide(Landroid/view/View;)V\n"])
# the old settings list's mode chooser: nothing to choose
m = M("CatalogPanel", "buildLongitudinalMode()V")
m.insert_at_start([f"invoke-static {{}}, {E2E}->modeChooserGone()Z", "move-result v0", "if-eqz v0, :hyb_longmode",
                   "return-void", ":hyb_longmode"])

# ---------------------------------------------------------------- 2.98.0: the Galaxy page never keeps a closed screen
MW = "Lcom/starpilot/starview/MemWatch;"
# GalaxyWebPool.get: the shared WebView built on the app's context (Chromium's autofill keeps the context it is built
# with: it kept the first settings screen alive, destroyed). v4 is written right after (move-object v4, v3).
m = M("GalaxyWebPool", "get(Landroid/content/Context;Ljava/lang/String;)Landroid/webkit/WebView;")
m.replace_line("invoke-direct {v3, p1}, Landroid/content/MutableContextWrapper;-><init>(Landroid/content/Context;)V",
               [f"invoke-static {{p1}}, {MW}->appContext(Landroid/content/Context;)Landroid/content/Context;",
                "move-result-object v4",
                "invoke-direct {v3, v4}, Landroid/content/MutableContextWrapper;-><init>(Landroid/content/Context;)V"])

# ---------------------------------------------------------------- 2.98.0: pairing a phone from the tablet
# DevicePanel's "Pair this tablet": a choice (scan the comma's code, or show it for a phone) instead of the scanner
m = M("DevicePanel", "buildDevice$lambda$88(Lcom/starpilot/starview/DevicePanel;)Lkotlin/Unit;")
m.replace_line("invoke-static {v0, v1, v2, v3, v2}, Lcom/starpilot/starview/PairScanner;->scan$default(Lcom/starpilot/starview/PairScanner;Landroid/app/Activity;Lkotlin/jvm/functions/Function0;ILjava/lang/Object;)V",
               ["invoke-static {v1}, Lcom/starpilot/starview/TabletPair;->tap(Landroid/app/Activity;)V"])
m = M("DevicePanel", "buildDevice()V")
m.replace_line('const-string v3, "Scan the StarView QR code on the comma (Settings \\u203a starview \\u203a show qr) so this tablet also works over Wi-Fi and after the comma\\\'s \\"usb needs key\\" is turned on."',
               ['const-string v3, "Scan the comma\\\'s code (on the comma: Settings \\u203a Device \\u203a StarView & StarLock), or show it here to pair a phone: StarLock, or StarView on a phone."'])

# ---------------------------------------------------------------- checks + output
for m in METHODS:
  for old, new in m.edits:
    check_regs(m, [l.strip() for l in new.splitlines()])
  uses_p0 = any("p0" in new and "p0" not in old for old, new in m.edits) or any(
      re.search(r"\{p0", n) for _, n in m.edits)
  if uses_p0 and m.p_written("p0"):
    raise SystemExit(f"{m.cls}->{m.sig}: p0 is written: {m.p_written('p0')[:3]}")
  # apply in order to be sure they apply
  t = m.text
  for old, new in m.edits:
    assert t.count(old) == 1, (m.cls, m.sig, old[:200])
    t = t.replace(old, new)

with open(OUT, "w") as f:
  f.write('"""Edits to 2.84.1\'s own smali (decisions.py "patch"): (class, method) -> [(old text, new text), ...].\n\n'
          'Each old text must be in that method exactly once (apktool 2.10.0\'s output of the 2.84.1 APK, so it is fixed); they\n'
          'apply in order. The new text only calls into a new method of ours ("hyb...", in our source next to the code it\n'
          'stands for, which calls it at the same place), swaps a constant or drops a few lines, so 2.84.1\'s code stays as it\n'
          'was around it. Written by app/hybrid/genpatch.py from anchors, which also checks registers and labels.\n"""\n\n'
          'PATCHES = {\n')
  for m in METHODS:
    f.write(f"  ({m.cls!r}, {m.sig!r}): [\n")
    for old, new in m.edits:
      f.write(f"    ({old!r},\n     {new!r}),\n")
    f.write("  ],\n")
  f.write("}\n")
print(f"{sum(len(m.edits) for m in METHODS)} edits in {len(METHODS)} methods")
