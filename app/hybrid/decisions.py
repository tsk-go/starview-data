"""Method by method, what ships in the classes we changed on purpose (see methodmerge.py).

METHOD_LEVEL: these classes (with their inner classes) are merged method by method; every method not listed in
DECISIONS ships as 2.84.1's own code.

DECISIONS: for each method our source changed since the recovery (changes.py diff), what ships:
  "build"            our build's method (small methods we rewrote; new methods are always ours and need no line)
  ("orig", digest)   2.84.1's code: our change only fixed the decompiler's copy, which 2.84.1 never needed
  ("patch", digest)  2.84.1's code with the edits in patches.py (a few smali lines calling into new methods of ours)
The digest is changes.py's for our source of that method when the decision was made: if the source changes again,
guard.py stops the build until the decision (and the patch) are looked at again.
"""

METHOD_LEVEL = {"MainActivity", "SettingsActivity", "MapPane", "HudEditor", "WheelButton", "UiSettings", "LaneSuggest",
                "VoiceNote", "LaneBrain", "GalaxyRow", "GalaxySettingsView", "FastUpdate", "OverlayView", "TurnSignal",
                "Bookmarks", "BlinkerTurn", "QuickPanel", "OffroadHome", "CatalogPanel", "GalaxyWebPool", "DevicePanel",
                "AetherGaugeView", "WeatherView", "SlcSourcesView", "ExtraViewsKt"}

# a source file that holds several classes: guard.py wants all of them in METHOD_LEVEL
FILE_CLASSES = {"ExtraViews": ("AetherGaugeView", "WeatherView", "SlcSourcesView", "ExtraViewsKt")}

DECISIONS = {
  "MainActivity": {
    "<init>()V": ("patch", "363599fe2d09"),
    "onCreate(Landroid/os/Bundle;)V": ("patch", "bb1973a9e79c"),
    "onNewIntent(Landroid/content/Intent;)V": ("patch", "946f37e86b44"),
    "floating_delegate$lambda$172(Lcom/starpilot/starview/MainActivity;)Ljava/util/List;": "build",
    "layoutMap(I)V": "build",
    "navTick(J)V": ("patch", "d308598f4b1a"),
    "navigateTo$lambda$177$lambda$176(Lcom/starpilot/starview/MainActivity;Ljava/lang/String;Lorg/json/JSONObject;)Lkotlin/Unit;": ("patch", "7299839d73ef"),
    "openMap()V": ("orig", "645fd8d44b5f"),
    "setDestinationNow$lambda$181(Lcom/starpilot/starview/MainActivity;Lorg/json/JSONObject;)Lkotlin/Unit;": ("patch", "da183b947a9a"),
    "shareIntent$lambda$18(Ljava/lang/String;Ljava/lang/String;Lcom/starpilot/starview/MainActivity;)V": ("patch", "8433d99f8e9a"),
    "setupMapFrame()V": ("patch", "2c996dd965fb"),
    "setupMapFrame$lambda$215(": ("orig", "ad0c9e0644a8"),
    "startHudEdit()V": ("patch", "27d3b9e1d510"),
    "stopHudEdit()V": ("patch", "82e40d3c8e1b"),
    "syncScene(Z)V": ("patch", "84864b415930"),
    "wireControls$lambda$136(": "build",
    "wireControls$lambda$134(Lcom/starpilot/starview/MainActivity;Landroid/view/View;Landroid/view/MotionEvent;)Z": ("patch", "49ca44d30318"),
    "runVoice(Ljava/lang/String;)V": ("patch", "dd814cbe36ed"),
  },
  "MainActivity$uiTick$1": {
    "run()V": ("patch", "31a71d26582e"),
  },
  "MapPane": {
    "<init>(Landroid/content/Context;Lcom/starpilot/starview/MapPane$Host;)V": ("patch", "048b5f0d357e"),
    "fillLook(Landroid/widget/LinearLayout;)V": ("patch", "83a7b04eda92"),
    "fillRoutes(Landroid/widget/LinearLayout;)V": ("patch", "95421cf5f1d8"),
    "goWithLooked$lambda$33(Lcom/starpilot/starview/MapPane;Ljava/lang/String;)Lkotlin/Unit;": ("patch", "f8eb9f7ce999"),
    "refreshBars()V": ("patch", "e52aa17dc6f2"),
  },
  "MapPane$Banner": {
    "onDraw(Landroid/graphics/Canvas;)V": ("patch", "873fcc71eb73"),
  },
  "MapPane$MapCanvas": {
    "onDraw(Landroid/graphics/Canvas;)V": ("patch", "fa7dff4d661f"),
    "style()Ljava/lang/String;": ("patch", "974f6617827e"),
    "stroke(Landroid/graphics/Canvas;Lcom/starpilot/starview/Nav$Line;IIFID)V": ("patch", "553cb97b7c92"),   # 3.1.1: Fresh
  },
  "SettingsActivity": {
    "areas()Ljava/util/List;": ("patch", "daa27f5f3019"),
    "homeAreas()Landroid/view/View;": ("patch", "fb10e029d54e"),   # 3.0.0: the Routes tab's tile
    "open(Ljava/lang/String;)V": ("patch", "db75a770b9ae"),   # 3.2.1: the terminal's whole screen on a phone (TermRoom)
    "buildPageUnsafe(Ljava/lang/String;)Landroid/view/View;": ("patch", "9d894baf177d"),
    "catalogPage(Ljava/lang/String;Z)Landroid/view/View;": ("orig", "cc736eb6e3f0"),
    "tabletAboutPage()Landroid/view/View;": ("patch", "10cee18e6a78"),
    "tabletBlinkerPage()Landroid/view/View;": ("patch", "656acdb11673"),
    "tabletNavPage()Landroid/view/View;": ("patch", "4a2c842277c1"),
    "tabletNavPage$lambda$254(Lcom/starpilot/starview/UiSettings;)Z": ("patch", "4ac2bfb2b9bc"),
    "tabletNavPage$lambda$255(Lcom/starpilot/starview/UiSettings;Z)Lkotlin/Unit;": ("patch", "96487089a5bf"),
    "tabletVoicePage()Landroid/view/View;": ("orig", "4064ec1fde65"),
    "tabletVoiceStudioPage$lambda$397$lambda$383$lambda$382(": ("orig", "0a3d255484af"),
    "uiGroupPage(Ljava/lang/String;)Landroid/view/View;": ("patch", "dd6eaa5d0550"),
    # Nov 30 sync: the Sounds page's extra section is our SoundPacks (Galaxy's new Remove) instead of GalaxyExtras'
    "galaxyPage$lambda$15(Lcom/starpilot/starview/SettingsActivity;Landroid/widget/LinearLayout;)Lkotlin/Unit;": "build",
  },
  "HudEditor": {
    "<init>(Landroid/content/Context;Landroid/widget/FrameLayout;Lcom/starpilot/starview/HudLayout;Lkotlin/jvm/functions/Function0;Lkotlin/jvm/functions/Function0;)V": ("patch", "cae2fcf44197"),   # 2.98.0: the split from PhoneMode
    "editTab()V": ("patch", "6adb955b3e04"),   # 2.90.14: + hybOwnPanel (the road arrow)
    "editTab$lambda$43(Lcom/starpilot/starview/HudEditor;Lcom/starpilot/starview/HudLayout$State;)Lkotlin/Unit;": ("patch", "e0e8718256a3"),
    "panel(Landroid/content/Context;)Landroid/view/View;": ("patch", "a0136263f62a"),
  },
  "HudEditor$Preview": {
    "onTouchEvent(Landroid/view/MotionEvent;)Z": ("patch", "43e2c75aa7e8"),
  },
  "WheelButton": {
    "onDraw(Landroid/graphics/Canvas;)V": ("patch", "32da48ff2553"),   # 2.95.0: TorqueWheel.hybDraw first
  },
  "UiSettings": {
    "<clinit>()V": "build",
  },
  "LaneSuggest": {
    "exitDue(Lcom/starpilot/starview/LaneSuggest$In;J)Z": ("patch", "e115f51b7f09"),
  },
  "LaneBrain": {
    "answer()V": ("patch", "48e94868aa19"),
    "edges$side$12(Lcom/starpilot/starview/LaneBrain;FJILcom/starpilot/starview/LaneBrain$Vote;FFFLcom/starpilot/starview/LaneMarks$Mark;F)V": ("patch", "e5fc79ddb7c7"),
    # 2.90.6: with the RTK fix placing us, the card's count is the Scene's (hybCount) and its title counts through lanes
    # and adds the turn lanes (hybLabel)
    "laneCount()Lkotlin/Pair;": ("patch", "7f5da679f49e"),
    "label()Ljava/lang/String;": ("patch", "20194559f73c"),
    # 2.90.7: a ramp the route takes that opens straight off the edge lane is no exit lane (hybModel)
    "roadModel(Lcom/starpilot/starview/LaneBrain$Road;Lcom/starpilot/starview/LaneBrain$RoadInfo;)Lcom/starpilot/starview/LaneBrain$RoadModel;": ("patch", "4324506970cb"),
  },
  # 2.90.1: Galaxy's settings rows as StarPilot's Nov 18 testing update presents them (GalaxyMirror)
  "GalaxyRow": {
    "<init>(ILorg/json/JSONObject;)V": ("patch", "d6102427f348"),
  },
  # Nov 29 sync: Galaxy's Simple / Advanced hides advanced settings (GalaxyMirror.visible)
  "GalaxyRow$Companion": {
    "visible(Ljava/lang/String;Ljava/util/List;)Ljava/util/List;": ("patch", "7b42eaf182a7"),
  },
  "GalaxySettingsView": {
    # Nov 29 sync: the mode chip on the root page and its page links filtered the same way (hybMode, hubRows)
    "drawRoot(Ljava/lang/String;)V": ("patch", "8be852cd67a7"),
    "sliderRow(Lcom/starpilot/starview/GalaxyRow;)V": ("patch", "add69477ed90"),
    # Nov 18 (2) sync: the wiki guide link after the back bar (hybGuide)
    "draw(Lorg/json/JSONObject;)V": ("patch", "ffbd7674e8c5"),
    # Nov 24 sync: Galaxy's link buttons under a readout row (GalaxyMirror.links)
    "readoutRow(Lcom/starpilot/starview/GalaxyRow;)V": ("patch", "ce2392ca0869"),
  },
  # Nov 20 sync: the update's AGNOS step shows its own percent (hybPct)
  "FastUpdate": {
    "from70(Lorg/json/JSONObject;)Lorg/json/JSONObject;": ("patch", "e392bb7d8a07"),
  },
  "AetherGaugeView": {
    "onDraw(Landroid/graphics/Canvas;)V": ("patch", "003c00db4812"),   # 3.1.1: Fresh
  },
  "OverlayView": {
    "drawBorder(Landroid/graphics/Canvas;)V": ("patch", "5d522bdc6b61"),   # 2.92.0: StatusEdge.hybDraw first
    "drawLead(Landroid/graphics/Canvas;Lcom/starpilot/starview/Lead;DIZ)V": ("patch", "c1d6498d8994"),   # 3.1.1: Fresh
    "drawPathEdges(Landroid/graphics/Canvas;[F[F)V": ("patch", "3f855ccfc7e4"),
    "drawPoly(Landroid/graphics/Canvas;[FLandroid/graphics/Paint;)V": ("patch", "79c997c108e8"),
  },
  "Bookmarks": {   # 2.96.0: the comma's logs in each bookmark's folder (BookmarkLogs)
    "export(Landroid/content/Context;Z)Lkotlin/Pair;": ("patch", "46b456f55cad"),   # BookmarkLogs.hybExport does it all
  },
  "BlinkerTurn": {   # 2.96.0: the street check at a red light (BlinkerHold)
    "tick(Lcom/starpilot/starview/Telemetry;Lcom/starpilot/starview/UiSettings;J)V": ("patch", "5aed8fee3309"),
  },
  "TurnSignal": {   # 2.95.3: a stop in the middle of a turn is not its end (TurnStop)
    "update(Lcom/starpilot/starview/TurnSignal$In;)V": ("patch", "fcf278bd00de"),   # TurnStop.seen first
    "finish(Ljava/lang/String;J)V": ("patch", "31e4e0c900ef"),   # TurnStop.veto may refuse a "turned"
  },
  "TurnSignal$Companion": {   # 2.98.1: the route turn's blinker ~105 ft before the turn (TurnLead)
    "startDistance(DDZD)D": ("patch", "91a1f9ac4130"),   # TurnLead.start answers for it
  },
  "VoiceNote": {
    "start(Ljava/io/File;Lkotlin/jvm/functions/Function1;)Ljava/lang/String;": ("patch", "68e8f99ee3f0"),
    "wavHeader(Ljava/io/File;JI)V": ("orig", "1157c101540a"),
  },
  "QuickPanel": {
    "paint()V": ("patch", "0b00457232fa"),
  },
  "OffroadHome": {
    "<init>(Landroid/content/Context;Lcom/starpilot/starview/OffroadHome$Actions;)V": ("patch", "4564a2880e1a"),
  },
  "CatalogPanel": {
    "buildLongitudinalMode()V": ("patch", "7478eed9911d"),
  },
  "GalaxyWebPool": {
    "get(Landroid/content/Context;Ljava/lang/String;)Landroid/webkit/WebView;": ("patch", "8dca962b9abf"),   # 2.98.0: on the app context (memory)
  },
  "DevicePanel": {
    "buildDevice()V": ("patch", "83f0c762357f"),   # 2.98.0: "Pair this tablet"'s description
    "buildDevice$lambda$88(Lcom/starpilot/starview/DevicePanel;)Lkotlin/Unit;": ("patch", "ac8c19392779"),   # TabletPair.tap
  },
}
