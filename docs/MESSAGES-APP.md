# Sense Messages

Native Java / Android 15+ SMS companion (`:messages`, `dev.sense.messages`).
It packages original artwork from `Mms.apk` and uses `:sense-framework` for
shared controls. The old APK and HTC runtime are not installed or executed.
See [asset/layout research](MESSAGES-RESEARCH.md) for source evidence.

## Build and use

```sh
source tools/android-env.sh
./gradlew :messages:assembleDebug
adb install -r messages/build/outputs/apk/debug/messages-debug.apk
adb shell am start -n dev.sense.messages/.MessagesActivity
```

Tap the default-SMS banner and approve Android's role picker. Grant SMS access
and notifications when requested. Reading remains available with READ_SMS if
another app is default; sending, receiving and modifying SMS require Sense
Messages to hold the role. No role or permissions are silently assigned on a
user device. Contact names are optional through **Message options → Show
contact names**. The contact picker can select a number without full address-book
access.

Features:

- Conversation inbox from the system SMS provider; unread counts, contact names,
  search of sender/name/latest snippet, and live provider updates.
- ROM-based 200 ms screen fades for conversation open/close and window transitions;
  header Back and Android Back share the animated route.
- Original blue received / gray sent compiled nine-patch bubbles, stock app,
  compose, contact and send artwork; Sense title/buttons and system-bar/IME insets.
- Single-recipient text composition, contact picker, local drafts, SMS segment
  counter, ACTION_SENDTO and shared-text entry points.
- Carrier SMS with an explicit active subscription. If multiple SIMs are active
  and Android has no default SMS subscription, the user chooses before sending.
- Multipart messages with durable per-part sent/delivery aggregation. Failure
  stays failed if a late or duplicate success callback arrives. Delivery receipts
  depend on carrier support; “Sent” does not claim delivery.
- Protected SMS_DELIVER receiver inserts incoming multipart SMS into the system
  inbox and posts private-content notifications. Platform-protected quick reply
  supports the call screen's RESPOND_VIA_MESSAGE action.
- Long press a bubble to copy text, review a failed send, or delete the message
  with confirmation. Retry fills the composer; it never automatically resends.

SMS provider queries and contact resolution run off the UI thread. Incoming
persistence and send callbacks have a separate executor so a large inbox scan
cannot hold up broadcast handling. Stale inbox scans stop early. Message history
loads 200 messages at a time with **Load earlier messages**. Inbox thread grouping
scans SMS and MMS providers on a worker and merges them by Android thread ID and timestamp.

Sending is coordinated outside the Activity. A recreated composer observes the
in-flight submission and clears only its corresponding submitted text. A private
SQLite ledger preserves callbacks across process death and default-role changes;
provider synchronization resumes when the app starts with access again. A row
fingerprint prevents stale callbacks from changing a deleted/reused provider ID.
Owned outbox entries still unacknowledged after two minutes are marked **Send
status unknown** on startup, requiring user review; they are never automatically
retransmitted. A carrier may still have received such an SMS.

## Scope

This version supports **SMS and one-recipient carrier MMS**. The original
attachment button is below Send. Picture, Video, Audio and Contact card open
Android's document picker. Private attachment copies are saved with drafts and
can be removed before sending. A message with attachments uses MMS; a message
without attachments remains SMS. The existing SIM selection flow applies to both.

Photos are resized/recompressed to the selected carrier's configured maximum
image dimensions and message size. GIF, audio, video and contact-card payloads
must already fit; the final encoded PDU is checked against the carrier limit.
Unsupported/oversized media leave the draft intact. The app does not transcode
video or capture new camera/voice recordings.

Incoming protected WAP notifications create download placeholders in the system
MMS provider. Tap **Download MMS** to retrieve media through Android's carrier
MMS service. Downloaded parts are stored in the provider, shown in conversations,
and open through a narrow temporary URI grant. Carrier deferred/acknowledgement
PDUs follow the AOSP flow. Failed downloads can be explicitly retried with a new
callback token. Carrier media may expire before download.

MMS transfer identities and results use a private SQLite ledger. Sent/failure
callbacks are checked against the provider transaction identity; completed
callbacks are idempotent and results can replay after the default role returns.
Stale transfers become uncertain after 20 minutes, without automatic resending.
Failed/uncertain outgoing messages can restore their parts into a draft for review.
Incoming imports expose the completed message only after parts are saved.

The AOSP Apache-licensed codec is vendored under `messages/mms`; see
`messages/third_party/NOTICE-AOSP.md`. Multipart counts, lengths and nesting are
bounded and malformed parser assertions are treated as invalid PDUs.

Group MMS composition, RCS, scheduled sending, blocking and backup/export remain
outside the implemented scope. Incoming group headers are retained, but the UI
currently groups incoming MMS by sender and replies to that sender.

Sending uses the device modem/SIM and the user's carrier. Physical-device sending,
carrier delivery receipts, and OEM-specific dual-SIM behavior have not been
validated in the emulator.

## Verification

```sh
python3 -m unittest discover -s tools -p test_messages_assets.py
./gradlew :messages:assembleDebug :messages:assembleDebugAndroidTest :messages:lintDebug
python3 tools/test_messages_emulator.py
python3 tools/test_messages_emulator.py --suite mms
```

The host test only accepts an `emulator-*` serial. It temporarily assigns the
SMS role, injects one inbound SMS through the emulator modem, exercises real
provider/UI behavior, and replaces the outgoing radio transport with an
interceptor. It checks multipart sent/failure/delivery aggregation and composer
recreation during submission. It removes its fixtures and restores the prior
SMS role and permission grants in a finally block. It never sends a carrier SMS.

Android contracts used: [default SMS components and provider ownership](https://developer.android.com/reference/android/provider/Telephony),
[SMS role](https://developer.android.com/reference/android/app/role/RoleManager#ROLE_SMS),
and [SmsManager submission and callbacks](https://developer.android.com/reference/android/telephony/SmsManager).

MMS verification uses an injected send/download transport and local PDU fixtures;
no MMS carrier operation is invoked by the suite. It checks Unicode text and
SMIL/media encoding, photo dimensions, size rejection, malformed PDUs, provider
parts, sent/failure states, duplicate callbacks, incoming placeholders/downloads,
shared conversations, read state and restoring attachment drafts. The emulator's
carrier configuration disables MMS, so production correctly refuses carrier MMS
there; the codec/transport fixtures use explicit test size limits. An MMS-enabled
physical SIM is required to validate actual carrier delivery.

## Existing history after changing the default app

The inbox reads the existing system SMS/MMS store; choosing Sense Messages does
not import or copy Google Messages' private database. Ordinary stored SMS and MMS
should appear once Android grants access. The app refreshes its observers and
queries when it resumes, when the default-SMS role changes and after permission
callbacks, including a delayed refresh while role/access changes settle.

SMS access checks include the associated AppOp, rather than relying only on the
runtime permission bit. Missing access, loading, an empty store and provider read
errors have separate UI states. The role-grant path does not automatically divert
the user into notification settings when the required access is already present.

SMS and MMS history are queried independently. An unavailable or incompatible MMS
provider must not suppress valid SMS rows, including when opening a conversation.
Optional contact lookup errors fall back to sender addresses. Partial read errors
remain visible in a retry banner, with provider errors recorded under the
`SenseMessages` log tag.

Focused emulator validation:

```sh
python3 tools/build_shared_launcher_tests.py --module messages
python3 tools/test_messages_emulator.py --shared --suite access --serial emulator-5554
python3 tools/test_messages_emulator.py --shared --suite access --serial emulator-5556
```

The access suite uses synthetic existing SMS/MMS, checks effective read denial and
recovery after a role-result callback, and injects provider failures to verify that
one transport cannot hide the other. A separate Android 16 Google Messages
handover check uses an emulator-injected SMS received before Sense becomes
default. `tools/test_messages_role_handover.py` completes that chooser and checks
for the expected synthetic SMS; it is limited to disposable emulators. None of
these tests invoke a carrier send.

### Incremental inbox loading

The inbox publishes its first SMS conversation while the SMS cursor is still
being read, then sends immutable snapshots at most every 100ms, plus transport
boundaries. MMS conversations merge as each MMS is decoded. Contact lookups run
last: sender addresses are immediately usable and become contact names as those
lookups finish. Counts and unread totals are provisional until the scan completes;
final rows keep the combined SMS/MMS counts and newest-first ordering.

The activity applies batches only to the active inbox load. Leaving the screen,
opening a thread or changing the query invalidates queued updates and stops the
scan between records. Updates retain the visible conversation's scroll anchor.
When an inbox already has rows, refresh keeps those rows visible until its final
replacement is ready, rather than briefly shrinking back to the first batch.
Provider errors still preserve whichever transport could be read.

The `access` emulator suite also scans 1,024 synthetic provider rows to verify
publication before completing SMS or opening MMS, immutable earlier snapshots,
final totals/order, contact-name searches, and cursor closure on cancellation.
These synthetic provider tests do not send messages or alter real history.

### Persistent display cache and pending bubbles

`MessageCache` stores a persistent SQLite snapshot in the app-private no-backup
folder, rather than Android's evictable cache directory. It retains up to 1,000 inbox rows and up to 201 recent messages per
conversation snapshot, with at most 24 conversation/address keys. Only text and
metadata are cached; attachment binaries stay with the system MMS provider.
The snapshot survives activity/process recreation and device reboots. It is
excluded from Android backup; clearing app data or uninstalling removes it.

On an empty screen, the Messages worker reads this small snapshot first and posts
it to the UI before scanning the provider. Existing visible rows stay in place.
The system provider is still refreshed in the background on opening/resuming and
on observed changes, so deletions, new messages, contact names, read states and
send results replace cached data. This avoids waiting behind a full history scan;
it does not eliminate background provider queries. Name/address/body filtering
also works on the saved inbox while the full search refreshes.

Only complete successful results replace snapshots; a partial provider failure
keeps the last good cache. Cache corruption or a missing snapshot falls back to the normal
incremental loader. Effective SMS access is checked before cached data is applied,
and losing access clears the display and queued cache contents. Cached send/delivery states do not trigger automatic transport or delivery
decisions. Cached rows are not used to mark messages read before the live
provider has been checked.

Conversation bubbles with provider types Outbox (4) or Queued (6), including MMS
mapped to those states, render at 55% opacity and retain the “Sending…” label.
Incoming, sent and failed messages render at full opacity; failures retain their
existing explicit status and retry/review actions.

The `cache` emulator suite verifies disk close/reopen, filtering, thread/address
lookup, incomplete-read retention, cache clearing, corrupt-cache fallback, and
SMS/MMS bubble opacity across incoming/sent/queued/outbox/failed states. It uses
an isolated private directory and does not send messages.

The `cache_reboot` emulator suite saves isolated inbox/conversation snapshots in
no-backup storage, reboots the emulator, and verifies the same rows in a new
process before clearing its fixtures. This exercises reboot persistence without
copying or changing any system SMS/MMS history.

### Notification quick actions

Incoming conversation notifications now expose Android semantic **Reply** and
**Mark as read** actions. Reply uses RemoteInput for in-shade text entry, with an
explicit private receiver and a mutable PendingIntent only for that input. Mark
as read uses an immutable PendingIntent, updates SMS/MMS read/seen state in the
selected thread and removes its notification. Action identities include the
thread; reply target/SIM data are bound in the intent URI, not taken from
RemoteInput fill-in extras.

Text replies are offered only for numeric, single-recipient threads. The receiving
subscription is retained for SMS/MMS notifications, falling back to the selected
SMS SIM if missing. The existing SmsSender queues the outgoing SMS and its durable
send callbacks. The incoming notification is dismissed/marked read after queueing.
Immediate queue failures retain the reply in a composer draft and replace the
same notification with a review action, clearing the inline-input busy state.
Group/unknown-sender notifications still offer Mark as read and opening Messages.
Public lock-screen notifications retain their existing redacted content.

The `notifications` emulator suite tests real notification metadata and the actual
mark-read PendingIntent, while replacing reply transport with an interceptor. It
checks isolated thread identities, blank input, target/SIM binding, queued output,
notification cancellation and draft recovery on failure. No carrier SMS is sent.

The inbox disables ListView transcript auto-scrolling and explicitly anchors
initial/cached/incremental batches at the top, showing newest conversations
first. Refreshes preserve a scrolled thread anchor. Open conversations retain
chat-style positioning at the latest message.
