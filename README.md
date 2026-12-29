# Games (PcGames)

The game hub, the instant replay and the performance overlay of LineageOS for PCs. The hub is one full-screen place
for the PC's games, made for a controller: the Android games and the Linux games of the containers, with their art.
The instant replay keeps the last minutes of the screen and of the sound encoded in memory, and saves them to a
video file without stopping the game.

## The hub

`HubActivity` opens from its launcher icon. It takes `org.lineageos.pcgames.action.OPEN_HUB` for the
controller's Home button, which the system sends once that shortcut exists (see "Not done yet").

What it lists (`GameSources`, `core/Game.kt`):

- Android games: the launcher apps whose `ApplicationInfo.category` is `CATEGORY_GAME` (or that still set the old
  `FLAG_IS_GAME`), and every app the key mapper has a profile for, since many games never set the category. The
  key mapper gives those through `ProfilesProvider` (`content://org.lineageos.pckeymapper.profiles/packages`,
  signature permission `org.lineageos.pckeymapper.permission.READ_PROFILES`).
- Linux games: the launcher entries of the containers whose desktop file has the `Game` category, Steam itself
  included, from PcWayland's catalog through `LinuxGamesProvider` (`content://org.lineageos.pcwayland.games/games`
  and `/icon/<id>`, permission `ACCESS_SHORTCUTS`).

A missing source (the key mapper or the compositor not installed or not answering) adds nothing; the hub shows
what the others give. The list is read again each time the hub comes to the front.

The screen: the focused game's name, source and button hints at the top, over its own art blurred and darkened
(`Modifier.blur`, a GPU `RenderEffect`), which fades to the next game's as the focus moves. Below, one shelf per
source, each sorted by name. A card is the app's banner when it ships one (Android TV banners), else a cover
made from its icon: the icon's most common saturated hue, darkened for the card and lighter for a glow behind
the icon (`core/CoverColors.kt`). Grey icons get a hue from the game's name. Only what is on the PC is shown:
no art is downloaded.

Controls: the D-pad or the left stick moves the focus (Android turns the stick into D-pad keys), A opens the
game, X opens its options, Y opens the search, B closes what is open and then leaves the hub. `HubActivity` turns
the controller's A into the confirm key and sends B to the back dispatcher itself, so the same code serves the
controller, the keyboard, the mouse and touch. The search filters the shelves while typing, by any part of the
name, ignoring case and accents (`GameLibrary.normalize`).

Options (`GameActions`): play, key mapper (Android games), app info and uninstall. Android games go through the
package manager and Settings; Linux games through PcWayland's activities for launchers (`LaunchAction`,
`LinuxAppInfoActivity`, `UninstallActivity`), with the game's shortcut id in `EXTRA_SHORTCUT` and the hub's
display in `EXTRA_DISPLAY`, so the game's window opens where the hub is.

The design is our own: a dark screen made to be read from a distance, a warm accent for the focus and a teal
one for state. It does not follow any other console or desktop interface.

## The instant replay

Off by default; the person turns it on in the hub's replay page (the chip at the top right). It then runs as
`ReplayService`, a foreground service of type `mediaProjection` with its notification (save, turn off) for as
long as it records, and starts again after a restart (`ReplayBootReceiver`, on `USER_UNLOCKED`) while it stays
on.

Settings, kept for the next start (`ReplayState`, `core/ReplayPlan.kt`); changing one while it records starts
the recording over, and the page says so:

- Resolution: Screen (the display's own size), 1440p, 1080p, 900p, 720p, 540p or 480p, by the short side of the
  picture and in the display's shape (1080p is 1728 x 1080 on a 2560 x 1600 screen). The page offers the
  display's size and the resolutions below it; a saved one as large as the display or larger records at the
  display's size. The default is 1080p, which is the display's size on smaller screens. The bitrate follows
  the area: 12 Mbit/s at 1080p, never under 2 Mbit/s.
- Software encoder: "Only the graphics card's encoder" (the default) or "Use the processor when the GPU has no
  video encoder". See below.
- Length: 30 seconds, 1, 2 or 5 minutes, or a length typed as minutes and seconds (`1:30`) or minutes
  (`1,5` or `1.5`), at least 15 seconds; 1 minute by default. The most it keeps is what fits in a quarter of the
  memory free when it starts, at the chosen resolution's bitrate with room for overshoot, in steps of 5 seconds:
  about 4 minutes at 1080p with 2 GB free. A length over that becomes that, and the page shows it.

How it records:

- Video (`ScreenEncoder`): a `VirtualDisplay` with `VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR` (allowed by
  `CAPTURE_VIDEO_OUTPUT`, so there is no MediaProjection prompt) mirrors the default display into the input
  surface of `c2.pc.avc.encoder`, the GPU's H.264 encoder, so the frames go from the compositor to the encoder
  as GPU buffers. Both have the chosen resolution's size; 60 frames per second; a key frame every 2 seconds, and a repeated frame after 100 ms of a still
  screen so the key frames keep coming. Windows of Linux apps are Android windows, so they are in the mirror.
  Content that protects itself (`FLAG_SECURE`, DRM video) comes out black, as in any recording. A new resolution
  or a rotation starts the recording over at the new size.
- Without the GPU's encoder (`persist.vendor.pc.hwvideo 0`, a GPU without one such as nouveau, or one that does
  not start) the replay records only when the person turns on the software encoder on the replay page (off by
  default, kept in `ReplayState`). Then it uses the platform's H.264 encoder on the processor,
  `c2.android.avc.encoder` (found by name in `MediaCodecList`; any other software-only H.264 encoder of the
  system if that one is missing), through the same mirror, buffer and saving: at most 1280 x 720 in the
  display's shape (the `VirtualDisplay` gets the smaller size and the compositor scales the mirror into it),
  30 frames per second, 9 Mbit/s at 1080p in proportion to the pixels (4 Mbit/s at 720p). The GPU's encoder
  always goes first. With the option off the replay does not start: it turns itself off and says in a
  notification that the option exists. The software encoder at 60 frames per second and full size would take
  a core from the game, which is why it is opt-in and capped (`ReplayEncoder` in `core/ReplayPlan.kt`).
- Sound (`SystemAudioEncoder`): what the PC plays, in AAC at 48 kHz stereo, 160 kbit/s. It is the capture
  `AudioPlaybackCaptureConfiguration` makes: a loop back mix of the media, game and unknown usages, so the sound
  still plays. That class needs a MediaProjection; this app registers the same mix as an audio policy of its own
  (`MODIFY_AUDIO_ROUTING`) and reads it with `CAPTURE_AUDIO_OUTPUT`. Calls are never captured, and apps that
  refuse playback capture stay out. When the policy is refused the replay keeps the video only.
- The buffer (`core/ReplayBuffer.kt`): the encoded frames and audio blocks in memory, cut at key frames only, so
  it always starts with one and holds a little more than the chosen length, never less. A cap of 1.5 times the
  target bitrate over the length cuts sooner when the encoder overshoots. 1 minute at 1080p is about 90 MB.
- Saving (`ReplaySaver`): `MediaMuxer` copies the buffer into an MP4 in `Movies/Replays`, named
  `Replay <date> <time>.mp4`, without encoding again; it takes well under a second and the game goes on. The file
  stays pending (hidden from galleries) until it is complete, and the notification then opens it.

Saving: from the replay page, from the notification, and from the system's shortcuts through
`ReplayCommandReceiver` (`org.lineageos.pcgames.action.SAVE_REPLAY`, signature permission
`org.lineageos.pcgames.permission.CONTROL_REPLAY`).

## The performance overlay

Off by default; the person turns it on in the hub's overlay page (the "Overlay" chip at the top right). It then runs
as `HudService`, a foreground service (type `specialUse`) with a quiet notification that has a button to turn it off,
and starts again after a restart (`HudBootReceiver`, on `USER_UNLOCKED`) while it stays on. The hub had no
performance numbers before: this is new.

What it shows, once a second, in a small dark box (`hud/HudOverlay.kt`, text from `core/HudPlan.kt`):

- FPS: the frame rate SurfaceFlinger counts for the game's task, from WindowManager's task FPS callback
  (`registerTaskFpsCallback`, permission `ACCESS_FPS_COUNTER`). It covers the game's whole window tree, SurfaceView
  included, so it is the rate the game really presents, not the hub's or the overlay's. The system reports it only
  while frames come; after 2 seconds without a report (a paused game, a loading screen) the overlay shows 0.
- CPU: the load of the whole machine from `/proc/stat` (Task Manager's `CpuTimes`/`CpuUsage`) and the package
  temperature: the CPU's hwmon driver by name, from a table of real drivers with the label of their package sensor
  (`coretemp` "Package id 0", `k10temp` and `zenpower` "Tdie" or "Tctl"), else the `x86_pkg_temp` thermal zone
  (`CpuTemperatureReader`).
- GPU: load and temperature from Task Manager's `GpuReader` (amdgpu `gpu_busy_percent`, i915 and xe from their idle
  counters, the card's hwmon `temp1_input`). nouveau has no load counter: only its temperature shows.
- Power: the battery's draw while on battery (current times voltage from the health service, `BatteryManager`), and
  the graphics card's power from its hwmon folder (`power1_average` or `power1_input` on amdgpu and nouveau, the
  `energy1_input` counter on discrete Intel cards) (`GpuPowerReader`). On an AMD APU the amdgpu number is the whole
  chip's. A desktop with an integrated Intel GPU has neither, and the line is left out. The processor's own power
  (RAPL) is not shown: its files are root only since the PLATYPUS side channel.
- RAM: used and total memory (`ActivityManager.MemoryInfo`).

A measure the PC does not give is left out rather than shown as 0. The core readers keep their earlier reading, so the
first second after the overlay appears has no loads yet.

Settings (`HudState`, kept for the next start; a change applies at once while it runs):

- Show over: Games (the default: the Android games the hub lists, by category or key mapper profile) or Every app.
  Windows of Linux games belong to the compositor's app and cannot be told apart from other Linux windows yet, so
  Linux games need Every app. It never shows over the home screen, recents, the hub or the lock screen.
- Corner: top left (the default), top right, bottom left or bottom right, in the game's own window: a windowed game
  on the desktop has it in its window's corner, a full-screen game in the screen's (`HudPlacement`). It follows a
  window that moves within a second.
- Text size: small, medium (the default) or large.
- What it shows: the frame rate only, one row with the frame rate, CPU and GPU, or everything one line each (the
  default).

How it is drawn: a `TYPE_SECURE_SYSTEM_OVERLAY` window (`INTERNAL_SYSTEM_WINDOW`, granted by the platform signature)
marked as a trusted overlay, not focusable and not touchable, on the display of the focused task
(`createWindowContext`). Being trusted, touches go through it to the game without the untrusted overlay block, and
games that hide other apps' overlays (`HIDE_NON_SYSTEM_OVERLAY_WINDOWS`) do not hide it. The focused task comes from
`ActivityTaskManager.getFocusedRootTaskInfo` and a `TaskStackListener` (`MANAGE_ACTIVITY_TASKS`); the lock screen
from `KeyguardManager.addKeyguardLockedStateListener` (`SUBSCRIBE_TO_KEYGUARD_LOCKED_STATE`). It is a system window,
so the instant replay records it too.

## Permissions

Privileged (`etc/privapp-permissions-pcgames.xml`): `CAPTURE_VIDEO_OUTPUT`, `CAPTURE_AUDIO_OUTPUT`,
`MODIFY_AUDIO_ROUTING` and `START_FOREGROUND_SERVICES_FROM_BACKGROUND` (the start after a restart), and for the
performance overlay `ACCESS_FPS_COUNTER` and `SUBSCRIBE_TO_KEYGUARD_LOCKED_STATE`. Signed with the platform key, so
`ACCESS_SHORTCUTS`, the key mapper's `READ_PROFILES`, `INTERNAL_SYSTEM_WINDOW` and `MANAGE_ACTIVITY_TASKS` are
granted. `POST_NOTIFICATIONS` is
granted up front (`etc/pc-games-default-permissions.xml`) and can be revoked.

## Files

```
core/src/.../core/   Game (sources, shelves, search), CoverColors, ReplayBuffer, ReplayPlan (resolutions,
                     encoders, lengths, typed lengths, bitrate, memory), ReplayNames, HudPlan (overlay settings,
                     text, placement, battery power), HudSensors (CPU temperature, GPU power, the sampler)
src/.../             HubActivity, HubViewModel, GameSources, GameActions
src/.../ui/          Theme, GamesPage, GameCard, Overlays (search, options, chips), ReplayPage, HudPage
src/.../replay/      ReplayService, ScreenEncoder, SystemAudioEncoder, ReplaySaver, ReplayState, ReplayReceivers
src/.../hud/         HudService, HudOverlay, HudState, HudBootReceiver
etc/                 privileged and default permissions
tools/typecheck.sh   compiles core and src on the host, no Android build
```

## Checking without a build

`tools/typecheck.sh` compiles `core/` and `src/` with the tree's Kotlin compiler and Compose plugin against the
prebuilt androidx jars and the framework, coroutines and MediaProvider jars of a previous build
(`out/soong/.intermediates`), with Task Manager's `core/` sources (`PcTaskManagerCore` in Soong). It builds no APK.

## Not done yet

- The controller's Home button and the quick panel over a running game (resume, save the replay, key mapper,
  quit), and the keyboard shortcut Meta+Alt+R to save the replay: both are new gestures in frameworks/base's
  `KeyGestureController`, which send `OPEN_HUB` and `SAVE_REPLAY`.
- The microphone in the replay, mixed in when saving, and a longer recording started and stopped by hand.
- Play time and a "Continue" shelf (`UsageStatsManager` for Android games, the compositor's window focus for
  Linux ones).
- Key mapper profiles edited from the hub.
- Performance overlay: Linux games under "Games" (PcWayland's window activity would need to carry the app's
  shortcut id), the processor's power, and SELinux rules for enforcing mode: the device is permissive, and
  `platform_app` needs read access to `/proc/stat`, `/sys/class/hwmon`, `/sys/class/thermal` and the DRM card folders,
  which carry the generic `sysfs` label (the same gap Task Manager has).
- Each game of the Steam library on its own (a `steam_library` request to pc-containerd) and Flatpak games.

## License

Apache License 2.0 (`LICENSE`).

## Credits

- [Jetpack Compose](https://developer.android.com/jetpack/compose) and AndroidX: the prebuilts of this tree.
- AOSP's SystemUI screen recorder (`RecordingService`, `ScreenMediaRecorder`, `ScreenInternalAudioRecorder`) and
  `AudioPlaybackCaptureConfiguration` were read for how a recording and a playback capture are set up; no code was
  taken.
- [NVIDIA ShadowPlay](https://www.nvidia.com/en-us/geforce/geforce-experience/shadowplay/) and AMD ReLive: the
  idea of a replay that is always recording; no code or design was taken.
- [MangoHud](https://github.com/flightlessmango/MangoHud): the idea of a performance overlay in a corner of the game;
  no code or design was taken.
