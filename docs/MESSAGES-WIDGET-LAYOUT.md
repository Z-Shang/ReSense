# Stock Messages widget layout recovery

Recovered from the supplied Pyramid ROM, `res/3.33.401.153.zip`, after merging
feature work into main. This is a source-layout audit for polishing the modern
widgets. The current RemoteViews layouts remain approximations. Sense Launcher's
widget host now uses the recovered common horizontal axis for the card stack.

## Original inputs

The widget is a separate package from the Messages app:
`system/app/com.htc.htcmsgwidgets3d.apk`. Its style declaration is
`res/xml/htcmsgwidgets.xml`. It supplies Cards, List and Summary, each declared
as 4 × 4 cells. The layouts are Mode10 scenes, not ordinary Android layout XML.

The original previews are available directly in the prepared asset bundle:

- [Cards](../assets/htc/messages/res/drawable-nodpi/msg_widget_preview_card.png).
- [List](../assets/htc/messages/res/drawable-nodpi/msg_widget_preview_list.png).
- [Summary](../assets/htc/messages/res/drawable-nodpi/msg_widget_preview_summary.png).

All six original `.m10` files are retained under
`assets/htc/messages/res/raw/msg_widget_messages_*.m10`.
The new [typed layout specification](../assets/htc/messages/res/raw/msg_widget_layout.json)
recovers their hierarchy, transforms, animation samples, sizes, text properties,
source hashes and timeline markers. It contains **201 nodes and 33 text controls**.

| Stock scene | Nodes | Timelines |
| --- | ---: | ---: |
| `Messages_Card_ListItem.m10` | 46 | 11 |
| `Messages_Card_ListView.m10` | 44 | 12 |
| `Messages_List_4x4_ListItem.m10` | 23 | 9 |
| `Messages_List_4x4_ListView.m10` | 31 | 11 |
| `Messages_Summary_4x4_ListItem.m10` | 26 | 10 |
| `Messages_Summary_4x4_ListView.m10` | 31 | 11 |

## Text property names recovered from the native library

Matching property hashes against strings in the ROM's `system/lib/libmode10.so`
identifies the following fields without guessing their names:

| Property | Hash |
| --- | --- |
| `FontID` | `0x333f0989` |
| `LineHeight` | `0x42312f46` |
| `HorzAlignment` | `0x13d62c47` |
| `VertAlignment` | `0x6947a4c5` |
| `LabelHeightMode` | `0x6de972e3` |
| `LineHeightMode` | `0x4a4f80eb` |
| `MaxLineCount` | `0x7ef6d6fc` |
| `Ellipsis` | `0x269bde8a` |
| `FadingDirection` | `0x4761a1cf` |

The report also records `String`, `Multiline`, RGBA colors and original font-file
hashes. Text-node `Size` fields are decoded as **float32 pairs**; sprite sizes
are **uint32 pairs**. Treating every size as an integer, as the earlier generic
geometry inventory did, obscures the actual text boxes.

Numeric alignment/height-mode values are preserved. Their full native enum
semantics are not established by recovering the property names alone.

## Stock density and typography

`system/build.prop` specifies `ro.sf.lcd_density=240`, a density factor of **1.5**.
The font identifiers encode nominal sizes, such as `Droid Sans26A`. Dividing those
sizes by 1.5 gives a starting point for a native layout at font scale 1.0. It does
not guarantee identical glyph metrics, line spacing, host scaling or text baselines.
The ROM contains both `DroidSans.ttf` and `DroidSans-Bold.ttf`; our widget currently
uses the system-default font.

Comparison with native layouts at main commit `577ca58`:

| Style / label | Stock font identifier | Density-normalized nominal size | Current native text size |
| --- | --- | ---: | ---: |
| Cards: sender | `Droid Sans29A` | 19.33 | 20sp |
| Cards: time | `Droid Sans20A` | 13.33 | 12sp |
| Cards: unread summary (`textlabel.primary`) | `Droid Sans23A` | 15.33 | Not present |
| Cards: body | `Droid Sans22A` | 14.67 | 17sp |
| Cards: page counter | `Droid Sans18A` | 12.00 | 12sp |
| List: sender | `Droid Sans26A` | 17.33 | 16sp |
| List: snippet | `Droid Sans20A` | 13.33 | 14sp |
| List: time | `Droid Sans16A` | 10.67 | 11sp |
| Summary: sender | `Droid Sans26A` | 17.33 | 17sp |
| Summary: time | `Droid Sans18A` | 12.00 | 12sp |
| Summary: body | `Droid Sans22A` | 14.67 | 15sp |
| List/Summary: header | `Droid Sans28A` | 18.67 | 19sp |

The stock Card body has `MaxLineCount=13`, versus 12 in our native layout.
Summary has `MaxLineCount=3`, versus our current four-line preview. List sender,
snippet and time are single-line labels.

## Geometry and structure

These are source measurements, before perspective, animation or widget-host
resizing. They are not already Android dp values.

| Element | Recovered source measurement |
| --- | --- |
| List/Summary panel | 512 × 744 pixels |
| Header artwork | 514 × 71 pixels |
| Shared two-button pill | 202 × 76 pixels |
| Compact List row/divider | Row origin/pivot at (253, 37); divider centered at y=73 |
| Compact List photo frame | 68 × 68 pixels; photo anchor at (44, 37), pivot (-34, -34) |
| Compact List sender | Local position (90, 30); text box 320 pixels wide |
| Compact List snippet | Local position (90, 58); text box 260 pixels wide |
| Compact List time | Local position (494, 58); text box 140 pixels wide; `HorzAlignment=2` |
| Summary sender/time | Local positions (105, 47) and (105, 72) |
| Summary body | Local position (105, 110); text box 390 pixels wide; three-line limit |
| Card background | 494 × 491 pixels |
| Card body box | 438 × 264 pixels in the item template |

The card layout has a sender/date/unread header, a separate body and a lower
reply/counter/delete strip. The stock footer below the stack contains the
inbox/unread button and compose button. Our current card omits the per-thread
unread summary and replaces the delete shortcut with opening the conversation;
its native StackView supplies the stack movement.

Card sender/body positions and background scales are animated. The report keeps
their samples and structural parent/`LayerParent` links. A local position at frame
zero must not be treated as the final screen position of every card in the stack.

### Card stack horizontal alignment

Re-reading the original Card item scene confirms that `button.listitem` has
**X=269 in every Position sample**, including intermediate frames. At the named
slot boundaries its position and scale are:

| Frame | X | Y | Z | Uniform scale |
| --- | ---: | ---: | ---: | ---: |
| 80 | 269 | 263 | -100 | 1.02 |
| 120 | 269 | 363 | 0 | 1.00 |
| 160 | 269 | 458 | -50 | 0.90 |
| 200 | 269 | 542 | -100 | 0.79 |
| 240 | 269 | 621 | -150 | 0.65 |
| 280 | 269 | 694 | -200 | 0.56 |

The item pivot is (-247,-246), matching the roughly 494-pixel card width.
The list scene's mask is 530 by 748 source units, with a (265,374) origin/pivot.
Together with the original preview, this supports cards sharing a horizontal
axis, rather than stepping diagonally sideways. These are local scene values;
X=269 is not an Android dp offset or a recovered final camera projection.

Android's [StackView implementation](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/master/core/java/android/widget/StackView.java)
reserves 10% of its width for sideways perspective and translates slots by
different X amounts. XML gravity does not override those internal transforms.
SenseWidgetHostView therefore centers each native stack frame before drawing,
only for `dev.sense.messages.MessagesCardWidgetProvider`. This also tracks widget
resizing and collection replacement. Native Y motion, touch offsets, hit testing,
and next/previous navigation remain in use. The scale adaptation described below
adds a shrinking rear stack; the full HTC depth/camera projection remains
unreconstructed. Other launchers retain Android's default StackView appearance.

The launcher instrumentation suite `message_cards` checks the real attached
StackView at two widths and after next/previous transitions, without reading or
changing SMS data.

### Card background sizing

The `message_card.png` sprite uses texture ID `0x4161bc36`. Both the Mode10
sprite size and decoded PNG are **494 × 491**, with pivot (-247,-245.5) on the
background sprite itself. It is a complete rounded card and shadow, not a
nine-patch. The old `match_parent` row stretched this image independently along
both axes to fill the host's rectangle.

The provider now publishes responsive RemoteViews using the widget's advertised
sizes, fitting the card within the native StackView content area at a fixed
494:491 ratio. It accounts for StackView's 10% perspective reserve, 4dp frame
padding on each side and our 48dp footer. The empty/loading card follows the same
ratio. Options-change broadcasts refresh the layout after resizing; dimensions
come from widget bounds, rather than treating ROM pixels as device dp. Card
content and its background share one view, so the paper cannot drift behind
the sender/body/reply controls. The Messages `widgets` instrumentation suite
checks actual card bounds, resize updates and the empty-state aspect ratio.

## Original timelines

The templates include 30 fps timebases and named state ranges. Card-item markers
include `offscreen_first`, `onscreen_first`, `item_position1` through
`item_position5`, `onscreen_last` and `offscreen_last`. Other markers describe
press/release, loading/failure, empty/main-page and unread-notification states.
These are recovered tracks, not a claim that the current native StackView
reproduces HTC's Fusion animation controller.

## Reproduce

From the repository root:

```sh
python3 tools/recover_messages_widget_layout.py
```

This writes a readable report to
`references/3.33.401.153/messages-widget-layout/layout.json`. To regenerate the
compact checked-in specification together with the widget assets, run the normal
Messages asset preparer through the [asset regeneration workflow](BUILDING.md#resources-and-rom-regeneration).
The preparer now includes layout recovery; normal builds still require no ROM.

```sh
python3 -m unittest discover -s tools -p test_messages_assets.py -v
python3 tools/verify_htc_assets.py
```

Tests verify original scene/preview bytes, deterministic extraction, native
property-name hashes, typed text sizes, font descriptors, line limits, retained
animation samples, timeline markers and complete parent references.

### Native stack scale and footer correction

Sense Launcher's Cards host now adapts the recovered 1.00, 0.90, 0.79 and 0.65
scale progression to Android StackView's active card and three rear slots. Scale
interpolates with the native slot motion and applies equally to X/Y, keeping each
card and its contents together. Rear cards are horizontally centered and their
top edges stay anchored in the native fan. This is an adaptation: HTC's tracks
also have depth and camera projection, and their local scale values alone do not
establish the final projected size of each stock card.

The full-width `common_footer.png` strip (texture `0x2056b60f`, 513 × 23) occurs
only in the List/Summary scenes. The Card scene has the two-button pill but no
such strip. Our shared footer previously drew it under all three styles, creating
an extra thin stretched bar below Cards. The Cards provider now hides that strip
for both populated and empty layouts; List/Summary retain their original asset.

### Shadow attachment while swiping

The decoded HTC card texture includes its own shadow, which is transformed with
its card frame. Android StackView also creates two direct ImageView helpers for
its generated highlight and click feedback. Those separate bitmaps follow the
native stack transforms, so they can visibly separate after our custom centering,
scaling and pivot adjustment. See the
[Android StackView implementation](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/master/core/java/android/widget/StackView.java).

For the Sense Messages Cards provider only, SenseWidgetHostView sets these direct
helper images' alpha to zero before drawing. They remain measured for native
layout/gesture behavior. The card artwork and its built-in shadow stay together
through translation, rotation, scale and alpha. ImageViews inside the card
(contact photos, reply icons) remain untouched, as do other widget providers.
This intentionally suppresses the extra native click glow as well as the swipe
highlight; it does not remove the HTC artwork's shadow.

The `message_cards` instrumentation now performs real touch drags and verifies
that a native card moves while both auxiliary images remain hidden, including
after release and cancellation, at two widget widths.
