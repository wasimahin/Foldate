# Privacy

**Foldate collects nothing.** No analytics, no ads, no account, and no crash reports sent. Everything it measures stays on
your phone, unless you share it yourself.

## Network

Foldate's only network use is updating itself: it asks `api.github.com` for this project's release list and downloads
the APK from GitHub when you tap **Update**, or by itself if you turn on **About > Updates > Update by itself**. It checks when you
open Foldate and about twice a day in the background. GitHub sees the request like any web request (your IP address and
that it came from Foldate). Turn it all off in **About > Updates > Check automatically**.

## Permissions

| Permission | Why |
|---|---|
| Display over other apps | Draws the fold and unfold animation over the app you're using |
| Foreground service | Keeps following the hinge while you use other apps |
| Internet | Update checks and downloads from GitHub, nothing else |
| See whether you're online | Lets the background update check wait until there's a connection |
| Install apps | Installs Foldate's own updates, never another app: when you tap **Update**, or by itself if you turn that on. Works only once you allow it in Android's settings |
| Update without asking each time | Once you've allowed the above, Android doesn't ask again for each of Foldate's own updates |
| Notifications (optional) | Shows that the fold animation is on, with a Turn off button, and tells you when an update is out or has installed itself |
| Run in the background (optional) | Stops battery saving from closing Foldate and its animation. Only if you tap **Keep it running** |
| Start after a restart | Brings the fold animation back after you restart the phone, if you had it on |
| Microphone (optional) | Only for the cover screen's Music modes. Android asks for it before an app may look at what the phone itself is playing; the microphone is never used. Only if you turn them on and allow it. See below |
| Change audio settings | Android wants this too for the same thing. Foldate changes nothing about your sound |
| App list (launchable apps only) | Side Home shows your apps, and the Split tab lets you pick apps to pair |
| Accessibility service, "Foldate split screen" (optional) | For Side Home: reads where windows are, which app each belongs to (its package name) and the split divider's controls; draws a bar under each half of a split and passes a tap on a bar on to the app under it; and plays the drag or tap that places Side Home or works the divider, only when you swipe up a bar or tap the tile. For Side Home it doesn't read what apps show, and it never types. With the bars off and the tile out of Quick Settings, it receives nothing. It also takes the screen picture described below, only if you choose that look. Only if you turn it on in Accessibility settings |

## Pictures of your screen

Foldate takes none unless you choose **Your app** in the **Cover** tab, under **Opening and folding**. With that look,
the accessibility service takes one picture of the main screen each time you open the phone, or turn back to open while
folding it, and Foldate shows it, blurred, on the cover screen. Folding takes one too, but only with **Move the app to
the cover screen** set to **Once shut**. It's kept only in memory and dropped when the phone is fully open or shut. It's
never saved to storage or sent anywhere. Nothing is taken while the phone is locked, and apps that block screenshots
stay hidden. Every other cover screen look works without pictures, and the always-on cover screen never shows one.

## Pictures you choose

For the always-on cover screen, Side Home's background and Foldate's photo widget you can choose your own pictures or GIFs, in Android's
photo picker. Foldate sees only the ones you pick. It keeps its own copies in its private storage, which other apps
can't read, and never sends them anywhere. Android's backup leaves them out. Remove or replace a picture in Foldate and
its copy is deleted; the original in your gallery is never touched.

Whatever you put on the always-on cover screen, your message and widgets included, can be seen by the people around you.

## Sound

If you turn on **Music modes** for the always-on cover screen, and allow it, Foldate looks at the sound your phone
is playing while that screen or its preview shows, and only while something plays. It looks at a fiftieth of a second at a
time, works out how loud the low and high notes are, draws that, and overwrites it with the next. Nothing is recorded, saved
or sent, and it doesn't know what is playing or in which app. Android calls the permission for this Microphone and asks whether
Foldate may record audio, because it has no separate one. **Foldate never turns the microphone on**, so it can't hear you
or the room. Take the permission back in Android's settings any time; everything else keeps working.

## Widgets

If you add widgets to Side Home or the cover screen, Android first asks whether Foldate may show them. From then on Android
hands Foldate what those widgets show, such as today's appointments, whenever they change and are on screen. Foldate draws
it and keeps it in memory only while it's shown. It never saves, reads through or sends it. Which widgets you chose, their
size and order are stored on the phone and left out of Android's backup. Remove a widget in Foldate and it gets nothing
more from it.

## Counting folds

While Fold animation is on, Foldate counts how often you open the phone, by the hour, and how long each screen is on, by the
day. That's what its **Two screens** and **Folds** widgets show, and nothing else uses it. It doesn't note which apps you use.
The numbers stay in Foldate's own storage for up to 400 days, are never sent anywhere and are left out of Android's backup.
**Start counting again**, in either widget's settings, clears them.

## Reporting a problem

**About > Report a problem** puts together a text about your phone's model, its Android version and screens, Foldate's
settings and permissions, your latest folds and unfolds, and why Foldate last closed. It leaves out your messages,
countdown, cities, pictures, and the names of your apps and widgets. You see all of it first, and it goes nowhere unless
you copy or share it.

If Foldate crashes, it keeps a short note of where in its code that happened, in its own storage, so that report can
include it. Only the latest one is kept, and it's never sent by itself.

## Sensors and the camera

While you fold the phone, Foldate reads its motion sensors (gyroscope and magnetometer) to tell how far your hand has
really moved it. They're off the rest of the time, need no permission, and what they read isn't kept. While the always-on
cover screen is on, Foldate asks Android whether any app is using a camera, so it can step aside. It only learns that a
camera is in use; it can't see what the camera sees. If you turn on **Next alarm** there, it asks Android for the time of
your next alarm, to show it, and doesn't keep it.

## Data on your phone

Settings, your Side Home layouts, your app pairs and the apps you've opened from Side Home (for its dock) are stored in
Foldate's own storage. Foldate never sends them anywhere. Android's own backup (to your Google account, or to a new
phone when you move over) includes these, the apps you've opened from Side Home among them, as it does for other
apps' settings, if you have backup turned on. **Split > Apps > Forget opened apps** clears that list. Uninstalling
Foldate deletes everything from the phone.
