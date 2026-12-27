# The cover screen animation that moves to sound: research and design

**Status:** December 26, 2026. Built, and checked on the emulator with a test tune. Not yet tried on a phone, or with real music.

## What the good ones do

| What | Seen in | In Foldate |
|---|---|---|
| Bars spaced the way we hear, not evenly by frequency, so music fills all of them | [cava](https://github.com/karlstav/cava/blob/master/CAVACORE.md) | 48 bands from 40 Hz to 13 kHz, the narrow ones low |
| Rise at once, fall as if by gravity; bars next to each other move together | cava | **Feel**, from calm to punchy |
| Adjust to the loudness, so quiet songs move too | cava | A level that follows the last seconds, and the same look at any volume |
| Marks that stay at the highest point, then fall; mirrored, round and dotted versions | [audioMotion-analyzer](https://audiomotion.dev/) | **Falling marks**, **Mirrored**, Ring, Dots |
| Light around the edge of the screen, only while music plays, moved a little against burn-in | [Muviz Edge](https://cafebazaar.ir/app/com.sparkine.muvizedge?l=en) | Edge light, and **When nothing plays** |
| Bass moves the big things, high notes the details; a beat is what stands out from the last moments | [an audio-reactive visualizer, explained](https://dev.to/7g3n/how-i-built-an-audio-reactive-3d-visualizer-with-threejs-and-the-web-audio-api-6an) | Orb and Bloom; **On every beat** |
| Very little, done well | [Nothing's Glyph lights](https://9to5google.com/2022/07/19/nothing-phone-music-visualization-mode/) | Dark background, one design at a time |

## What people complain about, and what we do

[MakeUseOf's comparison](https://www.makeuseof.com/best-music-visualizers-android/) and store reviews name the same four things.

- **Flashing**, a danger to some. Nothing flashes here: a beat makes the design bigger or sends something out, never lights
  up the screen, and at most about three beats a second count.
- **Battery.** Listening starts when something plays and stops 2.5 seconds after. Hidden and silent, it draws nothing.
- **The microphone picks up voices.** Foldate listens to what the phone plays, not to the room, so it works with headphones.
- **The permission.** See below.

## Hearing what plays

[`Visualizer`](https://developer.android.com/reference/android/media/audiofx/Visualizer) on session 0 gives the phone's
whole output, 1,024 samples of 8 bits at a time. Measured on the emulator (Android 16):

- Without the Microphone permission (`RECORD_AUDIO`) it's refused. There's no other way to get at other apps' sound without a
  screen-recording prompt each time.
- With it, about 50 readings a second, also with another app in front, and with only the notification that Foldate is running:
  its accessibility service isn't needed. Android records no use of the microphone.
- The sound comes after the volume. At a low volume it no longer fits in 8 bits, so below -30 dB Foldate asks for it
  stretched (`SCALING_MODE_NORMALIZED`) and undoes the flattening that brings.

Others have found the [word "microphone" puts people off](https://blog.stylingandroid.com/visualiser-part1/), so Foldate asks only
when someone turns on Music modes, says first what it's for, and shows a made-up song until then.

## Where it goes

In the app it's called **Music modes**, a section of its own in the Cover tab (at first it was one of the backgrounds, where it was
hard to find). It takes the background's place only while something plays. Widgets are hard to read on top of most designs, so
they step aside and the clock moves into their place, unless **Shown with it** says otherwise. Silence counts after two seconds, so the
gap between two songs doesn't bring everything back for a moment. Nothing is drawn in silence unless it's set to rest.

## Drawing it

Nine designs: Bars, Dots, Line, Waves, Ridges, Ring, Orb, Edge light, Bloom. Up to 60 frames a second while there's sound (52
measured), at most 30 at rest. Measured on the emulator, as a share of one core for drawing:

| | First version | Now |
|---|---|---|
| Bars, Dots | 35% | 22% |
| Waves | at least 68% | 22% |
| Ridges | 95% | 19% |
| Orb, Edge light | 13-17% | the same |
| A calm animation, for comparison | 12% | the same |

What helped: the design is drawn once and used twice, sharp and blurred for the glow, and the long curves are given to the
graphics chip as triangles (`SoundMesh`) rather than as paths, which Android cuts up anew for every frame. Listening takes
about 5% more.

## Still to do

- Try it on real phones: music apps, video, calls, Bluetooth, and Samsung's own sound effects (Dolby Atmos, equalizer), which
  use the same part of Android.
- Real battery use over an hour.
