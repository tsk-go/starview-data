# Tools used to recover and check the StarView source

None of this is built or shipped; it lives outside `app/`, so pushing it never starts the release workflow.

## `cmp/` and `scan/`: is the rebuilt code the same as the 2.84.1 APK?

The Java in `app/` was decompiled (jadx, Vineflower where jadx failed) from the 2.84.1 APK. Decompilers make mistakes
that compile cleanly, so every method was compared with the original bytecode. Work folder `S` (any scratch folder):

1. Original listings: unzip the 2.84.1 APK into `$S/jadx/dex`, then `dexdump -d classes*.dex > classesN.txt` there
   (`/opt/android-sdk/build-tools/34.0.0/dexdump`).
2. Rebuild listings: `./gradlew :app:assembleDebug`, unzip `app/app/build/outputs/apk/debug/app-debug.apk` into `$S/rb`
   and dexdump it the same way.
3. `python3 cmp/dexparse.py orig.pkl $S/jadx/dex/classes*.txt` and `python3 cmp/dexparse.py rb.pkl $S/rb/classes*.txt`.

Then, from `cmp/`:
- `cmp.py` / `cmp2.py` / `cmpm.py`: calls and strings per method, original vs rebuild.
- `cmpcast.py`, `cmpcast2.py [--strict]`: casts per method (value source -> cast type). This found the 2.84.2 start-up
  crash (a GPS fix cast to a collection) and its look-alikes.
- `cmparith.py`, `cmparith2.py`: division / conversion / long-vs-int opcodes per method (int division where the original
  divided decimals: blank map tiles in 2.85.0; int overflow where the original used long).

From `scan/` (source scanners, run on `app/app/src/main/java/com/starpilot/starview`):
- `bc.sh Class method [n]` / `bcr.sh`: one method's original / rebuilt bytecode, compact.
- `onceloop.py`: loops whose body always exits (`Nav.decodePolyline` returned after one point: every route empty).
- `dupinc.py`: an if-block repeating the loop step. `skipinc.py`: a `continue` that skips the loop step (the endless
  loop in `LaneAhead.findDrop`, the 2.85.4 freeze). `divlines.py`: divisions to review.
- `castsrc.py DIR`: every explicit collection cast on a reused decompiler variable with that variable's last assignments
  (the 2.85.6 audit after the Presets crash).

## `render/`: pictures of views without the tablet

`PicTest.kt` renders StarView's own views (wheel, see-through map, the whole screen editor) to PNG with Robolectric, so a
change can be shown to the owner before it's built. To use it, copy it to `app/app/src/test/java/com/starpilot/starview/`
and add to `app/app/build.gradle.kts` (never commit these):

```kotlin
// inside android { }
testOptions { unitTests.isIncludeAndroidResources = true; unitTests.all { it.systemProperty("robolectric.offline", "true"); it.systemProperty("robolectric.dependency.dir", file("build/robo").absolutePath); it.systemProperty("picOut", "/some/folder"); it.maxHeapSize = "3g" } }
// inside dependencies { }
testImplementation("junit:junit:4.13.2")
testImplementation("org.robolectric:robolectric:4.14.1")
```

`build/robo/` needs `android-all-instrumented-15-robolectric-12650502-i7.jar` (fetch it through a Gradle configuration;
Maven Central rate-limits Robolectric's own downloader). Run `./gradlew :app:testDebugUnitTest --offline --tests
com.starpilot.starview.PicTest`. The tablet is 1472 x 920 dp at density 2.0 (qualifiers `w1472dp-h920dp-land-xhdpi`).

## `render/routes_page/`: the Routes tab's page (3.0.0) in Chrome

`app/app/src/main/assets/routes.html` is Galaxy's own Routes page plus StarView's panel, so it runs in a browser against
Galaxy's real web folder: `python3 server.py <openpilot>/openpilot/starpilot/galaxy/web <app>/app/src/main/assets/routes.html 8082 &`
(a stand-in Galaxy: seven made-up drives, an idle replay owner), then `python3 check.py` (the list, a drive, the panel,
Galaxy's replay start armed first with the pieces, the tablet's screen, back) and, with `HANG_START=1` on the server,
`python3 pics.py OUT_DIR` (pictures with StarView's colours: `theme.py <app>/.../starview > theme.css` first). `bridge.js`
stands in for RoutesPage's `StarViewRoutes`. The native side's own checks and pictures: `render/RoutesPicTest.kt`.
`python3 check_exports.py <galaxy web> <routes.html>` (3.0.1; starts the stand-in itself) runs Galaxy's Export segment in
three worlds: `EXPORT=1` (it renders 4 s, then Galaxy's MP4 link), `CAR_ON=1` and `STORAGE_LOW=1` (the comma refuses, as
with the car on or a comma kept full; Galaxy's page clears its own error, the page's banner says why).

## `run_stubbed.py`: the comma's StarView tests on a PC

`PYTHONPATH=<openpilot>:<openpilot>/opendbc_repo python3 run_stubbed.py -q <test file>` stubs the compiled modules a PC
lacks (msgq, params) so starviewd's tests import.

## `render/LaneSceneTest.kt`: the new Scene view on a recorded drive

The 2.87.0 Scene view (LaneSceneView, with LaneMap and LaneFit) run off the tablet on a real drive, to show the owner
before a release. Data (never in git - it holds where the car drove): `render/lane_conv.py OSM_DIR EXPORT.json.gz DIR`
makes `DIR/osm_all.json` from OpenStreetMap extracts (`api.openstreetmap.org/api/0.6/map?bbox=...`) and
`DIR/drive_<window>.json` from the comma's lane export (modelV2 lines, GPS, radar per segment). `DIR/picks.txt` lists
the moments, one per line:
`window,YYYY-MM-DD HH:MM:SS (Eastern),name[,day][,cars][,nan][,lcL|lcR][,lanes=L:R[:E]][,nomap][,top][,zoom=D][,tilt=E]`
(`top` adds a bird's-eye check of the fit, `cars` three hand-placed cars, `nan` two cars with the detector's NaN
distance / heading, `lcL` / `lcR` a lane change to that side, `lanes=L:R[:E]` the lane card's count, `nomap` camera
only). Set up like PicTest, plus `it.systemProperty("laneData", DIR)`, and run with `--rerun` (Gradle doesn't see
picks.txt change). Each moment replays LaneMap + LaneFit over the 90 s before it.

## `render/sv_export.py` + `render/lane_conv.py`: a stretch of drive for the replays (2.90.2)

`sv_export.py NAME T0 T1` runs on the comma (copied to `/data/sv_export.py`; run parked - it reads the rlogs, nice 19,
idle I/O): unix times T0..T1, the 90 s before for warming up. It writes `/data/starview/export_NAME.tar.gz` with the
model's lines / edges / path / lead, the comma's GPS, the RTK receiver's fix as the comma passed it on
(`starpilotNavigation.phoneGps`, from Nov 18), the radar lead and the blinkers at 4 a second, the OpenStreetMap
extract around it and each segment's `qcamera.ts`. `lane_conv.py OSM_DIR EXPORT.json.gz DIR` turns it into LaneSceneTest
/ SceneSeqTest data (`DIR/osm_all.json`, `DIR/drive_NAME.json`; a frame carries `rtk` [lat, lon, accuracy, bearing,
speed] when there was a fix within 0.6 s). Run the converter with `python3 -I` on the extracted files in a folder of
their own. The exports hold where the car drove: never in git.

## `steer/sv_steer_export.py`: openpilot's steering on stretches of a drive (Nov 19)

`sv_steer_export.py NAME T0 T1 [T0 T1 ...]` runs on the comma (copied to `/data/sv_steer_export.py`; run parked -
streamed rlogs, nice 19, idle I/O). For finding a wobble: the model's curvature and path, controlsState's desired and
actual curvature with the torque controller's p / i / f / output, carControl / carOutput, the steering angle, rate,
driver and EPS torque, yaw rate, the live steering ratio / torque / delay estimates, starpilotLateralState and the
steering settings; fast signals at 50 a second, columns per message (`services.carState.angle` ...). Drives older than
the comma keeps come from the EXTDATA stick: it takes the log archive's lock, mounts the stick read-only and unmounts it
again. Writes `/data/starview/steer_NAME.json.gz`: no positions, but drive data - never in git.

## `steer/sv_steer_train.py`: how the van really steers, for training its own steering network (Dec 27)

`sv_steer_train.py [HOURS]` runs on the comma, parked (copied to `/data/sv_steer_train.py`; nice 19, 4 workers, stops when
the car starts and goes on from there the next time): every drive on the comma, then those on the EXTDATA stick when it is
there, newest first, until HOURS (12) of openpilot steering. Keeps only those stretches, 20 rows a second: speed, the curve
driven and asked, the force sent / asked / measured by the EPS, the driver's hand, wheel angle and rate, road tilt, the
model's planned sideways acceleration 0.3 - 1.5 s ahead. Writes `/data/starview/steer_train.npz` (25 MB at most, about 1.8 MB
an hour): no positions, no dates, but drive data - never in git. `steer_train_parts/` beside it can be deleted afterwards.

## `render/SceneSeqTest.kt`: the Scene view as a film of a recorded drive (2.90.0)

Pictures of single moments (LaneSceneTest) can't show a road that jumps; this replays whole stretches of a drive at 10
frames a second. Same data folder as LaneSceneTest, plus `DIR/seq.txt`, one stretch per line:
`window,YYYY-MM-DD HH:MM:SS (Eastern),seconds,name[,day][,flip][,spin][,rtk][,city][,lights=F[:G]][,zoom=D][,tilt=E]`
(`flip`: the lane card changes its mind as in the owner's Nov 17 video, `spin`: three made-up detected cars whose
guessed heading flickers; 2.90.2: `rtk` the RTK receiver's fix where the export has it (accuracy no better than 1.6 ft,
as LaneFit takes it), else a stand-in - standing still, the comma's fix averaged over the stop with 3 ft accuracy,
moving, the comma's own - `city` the cars the detector saw parked on Nov 18,
`lights=F[:G]` two traffic lights F m ahead 16 ft right and G m ahead 30 ft left when the stretch starts, fixed in the
world, `zoom=` / `tilt=` the camera farther back / higher). Set up like PicTest with
`it.systemProperty("picOut", System.getenv("PIC_OUT") ?: "/tmp")`, `it.systemProperty("laneData",
System.getenv("LANE_DATA") ?: "/tmp")` and `it.maxHeapSize = "3g"`, then
`SEQ_MODES=before,anchor PIC_OUT=OUT LANE_DATA=DIR ./gradlew :app:testDebugUnitTest --offline --rerun --tests
com.starpilot.starview.SceneSeqTest`. Modes: `before` (2.89: every frame from that instant's guess), `after`
(SceneSteady over LaneFit, never released), `anchor` (2.90.0: LaneAnchor + LaneRibbon). It writes
`OUT/<name>_<mode>/NNNN.png` and `OUT/<name>.txt` (when the drawn lane changed, every time the road ahead was laid
again and why; `ANCHOR_LOG=1` adds LaneAnchor's line at every step). Two numbers to watch after a change: "the road
ahead was laid N times" (once, plus once per fork really taken the other way) and the count of sudden picture changes
(mean absolute difference of consecutive frames at 320 x 200 above 5: 2.89 gave 4 - 21 per stretch, 2.90.0 0 - 1).
A film for the owner: `ffmpeg -framerate 10 -i OUT/<name>_before/%04d.png -framerate 10 -i OUT/<name>_anchor/%04d.png
-filter_complex "[0]scale=960:600[a];[1]scale=960:600[b];[a][b]vstack" -pix_fmt yuv420p film.mp4`.

## `render/AdvIconPicTest.kt`: Galaxy's advanced mark (3.0.2)

The sliders icon (AdvIcon) at six moments of its 5.6 s drift, its plain colour, and the Simple / Advanced chip in both
modes (`adv_phases.png`, `adv_chip.png`). Set up like PicTest.

## `render/OursStarPicTest.kt`: our star beside Galaxy's settings (3.0.3)

Draws pages from a file of rows (`picRows`, default `/tmp/ours_pages.json`: {page: [title, rows]}) made with the comma's own
`galaxy/settings.py` `_projection` and `starview/ours.py` (import them with `raylib_nb`, `openpilot.starpilot.ui.raylib` and
`pyray` stubbed): torque, lane, standard, power, lane_change, display, data. Set up like PicTest. Checks that every row the
comma marks has its star and no other has one, and what a tap says; pictures `ours_<page>.png`.

## `render/GalaxyRowsTest.kt`: Galaxy's settings rows (2.90.1)

GalaxyMirror on rows built the way Galaxy's `settings.py` `_projection` sends them: the global acceleration / deceleration
profile selectors (`displayScale` "selected-profile": "StarPilot Default" shown as "Normal", not offered, the Default
button by the saved values) and a Developer Parameters slider's `learnedValue`; `page()` draws a page with them through
GalaxySettingsView's own `draw` into `OUT/galaxy_rows.png`. Set up like PicTest, then `PIC_OUT=OUT ./gradlew
:app:testDebugUnitTest --offline --rerun --tests com.starpilot.starview.GalaxyRowsTest`.

## `render/NavCardPicTest.kt`: the turn card, "Where to?" / "End" and the route list's "via" (2.90.9)

Checks `NavOverlay.street` (the street from an instruction, without "Turn left onto") and `NavVia.fromSteps` (a Google
route's main roads from its steps), then draws the turn card at the owner's size and the default one
(`OUT/card_*_owner.png`, `card_*_default.png`), both states of the driving screen's button (`btn_where.png`,
`btn_end.png`) and the route list through MapPane's own `fillRoutes` (`routes.png`). Set up like PicTest, then
`PIC_OUT=OUT ./gradlew :app:testDebugUnitTest --offline --rerun --tests com.starpilot.starview.NavCardPicTest`.

## `render/ArrivalPicTest.kt`: the arrival card (2.90.14)

The turn card from 500 ft before the destination - the house number big, the street, the town, which side - drawn by
the real NavCardView for six made-up places (a saved "Home", a plain address, arrived, a business, a long street, a place
without a house number), at the owner's size and the default one: `OUT/arrive_*_owner.png`, `arrive_*_default.png`. Set
up like PicTest, then `PIC_OUT=OUT ./gradlew :app:testDebugUnitTest --offline --rerun --tests
com.starpilot.starview.ArrivalPicTest`. The Scene's house-number label on a recorded drive: `SceneSeqTest`'s flag
`arrive=M:SIDE:LABEL` (the destination M metres ahead at the stretch's start, SIDE 1 right / -1 left). The address
reading itself: `unit/ArrivalTest.kt`.

## The road arrow (2.90.14)

- On a recorded drive in the Scene: `SceneSeqTest`'s flag `turn=FILE`, FILE in the data folder holding the route as
  `{"type", "mod", "turnM", "lat": [...], "lon": [...]}` (Mapbox's maneuver type and modifier, the instruction's place
  in metres along that line). `ARROW_PHASE=0.55` holds the running light still, `ARROW_PHASE=replay` runs it by the
  drive's own clock (for a film).
- In the camera view: `render/RoadArrowCameraPicTest.kt` draws it with RoadArrowPainter as the camera view does (its
  stretch along the road far off, `RoadArrowCameraView.inPicture`'s trim, the house-number label) on still frames of
  the owner's camera (`DIR/cam_city.jpg`, `cam_hwy.jpg`, never in git) with a camera fitted to each by hand:
  `PIC_OUT=OUT LANE_DATA=DIR ./gradlew :app:testDebugUnitTest --offline --rerun --tests
  com.starpilot.starview.RoadArrowCameraPicTest` -> `OUT/cam_*.png`; `CAM_PHASES=0,0.05,...` for a film's frames.
- The screen editor's card: `render/RoadArrowPanelPicTest.kt` draws the editor with "Navigation - road arrow" picked
  (top and scrolled to the bottom, a few colours) and the widget list: `OUT/editor_arrow*.png`.
- The numbers: `unit/RoadArrowTest.kt` (which instructions get one, a turn's shape, the camera view's trim, a car ahead).

### The Model confidence widget (2.93.0)

`render/ConfidencePicTest.kt`: the bar in its five states (sure, unsure, very unsure, openpilot off, overriding) as transparent PNGs at 100 % (`OUT/conf_<state>.png`, to lay over a screen picture), and the screen editor with it picked (`OUT/editor_confidence.png`). `unit/ConfidenceViewTest.kt`: the comma's colours and the marks, drawn only while driving, the bar filling with the value, the Edit tab, its place in the widget list.

`render/WipersPicTest.kt` (2.94.0): the Wipers pill in its states - Auto on LO / HI / single wipes / dry glass / backing off for the stalk, Watch only, Off, right after a tap - as transparent PNGs at 100 % (`OUT/wipers_<state>.png`), and the screen editor with it picked (`OUT/editor_wipers.png`, and `editor_wipers_long.png` 4200 px tall to show its whole Edit tab). `unit/WipersViewTest.kt`: the comma's status in words and colours, the blade swinging only while the wipers run, drawn only while driving, short tap answers, the settings and the Edit tab, its place in the widget list.

`render/TorqueWheelPicTest.kt` (2.95.0): the torque wheel in six moments (420 left, 2,140 right still ramping, full force with Always On Lateral, experimental, not steering, % of max) as transparent PNGs at its 120 dp (`OUT/tw_<n>.png`) and at 2x (`tw_<n>_big.png`), the plain button with the torque wheel off (`tw_plain.png`), the screen editor with the wheel picked (`editor_wheel.png`, the wheel's editor sample) and its whole Edit tab (`panel_wheel.png`). `unit/TorqueWheelTest.kt`: the hub's words, the glide and the 5 s peak, the scale and mode colour from the comma, LEDs on the pushed side in their zone colours, the hub not moving by one pixel while the wheel turns, the plain button when it's off, the settings, the Edit tab.

## `unit/`: plain JVM tests of single pieces

`SceneSteadyTest.kt`, `LaneAnchorTest.kt`, `LaneRibbonTest.kt` (2.90.0, the Scene view; Robolectric as for PicTest, no
drive data): SceneSteady's holds (the lane card's count, a line dropping out, a line's paint, a car's facing, the speed
sign); LaneAnchor on a made-up 3-lane road (the lane card changing its mind, driving across a line, a wrong start, no
GPS under a bridge); LaneRibbon on made-up maps of the places where the map's own lines are wrong - a lane more and a
lane fewer, an exit the map starts at the middle of the road, ramps it ends there (one lane, two lanes from either
side, one brought in over 500 ft in short pieces), and how much of the road behind us is drawn. Each LaneRibbon test
drives the map at 34 mph with LaneAnchor placing us and checks the thread for bends that aren't there and the lane
we're put in. 2.90.2: LaneAnchor parked at the curb and pulling out, standing still with the GPS heading the wrong way
round, waiting at a crossing (not parked); LaneRibbon through a left-turn bay (no swing), a cross street's rounded
corners (and their asphalt going round the same way as the road's), a street going off on one side only. 2.90.5 /
2.90.6: LaneAnchor following a lane change by the RTK fix (also across a cut in the map's road), a fix jumping where
the car didn't go, a change no one counted put right by the fix, the lane card given our lane unless the camera shows
the map's lanes off. Run:
`./gradlew :app:testDebugUnitTest --offline --rerun --tests com.starpilot.starview.LaneRibbonTest` (likewise the other
two).

`ExitTakeTest.kt` (2.90.7): taking the route's exit from our own lane on a made-up parkway shaped like the owner's exit
(an on-ramp joining 1000 ft before the split, the ramp opening off the right lane 150 ft before it): the signal ~5 s
before the opening, the move only inside it, none without room or with a car in the blind spot, nothing from the middle
lane (but the card knows there's no exit lane), an exit lane left to the old way, the set speed capped to 35 mph.
`SceneSeqTest`'s flag `exit=LAT:LON:SIDE:M` (the route's exit at that point plus M m) runs ExitTake on a recorded drive
and logs its steps ("exit ..." lines).

`SoftwareAgnosTest.kt` (Nov 20 sync): the Software page shows the update's new AGNOS step with its own percent (`FastUpdate.hybPct`, patched into 2.84.1's `from70`); the other steps as before.

`LaneMapFetchTest.kt` (2.90.10): the Scene's map squares in time, with local stand-ins for the map servers - a server
that takes long has the next one asked after 6 s (and the one that answered is asked first next time), one saying it's
busy is passed at once, an answer the server broke off is never kept, the square nearest the car goes first and ones
far behind are let go, the route brings every square along it. LaneRibbonTest (2.90.10): a long road piece reaching past
the map built around us goes on once the map is built again.

`LaneCardFollowTest.kt` (2.90.6): the lane card with the Scene's lane by the RTK fix - its lane and count are the
Scene's whatever its own count and the survey's say, through lanes counted and the turn lanes added after them ("Lane
1 of 3 + turn lane ←", "Left turn lane (left of 3 lanes)"), which lanes are for turning only; without it, its own.

`ExitGuardTest.kt` (2.87.1): when the route's exit may signal by itself, on a made-up lane tracker (the Nov 12 left
fork: sure of no lane on the left, then "maybe one" right before the fork). Copy into
`app/app/src/test/java/com/starpilot/starview/`, add Robolectric as for PicTest (LaneBrain is plain Java but needs the
Android stubs) and run `./gradlew :app:testDebugUnitTest --offline --tests com.starpilot.starview.ExitGuardTest`.

`EdgeRoomTest.kt` (2.89.3): a road edge past a sure lane count is a wide shoulder (`LaneBrain.hybEdgeRoom`), on the
lane tracker itself fed the camera's edge as `edges()` does - same setup as ExitGuardTest.

`SpeedAlertTest.kt` (2.88.0): the speed limit warning's list and when its sound plays, every sound written as a WAV
file by the app's own code (AlertSounds, once and 3 times) and a picture of its settings section, into `-DpicOut`.

## `scene2/`: the road users' pictures in assets/scene2

LaneSceneView draws cars, people, signs and the van from pictures of the old Scene's own 3D models (assets/models):
`sprites.html` (three.js 0.169.0 in `node_modules`, `models` -> assets/models, served on 127.0.0.1:8765) renders each
model from 3 heights and 21 turns, the van from the chase camera at 12-48 deg; `gen.sh` runs it through Playwright
(`run.js`), `pack.py OUT` packs WebP sheets and `sprites.json`; `sheet.py` makes a contact sheet to look at. truck.glb and
bus.glb face backwards in their files (`flip=1`).

## `skia_memory/bench.py`: what a shape leaves behind in the renderer's memory (3.1.1)

Draws each kind of shape the app uses 200 times, a little different each time, with Skia's own GPU renderer (what Android
draws with) and prints what stays behind per frame: 0 is right, anything else fills the tablet's graphics memory. Setup in
the file. `render/FreshPicTest.kt` checks that Fresh's drawing looks the same.

## `pedals/sv_pedals.py`: how gas and brakes really went, for making them smoother (Dec 28)

`sv_pedals.py [HOURS]` runs on the comma, parked (nice 19, 4 workers; stops when the car starts, goes on when run again).
The last HOURS (24) of drives, and from everything older still on the comma the highway minutes (openpilot on the pedals
above 50 mph, up to 4 hours; found with the qlogs), 20 rows a second while the van moves: speed, what openpilot wanted, sent and planned, the
model's own wish, which part of the planner decided, the gas the van gave (GAS_PEDAL_ACC), its brake pressure, the car
ahead, set speed, slope, the driver's pedals. Writes `/data/starview/pedals.zip` (a numpy file, about 1.5 MB an hour, 25 MB
at most): no positions, no dates, but drive data - never in git. `pedals_parts/` beside it can be deleted afterwards.
