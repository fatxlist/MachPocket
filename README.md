![MachPocket — ARM64 Mach-O on Android](docs/cover.svg)

[![APK](https://github.com/fatxlist/MachPocket/actions/workflows/apk.yml/badge.svg)](https://github.com/fatxlist/MachPocket/actions/workflows/apk.yml)
![Android 10+](https://img.shields.io/badge/Android-10%2B-75efca)
![ARM64](https://img.shields.io/badge/ABI-arm64--v8a-233449)
[![MIT](https://img.shields.io/badge/license-MIT-ffba76)](LICENSE)

**MachPocket 0.14.0** runs small iOS ARM64 executables directly on Android. It includes a
limited Objective-C bridge, five example programs and an isolated worker. No iOS image,
Apple SDK, root or Shizuku is required. **Ordinary App Store apps are unsupported.**

[Download APK](https://raw.githubusercontent.com/fatxlist/MachPocket/efcb42f53efeeba69c3ae3b33010b98792b0cb4e/v0.14.0/MachPocket-0.14.0-arm64.apk) · [SHA-256](https://raw.githubusercontent.com/fatxlist/MachPocket/efcb42f53efeeba69c3ae3b33010b98792b0cb4e/v0.14.0/MachPocket-0.14.0.sha256) · [Pulse example](example/Pulse.m) · [Orbit example](example/Orbit.c) · [Build instructions](#building)

## Memo · text input and controller subclasses

[Download Memo.ipa](https://raw.githubusercontent.com/fatxlist/MachPocket/efcb42f53efeeba69c3ae3b33010b98792b0cb4e/v0.14.0/Memo.ipa) · [Objective-C source](tests/Memo.m)

1. Choose **Pick IPA or Mach-O**, select Memo and tap **Run**.
2. Tap **Type a note**, type `Привет 🚀!` and press **Save**. Expect **Saved! 10**. The rocket occupies two UTF-16 code units.
3. Close the window and reopen the same IPA. Expect **Restored** and the saved text. **Clear** also clears the stored note.

Memo uses a direct `UIResponder` subclass as its delegate and a `UIViewController` subclass that calls `[super viewDidLoad]`. Android provides the keyboard and editable controls. Single-line fields support placeholders and up to 255 UTF-8 bytes per field. Buttons and lifecycle events submit the current values together. The keyboard's Done key dismisses the keyboard. Per-keystroke delegate callbacks and secure fields are outside this subset. Use test data only.

## Keep · data across launches

[Download Keep.ipa](https://raw.githubusercontent.com/fatxlist/MachPocket/afbc33ceaf320ce17e02cd5ad9680ac26ee1f8bc/v0.13.0/Keep.ipa) · [Objective-C source](tests/Keep.m)

1. Open Keep via **Pick IPA or Mach-O** and tap **Run**. Tap **Save +1** twice. Both **Saved taps** and **File** should read 2 on a fresh install.
2. Switch to another app and return. Look for **Resumed** if Android kept the activity alive.
3. Tap **Close window** and open the same IPA again. Both numbers should still be 2. **Closed normally** confirms the termination callback ran on the previous launch. Android can also stop the process without a termination callback.

The bridge sends launch, active, background, foreground and close callbacks for its UIKit window. The Android host commits changes after each completed call. The private store is keyed by the SHA-256 of the loaded executable payload including libraries. Changing the code starts a separate store. Removing a library shortcut leaves state in place. Clearing MachPocket app data removes all stores and saved packages.

The store holds 32 entries total across integer, boolean and string preferences and virtual UTF-8 documents. Keys and names are limited to 63 UTF-8 bytes and values to 255 bytes. Use a single filename or `Documents/name`. Only the supported NSString and NSFileManager methods access these records. There is no guest access to Android paths through this API.

## Drift · two-finger gestures and bundle textures

[Download Drift.ipa](https://raw.githubusercontent.com/fatxlist/MachPocket/3ae6b167e10c5eea292868df4b516425df046f92/v0.12.0/Drift.ipa) · [ARM64 source](tests/Drift.c) · [Artwork generator](tests/DriftArt.java)

1. Select **Full screen · Android EGL relay**. This also enables the relay.
2. Open Drift.ipa and choose **Run**. Drag the balloon with one finger. Pinch or rotate with two fingers.
3. Choose **Stop** and then **Save report**. Expect `main → 120`, two bundle textures and a nonzero two-finger event count after a pinch.

For comparisons use the same display mode, refresh rate, gestures and duration. Reports include late intervals and estimated missed refreshes. The longest interval includes timing context for the preceding swap, time until the next submission, EGL queue delay, command processing and waiting for the frame callback. Tick-to-wake overlaps the wait. These measurements describe host scheduling and buffer swaps. They cannot establish GPU completion or actual panel presentation times.

<img src="docs/drift.png" alt="Mesa replay of the original balloon before and after a simulated pinch and rotation" width="660">

The sample uses two MachPocket extensions. `MPPollTouches(int *xy, float *aspect)` fills four integers with up to two points in 0–511 coordinates and returns the contact count or −1 on stop. Drift computes drag, scale and rotation from those points. `MPTextureNamed(const char *name)` uploads a flat JPEG or PNG resource from the app bundle into the current 2D texture. Source images are limited to 4 MiB and 4096 pixels per side. The decoder samples down to at most 1024 pixels per side and preserves premultiplied alpha. Compiled asset catalogs and native UIKit gesture recognizers remain unsupported.

The isolated worker writes commands into a 96 KiB shared buffer. Each synchronous Binder request carries the byte count and presentation flag. Android copies the packet into a private reusable array before validation. Replaying the same 120-frame Tide input on both APKs yielded 9,192 command bytes each. The estimated request payload fell from 10,152 to 960 bytes, excluding Binder overhead, replies and shared memory. This measures transport size only.

## Tide · interactive graphics

[Download Tide.ipa](https://raw.githubusercontent.com/fatxlist/MachPocket/7bea8d49e47cd0e6e04658b8d83ccfe17fd6b4d5/v0.11.0/Tide.ipa) · [ARM64 source](tests/Tide.c) · [Frame clock](src/FrameClock.java)

1. Enable **Android EGL relay**. Open Tide.ipa and choose **Run**.
2. Drag the jellyfish across the water. Its color and halo change while you hold it. Release it to let it drift.
3. Choose **Stop animation** to end the session. Expect `main → 110`. Use **Save report** to export timing and input counts.

<img src="docs/tide.png" alt="Mesa replay before and during a simulated touch" width="660">

The test uploads an indexed quad with float vertex attributes and unsigned 16-bit indices. The worker samples the latest single-pointer position from each graphics reply. The MachPocket extension `int MPPollTouch(int *x, int *y)` returns 1 while held, 0 when released and -1 on stop. Coordinates are in the range 0–511 with the origin at top left. The extension is specific to this runtime. It does not implement the iOS touch event system.

The window relay waits for Android Choreographer before each swap. The report separates display refresh rate, successful swaps per second, TextureView update callbacks and the estimated number of missed refresh intervals. Timing uses consecutive frame callback timestamps. The estimate excludes refresh-rate transitions and cannot measure physical display scanout. Texture update counts can lag the last swap.

Tide runs until stopped or interrupted. Successful window swaps renew the worker's four-second watchdog. Switching away from MachPocket requests a stop. A guest that ignores the request is disconnected after a short grace period.

## Aurora · on-screen graphics

[Download Aurora.ipa](https://raw.githubusercontent.com/fatxlist/MachPocket/b5226b2b36cc163708e3bbab0565560147f848b2/v0.10.0/Aurora.ipa) · [ARM64 source](tests/Aurora.c) · [Command encoder](frames.h) · [Android decoder](src/FrameStream.java)

Enable **Android EGL relay** before opening Aurora.ipa. Choose **Run** and look for a moving triangle with a sunset and an orbiting light. Expect `main → 100`, 72 frames, and the renderer name. Save the report for device validation.

<img src="docs/aurora.png" alt="Mesa replay of the Aurora sunset triangle" width="320">

The image comes from a 512 × 512 Mesa replay. The guest supplies vertex and fragment shaders, generates a 128 × 128 RGBA8 texture and sends 311 commands in 72 batches. Each `glFlush` presents the window surface to a TextureView. The 0.10.0 test on a Pixel 10 completed with code 100. Its swap rate measured submission throughput. See Tide above for the new timing metrics.

The experimental window mode supports selected GLES 3 calls, a 512 × 512 logical viewport, GL_TRIANGLES with shader-generated vertices or float vertex buffers and unsigned 16-bit indices, single-string GLSL sources up to 8 KiB, scalar uniforms and RGBA8 textures up to 128 × 128. It uses session-local handles and deferred errors. Window mode and the pixel readback test are separate. Guest shaders run on the Android graphics driver. Use only trusted samples. Tide on Pixel 10 returned 110 with 2,999 swaps. Drift still needs device validation.

## Prism checks

Open each IPA in MachPocket and choose Run. Both probes use [the same C source](tests/Prism.c).

| Probe | Expected result | What it checks |
| --- | --- | --- |
| [Prism.ipa](https://raw.githubusercontent.com/fatxlist/MachPocket/82cc15fbfd356fd3a5f6a11939c4b63e20fa879b/v0.9.0/Prism.ipa) | `main → 90` | Numeric CMTime, contiguous CMBlockBuffer, Date reference time and synchronous Swift task allocation |
| [PrismGL.ipa](https://raw.githubusercontent.com/fatxlist/MachPocket/82cc15fbfd356fd3a5f6a11939c4b63e20fa879b/v0.9.0/PrismGL.ipa) | `main → 91` | Scissor and clear operations on a 64 × 64 EGL surface, followed by a red and blue pixel check |

**Pixel readback** — Enable **Android EGL relay** before opening PrismGL.ipa. Expect `Graphics: Android EGL relay`, `main → 91` and an Android renderer name. Save the report even if initialization fails.

The optional [relay](src/PixelRelay.java) keeps guest code in the isolated worker. A dedicated thread in the Android app owns the EGL context. PrismGL uses a 64 × 64 offscreen buffer. Aurora uses an EGL window. The relay is off by default and cannot be selected together with CPU graphics.

For comparison, turn the relay off and run these tests separately.

1. Enable **CPU graphics test** before picking the IPA. Expect `Graphics: CPU RGBA8` and `main → 91`. The [software framebuffer](softgl.h) supports only clear, scissor, viewport validation, error queries and in-bounds RGBA8 reads. Other GL imports can fail to link.
2. Disable the checkbox for the default EGL path. Expect `Graphics: EGL ES 3` and `main → 91`. This mode calls the driver inside the isolated process. If the worker disconnects, check **Last stage**. The first `eglInitialize` has its own 15-second deadline. Once it returns, the worker starts a fresh four-second timer. The output shows initialization time on success and the EGL error code on context failure. A driver timeout is reported separately. The last stage alone cannot establish the cause of a crash.

The default mode needs an ES 3 driver in the isolated worker. It runs offscreen. Code 1 indicates a GL error and code 2 indicates incorrect pixel values. There is no EAGL view, video decoder or Swift async scheduler.

On Android, the compatibility report labels sampled system imports. `[bridge]` means a handler exists, `[EGL]` requires driver lookup and `[missing]` has no handler. Unchecked entries include local library imports. These counts cover inspected entries only. A handler can still reject unsupported arguments.

For large files the importer reads distant ZIP metadata in blocks of up to 128 KiB. When copying large file-backed segments, the worker can discard clean source pages in 4 MiB batches. Existing executable size limits still apply.

## System API checks

[Download Relay.ipa](https://raw.githubusercontent.com/fatxlist/MachPocket/3125aab629d043b65ffa1f4056e16fcdbb82e5c0/v0.8.0/Relay.ipa) · [Test source](tests/Relay.c) · [Implementation](systems.h)

Version 0.8.1 handles embedded and trailing NUL bytes in UTF-8 input before forwarding text to Android iconv. To retest code 4, use the same Relay.ipa from 0.8.0.

Pick Relay.ipa and tap Run. A successful run prints `Relay / ARM64` and `main → 80`. Other return codes identify the failed check.

| Code | Check |
| --- | --- |
| 1 | Parallel dispatch_apply_f with shared swift_once initialization |
| 2 | zlib compression and decompression |
| 3 | SQL query in memory |
| 4 | iconv text conversion |
| 5 | XML string operations |
| 6 | CoreText font name and size |
| 7 | Static PNG type and image count |
| 8 | QuartzCore clock and 160 MiB zero-filled data section |

If a dylib has unknown dependencies, MachPocket tries to read its chained imports. The report lists entry counts and up to eight sample symbols per library. The scan covers up to 262,144 entries in a table of up to 16 MiB at an offset up to 1 GiB. Seeking in a compressed archive may take time. Counts indicate imports, not runtime call frequency.

## Streaming library loading

[Download Atlas.ipa](https://raw.githubusercontent.com/fatxlist/MachPocket/cc965ba5496756c212aa15e7b9a5f48952540e33/v0.7.0/Atlas.ipa) · [Test source](tests/Atlas.c) · [Library build](tests/runtime.sh)

Pick Atlas.ipa and tap Run. Expected output: `Atlas 🌍` and `main → 70`. The test reads both ends of a 40 MiB section, converts a CoreFoundation string, and checks pixel values after fill, alpha blending, and rectangle clearing. The bitmap stays in memory.

During import, MachPocket checks library headers and records ARM64 slice offsets. At launch, it streams the selected slices in 128 KiB chunks. Payloads up to 32 MiB go through SharedMemory. Larger payloads need extra disk space for the unpacked slices and the main binary. The isolated worker receives a read-only file descriptor and maps the data into memory. JNI reads that buffer directly.

The total limit for library slices is 1 GiB. The loader reserves up to 512 MiB of virtual address space for library segments, including demand-zero pages. It copies at most 128 MiB of initialized code and data for binding and page protection. Large-file support does not guarantee system API compatibility.

## Swift ABI and JavaScriptCore string checks

[Download Wire.ipa](https://raw.githubusercontent.com/fatxlist/MachPocket/c8d0906c177fd50e3e9e516d72a368c51f7c1725/v0.6.0/Wire.ipa) · [Source](tests/runtime.sh)

Pick Wire.ipa and tap Run. Expected output: `main → 60`. This C test calls Swift ABI functions, verifies one-time initialization, and converts the string `Я🚀` between UTF-8 and UTF-16. OS version checks report a fixed iOS 15.0.0 profile. That value does not imply system APIs are present.

In the report, MachPocket counts JavaScriptCore entries in the supported chained imports table. Zero means there are no direct entries for that library in that table; dynamic lookups or calls through other libraries may still exist.

For each checked dylib, the loader reads the header and up to 1 MiB of load commands from the selected ARM64 slice. On failure, the report lists every unrecognized dependency of that library.

## Nested libraries and weak imports

[Download Runtime.ipa](https://raw.githubusercontent.com/fatxlist/MachPocket/d75ed5a7e0a88158c7ffeb767a8d5b24d043ff3d/v0.5.0/Runtime.ipa) · [Test source](tests/runtime.sh)

Open Runtime.ipa and choose Run. Expected output: `main → 42`. This C++ test calls two Swift ABI allocation functions. The Mid library calls Leaf. The program checks the pointer to a missing weak symbol before calling it. For a required symbol, the loader returns an error when no implementation exists.

The report lists required and weak dependencies separately and shows up to four sample symbols per library from the chained imports table. Static inspection does not guarantee the program will run.

## Large IPA imports

MachPocket reads `LC_LOAD_DYLIB` commands from the main ARM64 binary and unpacks the needed libraries from `Frameworks`, including their dependencies. The report lists their paths in import order. Duplicate required entries and limit overflows are diagnosed separately. The Many test calls 13 functions from separate libraries and skips 10 unused frameworks.

The 512 MiB archive limit is gone. MachPocket copies the IPA into cache in 256 KiB chunks while keeping a 128 MiB reserve. A 1 GiB file needs about 1.13 GiB of free space. Copying can be canceled. Saving to the library turns the temporary copy into a permanent one.

The main executable limit applies to the selected ARM64 slice and is 64 MiB. If a file fails to launch, tap **Save report**. The import test with a 513 MiB asset runs in CI with a 48 MiB Java heap cap.

## Examples in 0.4

The [Score](example/Score.m) example defines two Objective-C classes via `@implementation`. The loader reads their metadata and method addresses from Mach-O. The counter lives in an instance variable. Addition and subtraction call separate libraries inside the IPA.

**[Download Score.ipa](https://raw.githubusercontent.com/fatxlist/MachPocket/bd772c7472f8ef9f06b2637ced1/v0.4.0/Score.ipa)** · [Class metadata reader](metadata.h) · [Library binder](dylib.h)

## First run

1. Download the APK from the link above. It is signed with the same key as the initial local 0.1 build.
2. Install the APK on Android 10 or newer (ARM64). All five examples are bundled in the app.
3. Launch **Score**. Tap `+ 1` twice, `− 1` once, then `Reset`. Expected sequence: 0 → 1 → 2 → 1 → 0. At zero, the decrement button should be disabled.
4. Open **Pulse**. Tap `One more` twice. The heart changes to a star, then a bolt. The counter shows `002`. `Reset` returns to the heart and `000`.
5. Close the window and launch **Orbit**. It renders a Mandelbrot fractal. Enter `4` in the argument field and run again to zoom in.
6. Open `2 more examples` and launch **Hello World**. This is [Mike Donaghy's source](https://github.com/leachim6/hello-world/blob/a152253b102999bf31988fef077101022e2ad1a5/o/Objective%20C.m) unchanged, built for ARM64 iOS with a minimal Foundation header. Expected output: `Hello World` and exit code 0. [MIT License](example/hello/LICENSE).
7. Download [Linked.ipa](https://raw.githubusercontent.com/fatxlist/MachPocket/bd772c7472f8ef9f06b2637ced1/v0.4.0/Linked.ipa), tap **Pick IPA or Mach-O**, then **Save**. Open Linked from the library. Its `Info.plist` sets the name to Compute. It calls a function in `Scale.dylib` and returns `main → 42`. The close button next to the name removes only the saved copy.

> [!IMPORTANT]
> CI generates a fresh debug key on every build. Android only allows installing an update over an existing APK when the certificates match. For regular local updates, keep your keystore outside Git.

## What runs

| Feature | Support in 0.14.0 |
| --- | --- |
| Executable | ARM64 Mach-O PIE for iOS with `LC_MAIN`, thin or Fat32/Fat64, up to 64 MiB per ARM64 slice |
| IPA | Limited by free space, up to 100,000 entries, single `.app` bundle. Executable name from `CFBundleExecutable`, falling back to folder name without `.app` |
| Console | `puts`, `strlen`, `strcmp`, one argument, up to 16 KiB of output |
| Objective-C | Class and selector lookup, selected `objc_msgSend` calls, class creation and handler registration via `class_addMethod`. Up to 16 direct subclasses of `NSObject`, `UIResponder`, `UIViewController` and selected view classes, with 16 instance methods and 256 bytes per instance. Limited `objc_msgSendSuper2` for instance methods |
| ARC | Partial `retain`, `release`, `storeStrong`, and return-value operations. The 4096-object pool is freed only when the worker exits |
| Foundation | UTF-8, ASCII, and UTF-16 strings, UTF-16 substring boundaries, string containment, integer `NSNumber`, `NSLog` without format specifiers, short arrays, single-entry dictionary, limited `NSUserDefaults` and virtual text files |
| UI | Subset of `UIApplicationMain`, `UIWindow`, and `UIViewController`. Vertical stack of labels, single-line text fields, buttons and images. Lazy `viewDidLoad`. Three built-in symbols and standalone PNG/JPEG files from the bundle root |
| Libraries | Up to 64 direct and nested dylibs and `.framework` binaries from `Frameworks` via `@rpath`, up to 1 GiB of input slices and 128 MiB of code and data combined. Exports from `__text`, basic data segments, and chained fixups without initializers |
| C++ | `new`, `delete`, `new[]`, `delete[]`, and sized deallocation. No exceptions or standard containers |
| [CoreMedia and Swift overlays](media.h) | Numeric times, contiguous buffers, static Date intervals and synchronous task storage |
| NSString | Prefix and suffix checks, appending within the 255-byte text limit |
| View state | UIView-style tags, direct child lookup, hidden rows, interaction flags and selected button titles |
| [OpenGL ES](gles.h) | Offscreen EGL and a window relay for selected shader, texture and triangle commands |
| Swift ABI | `swift_slowAlloc` and `swift_slowDealloc` up to 16 MiB per allocation, thread-safe `swift_once`, OS version query. `swift_retain`, `swift_release`, `swift_errorRetain`, and `swift_errorRelease` only for `nil` and MachPocket objects |
| Parallel work | Synchronous dispatch_apply_f with automatic queue and up to two threads for independent computation. Keep UI, SQLite and shared runtime objects on the main guest thread |
| SQLite | In-memory databases using `:memory:`, prepared statements and selected binding, query and result functions. No file persistence or native extensions |
| Compression and text | zlib compress, compress2, compressBound, uncompress, crc32, adler32 and zlibVersion. Android iconv. The libxml2 subset provides xmlStrdup, xmlStrlen, xmlStrcmp, xmlStrEqual and xmlFree without XML parsing |
| QuartzCore, CoreText and ImageIO | CACurrentMediaTime, requested font name and size without rendering, static PNG structure checks and metadata without pixel decoding |
| CoreFoundation | Short UTF-8 strings up to 255 bytes, UTF-16 length, retain and release for MachPocket objects |
| CoreGraphics | DeviceRGB, premultiplied RGBA8 context up to 16 MiB, unantialiased rectangle fill and clear. No Metal |
| JavaScriptCore | 10 `JSString` functions for creation, comparison, conversion, and lifetime management. No JS contexts or execution |
| Unsupported | Full Swift runtime, full ARC, weak references, arbitrary inheritance chains and class methods from metadata, full UIKit and Foundation, Metal, Darwin syscalls, `arm64e`, storyboards, `Assets.car`, encrypted IPAs |

Preflight inspection reads headers and dependencies. Passing inspection does not guarantee that every symbol or method is implemented. Use the example sources as a reference when building your own programs.

## How it works

- [PackageFile](src/PackageFile.java) reads the package without extracting arbitrary paths to disk. [Compatibility](src/Compatibility.java) checks architecture, encryption, entry point, and dependencies.
- [Session](src/Session.java) passes the image via shared memory or a temporary file to an [isolated worker](src/Worker.java). Calls have a four-second watchdog, renewed by successful window swaps. The initial EGL driver setup gets a separate 15-second interval.
- [Runner](runner.c) maps segments into memory, processes supported chained fixups, and calls `main`. Image base address is `0x100000000`, segment alignment is 16 KiB, and image limit is 64 MiB.
- [Objective-C bridge](bridge.h) translates supported messages into a window snapshot. Android renders the views and sends back the tapped button index. The Mach-O handler updates state, and Android redraws the window. Objects live until the session closes.

> [!WARNING]
> Run only trusted builds. MachPocket executes native code without signature verification. Process isolation does not guarantee safety against malicious files. The app requests neither network access nor all-files storage permission.

## Building

[deps.sh](deps.sh) fetches [SQLite 3.50.4](https://sqlite.org/copyright.html) (public domain) and [zlib 1.3.1](https://zlib.net/zlib_license.html) (zlib license), verifies SHA-256 and compiles both for ARM64. The archives are cached in build/deps.

Linux x64, JDK 21, Android SDK Platform 37.0, Build Tools 37.0.0, NDK r29, Clang and `ld64.lld` 18 or 19, Python 3, curl, tar, zip and unzip. Set `ANDROID_HOME` and `ANDROID_NDK_HOME`.

```bash
CLANG=clang-18 LD64=ld64.lld-18 bash build.sh
```

Outputs are written to `build/MachPocket.apk` and `build/assets/`. A local debug keystore is generated at `build/debug.jks`; do not commit it. For environments without NDK, a `CROSS_GCC` mode supports GNU ARM64 with compatible libc imports.

[GitHub Actions](.github/workflows/apk.yml) builds the APK, verifies the signature, and runs Java and ARM64 tests under QEMU. Tests cover package import, slice selection, Orbit and Hello World output, `Scale.dylib` binding, and button taps in Pulse and Score. They do not replace testing the Android UI on a device.

## Feedback

After a launch attempt, tap **Save report**. The file includes the phone model, API level, inspection details, and program output. Review the text before sharing.

In [Issues](https://github.com/fatxlist/MachPocket/issues), include your phone model, Android version, build number, steps taken, and the error message. Do not post private apps or personal data.

[MIT](LICENSE) · Independent experimental project.
