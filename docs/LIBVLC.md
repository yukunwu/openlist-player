# LibVLC integration (0.1.14)

## Usage

- New installations default to **Automatic**: start with Media3; on a reported
  demux/decoder/audio-renderer error or synchronous initialization failure try VLC hardware preferred,
  then VLC software. Each engine is attempted at most once; the last failure
  opens recovery options. Each new file starts the chain at Media3.
- Existing explicit engine preferences are retained. Choose **Automatic** in the
  sidebar to enable fallback, or choose one concrete engine to disable it.
- Long-press a file for a one-time mode or an external app. Playback's **Engine**
  menu saves the chosen default; switching preserves time, play/pause, speed,
  brightness and lock state where supported. Picture mode remains saved and is
  applied to both the Android view and VLC's native aspect/scale controls.
- The library menu checks/focuses the default mode. Playback checks/focuses the
  active engine and separately labels automatic fallback as enabled; the header
  also shows the actual engine. Fallback does not overwrite the saved preference.
- VLC accepts ordinary video files only. HLS/DASH remain on Media3. Fallback is
  error-driven, not a buffering timeout or black-screen detector: it cannot catch
  a native process crash/system kill, and software decoding may be slow on old TVs.

## Version and packaging

Pinned artifact: `org.videolan.android:libvlc-all:3.6.5`. Its manifest has minSdk17;
this app retains minSdk23, target/compile35 and the existing AGP/JDK toolchain.
3.7.7 was inspected but requires compileSdk36 and was not adopted.

Builds produce separate armeabi-v7a, arm64-v8a, x86 and x86_64 APKs, plus an
optional universal APK containing all four ABIs. Install only one APK. In particular,
the old Xiaomi xmen has a 32-bit userspace and needs armeabi-v7a. Native libraries
are compressed/extracted using legacy packaging to reduce download size.
The signed 0.1.14 build is approximately 20.22 MiB (ARM32), 22.92 MiB (ARM64)
and 84.30 MiB (universal); each split still includes both playback engines. Allow
substantial additional installation space for the extracted libraries. ARM64 and
x86_64 ELF LOAD segments in this AAR are 16KiB aligned; the app still uses AGP8.5.2.

## Expiring media links (0.1.14)

Both engines share one mutable media-link object per playback. A 401/403/410
response for the original file can re-run `/api/fs/get` for the original path,
then retry with the exact same byte position/length. No engine restart or seek
is required, preserving buffered data, playback position and presentation state.
The resolver runs on the existing network worker, never the main/UI thread.

The saved OpenList token is loaded from SessionStore and sent only to the saved
OpenList origin. A changed server disables refresh; no password/token is added
to intents or media requests. HTTPS-to-HTTP refreshes are rejected, cross-origin
extra headers stay stripped, and the API cannot redirect credentials elsewhere.
Concurrent expired requests share the new URL. Each open permits at most two
refreshes, with a shared two-attempt/60-second budget per playback. This allows
later expiry recovery without an infinite loop on a persistently rejected URL.

Timeouts, 404/416/429/5xx and unsupported codecs do not trigger URL renewal.
Unrecoverable network errors no longer automatically cycle through engines.
VLC's bridge records upstream IO failures so they are not labeled decoder errors;
it clears the record after a successful upstream open. HLS/DASH child resources
cannot be substituted with the original file URL. External apps are unaffected.
An interrupted already-open stream still depends on the engine reconnecting;
this does not promise seamless recovery from every network/decoder failure.

## Security and lifecycle

VLC receives only a random, per-playback `127.0.0.1` capability URL, not the signed
upstream URL or OpenList credentials. The temporary server binds only IPv4
loopback, validates Host/path, rejects browser Origin requests and restricts
concurrency/headers. It is not reachable from the TV's LAN address.

The bridge obtains bytes with the same `MediaHttpDataSource` used by Media3:
normal platform TLS validation, no HTTPS downgrade, cross-origin header stripping,
HTTP Range validation, and no automatic OpenList Authorization attachment.
No credential/certificate bypass is enabled in VLC. Bridge requests support
GET/HEAD and single byte ranges. Unknown-length partial requests are rejected;
these unusual origins may work better through Media3 or an external player.

The demuxer is selected by the known file container rather than allowing an
arbitrary playlist demuxer. Automatic subtitle discovery, automatic preparsing,
MKV directory preload and ordered-chapter loading are disabled. The bridge only
serves the resolved file, not arbitrary paths/URLs. Embedded subtitles remain
available; separate subtitle downloads are not implemented.

Stopping playback closes the listener, client sockets and active sources, and
releases native player/views/library and audio focus. Upstream connects/reads
already in flight retain the 15s/20s transport timeouts. No persistent media
cache or debug/native verbose logging is enabled. VLC handles native video and
audio; Media3 SimpleBasePlayer adapts transport/state into the existing controls.
VLC requests audio focus, pauses on headphone removal, supports transient-focus
pause/resume, and ducks for competing audio.

## Verification boundary

JVM tests cover renewal limits/concurrency/security and engine policy, plus the real loopback HTTP endpoint: full/ranged
bytes, Host/path/Origin rejection, capabilities, HEAD and close. Instrumentation
can run against a synthetic 640x360 HTTP MP4 with `-e engine 1` (hardware preferred)
or `-e engine 2` (software), checking metadata, video size/shutter, remote chooser,
pause/resume, seek, all picture modes and checked/current focus. These device tests have been compiled, not executed.

There is no claim that the reported MKV or AI720p file is fixed. Neither the old
TV nor those private files have been tested in this change. VLC hardware mode
may still use the same faulty vendor decoder; software mode can be too slow.

## Licensing / redistribution

Packaged notices are under `app/src/main/assets/licenses/`. The official Maven
POM identifies LGPL2.1; the upstream headers allow LGPL2.1 or later. The original
AAR is unmodified and shared libraries remain dynamically loaded. JNI classes
are retained by R8.

This is a local testing candidate, not a published release. Before public binary
redistribution, archive and offer the **complete corresponding native source**,
dependency sources and native build scripts matching the AAR, not only the Java
sources JAR or generic links. The embedded native build identifies itself as
`3.0.22-rc1-37-gfe81489755`. Review bundled component notices as part of that step.
Do not describe the Maven artifact version as the native VLC core version.

A local JVM HTTP fault harness also exercises the production MediaHttpDataSource
with minimal Android/Media3 boundary shims: stale 403 to fresh 206, exact Range
bytes, URL reuse, cross-origin credential stripping, child-resource exclusion
and bounded repeated 403. This is not an Android runtime/TV playback test.
