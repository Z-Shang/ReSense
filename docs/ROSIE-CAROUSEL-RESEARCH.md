# Stock Rosie carousel audit (research only)

Inspected the supplied `res/3.33.401.153.zip`, not a different Sense release.
No carousel implementation changes were made for this audit.

Rosie's classes.dex contains `com.htc.launcher.RingSlideController` (DEX code
`0x0a2b00` constructor), `RingSlideAnimator` (`0x058998` scrollXToFrame),
`PageSlideControl`, and `PageSinkControl`. The controller chooses a page offset
from gesture velocity and horizontal travel, wraps page indices, starts sinking
(depth), and chooses short or long easing. The animator converts continuous
scroll X into a marker frame; the marker FPS is not the runtime display rate.

`Rosie.apk!/assets/Port/scenes/Rosie_page_slide_main.m10` contains:

- Root dimensions 540 × 960; working page dimensions 530 × 748.
- `Center Axis` rotation tracks, plus seven authored `Container_Main_00`…`06`
  templates at radius 900 source units. Adjacent authored positions are 45° apart
  (for example x/z = 0/900, 636.396/636.396, 900/0). Do not confuse authored
  templates with the runtime number of screens: code and markers cover eight
  slots, and there are special six/seven-slot mapping cases.
- Normal `0to1`…`7to0` and reverse markers, and separate `s_` marker variants.
  `RingSlideAnimator` selects sinking variants for a sufficiently large snap
  offset while the snap is in progress, rather than merely increasing tilt.
- `Page_Slide_Z` markers `z_move` / `z_move_rev`, with displacement sampled on
  `Page_Slide_X`. Source Z samples reach roughly -1000 units. Runtime sink/rise
  controls determine the actual depth and return to the normal page pose.
- Per-container opacity tracks control visibility around the ring.
- Authoring rates near 29.97/30 FPS. Java drives frames from scrolling, so these
  are sample-space coordinates, not a mandate to render at 30 Hz.

The earlier ±30° page-template tracks are separate from the central ring rotation;
using them alone does not recreate the carousel. A faithful renderer will need
ring transforms, depth, opacity/depth ordering, continuous wrap, gesture-driven
marker evaluation, and easing/settling.

Settings are device-dependent. Static initializers list portrait velocity defaults
2000/6000 and 70% travel, but `SettingUtil.loadSettings` overwrites values from
resources and enables multipage portrait scrolling. Therefore these initializer
numbers are not yet established as the active Pyramid thresholds. Similarly the
final effective camera has not been recovered for the carousel. No original
32-bit ARM runtime execution was performed.

Evidence: existing dexdump in
`references/3.33.401.153/dock-layer-audit/rosie-dexdump.txt`, notably
`RingSlideController.getSnapOffset` (line 226539), `getDestinationScreen` (226370),
`RingSlideAnimator.scrollXToFrame` (75544), and `SettingUtil.loadSettings` (233400+).

## Follow-up: why the current movement looks flat

The current `Workspace.transformPage` / `dispatchDraw` uses a linear X slide
and a local yaw of up to 30 degrees. Its Android Camera stays at
`(0,0,-8*density)`, with no page Z translation or central-axis orbit. This
implements the earlier tilt approximation, not the ring described above.

A fresh read of the original scene confirms these source positions:

| Container | X | Z | XZ radius | Authored angle |
| --- | ---: | ---: | ---: | ---: |
| Main 00 | 0 | 900 | 900 | 0° |
| Main 01 | 636.396 | 636.396 | 900 | 45° |
| Main 02 | 900 | 0 | 900 | 90° |
| Main 03 | 636.396 | -636.396 | 900 | 135° |
| Main 04 | 0 | -900 | 900 | 180° |
| Main 05 | -636.396 | -636.396 | 900 | -135° |
| Main 06 | -900 | 0 | 900 | -90° |

`Center Axis.Position` ends its unlock sequence at `(265,374,-900)` at frame
379, with a final stored span through the rest of the timeline. The ring's
900-unit front offset and this -900 translation explain how the selected page
can return to its front plane. These are local scene coordinates, not device dp.
The containers also carry `LayerParent=0` and distinct Layer values; byte-tree
parents alone do not express the full transform relationships.

For `Page_Slide_X`'s `0to1` marker (410–439), the next marker begins at 440:

| Sample frame | Center-axis yaw | Main 00 local yaw sample |
| --- | ---: | ---: |
| 410 | 0° | Earlier stored identity span |
| 420 | -15° | -30° |
| 425 | -22.5° | -22.5° |
| 439 | -43.5° | -1.5° |
| 440 | -45° | 0° |

Main 01 retains its authored +45° orientation during that interval (the stored
quaternion uses the equivalent negative-sign representation); its next local
rotation sample is at 441. This means a replacement cannot simply substitute
45° for our existing 30° tilt. The central orbit, local page rotation and transform
parenting are separate parts of the motion. Sparse tracks must retain their
stored spans rather than treating missing sample frames as zero.

Normal adjacent markers have 30 source frames, but their playback is driven by
`RingSlideAnimator.scrollXToFrame`, not a fixed one-second timer. Sinking variants
start at frame 900. The independent depth path reaches Z=-991.666 at frame 1019
and continues toward -1000. It is selected/controlled by the runtime snap and
sink/rise logic; applying a large depth dip to every ordinary swipe would be an
unsupported interpretation.

For the modern renderer, the missing work is therefore a shared rotating ring
transform, curved X/Z page motion, the additional local yaw tracks, and
visibility/depth ordering. Normal touch-following paging and the fast-fling sink
state should be evaluated separately. A camera/projection choice is still needed
before promising pixel-identical poses; the effective original camera remains
unverified. This follow-up changes the inspection tooling and documentation,
not the launcher's rendering behavior.

## Reproduce the expanded audit

```sh
python3 tools/inspect_page_slide.py \
  --output references/3.33.401.153/carousel/page-slide-report.json
```

The report now includes complete original Position/Rotation/Scale/PivotPosition/
Opacity samples for the axis, sink path and seven containers; parent and layer
links; calculated authored ring radius/angle; marker tables; and selected adjacent
and sinking samples. It retains the previous page-template yaw report.

Source: `Rosie.apk!/assets/Port/scenes/Rosie_page_slide_main.m10`, SHA-256
`f253fed60961846e3215a8e53b427d1d097d3b6bb40f9dfb9650a0f55a909bec`.
The fresh report was checked for all seven radius-900 containers, LayerParent
links and the 0°/-22.5°/-45° adjacent-turn axis samples.

## Modern adjacent-page implementation

`RosiePageMotion` now replaces the linear slide/local-tilt approximation for
transitions between desktop pages. It normalizes radius 900 by the stock 530-unit
page width and uses a 45-degree adjacent-slot step. Ring motion supplies curved
X displacement and recession `radius * (1 - cos(angle))`; the source ring's -900
center offset is represented by an identity front plane at either resting endpoint.

The outgoing page adds the Main 00 local twist from the forward 410–440 span:
0 degrees, -30 at one-third progress, then back to zero. The incoming page uses
its authored 45-degree orientation plus the central rotation. Reverse gestures
mirror this adjacent-pair adaptation. The nearer page is drawn last. Normal
adjacent marker opacity is retained as opaque; sinking-marker visibility values
are not applied to ordinary swipes.

Projection is an explicit pinhole homography with focal distance 2.4 times the
current workspace width. This is a modern camera choice, not a recovered HTC
camera. It keeps perspective independent of screen density and returns an exact
identity transform at rest. Progress still comes directly from horizontal travel;
release uses the existing velocity-aware settling, cancel/interrupt rollback,
widget reuse, reduced-motion setting and system-frame scheduling. Discover stays
outside the ring and uses its existing overlay/flat fallback behavior.

This implements the visible adjacent pair, not the full eight-slot runtime or a
multi-revolution fast-fling carousel. Large-snap sink/rise, continuous wrapping
and HTC's effective camera remain separate work.

Validation uses the launcher's focused `carousel` instrumentation suite: finite projected
corners across forward/reverse progress and two widths/aspect ratios, identity
rest poses, shrinking distant pages, recovered midpoint orientation, mirrored
orbits, nonblank recorded rendering, touch-following motion, cancellation,
interrupted settling, persisted commits and incoming/outgoing widget reuse.
A midpoint image is exported as `files/rosie-ring-midpoint.png` in the test app.

The focused suite passed on the Android 16 emulator. The broader `drawer` suite
also completed its page checks but later stopped at its centered alphabet-letter
preview assertion; that drawer check is not covered by the passing carousel result.
