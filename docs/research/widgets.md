# Foldate's own widgets: research and plan

**Status:** December 25, 2026. Step 1 is built: ten widgets, the looks, the picker and the editor, in Side Home and on the cover screen. Checked on the emulator, not yet on a phone. Home screen widgets are next.

## The idea

Twenty widgets drawn as one set, for the cover screen, Side Home, the home screens, the lock screen and, later, the Galaxy Flip's cover screen. One look applies to all of them, and any one can differ.

## Rules

1. **One thing, set large.** One number or picture, two short lines at most. No text under 11 dp.
2. **One look for everything.** Material, lettering, color and size are set once. A widget can override them.
3. **One accent, used once,** and never color alone.
4. **Bigger means more,** never the same thing blown up. Any size from 1 x 1 to 4 x 4 (photos up to 4 x 6): a design that can't fill a size gives way to one that can.
5. **It knows it's on a foldable.** Less on the cover, more inside. (The light on glass was to follow the hinge. Left out: see "What building it changed".)
6. **Still until something changes:** the hinge, the minute or new numbers.

## The set

| Family | Widgets |
|---|---|
| Fold | Two screens (time on each), Folds, Hinge, Pairs |
| Time | Clock, World clock, Calendar, Countdown, Year, Sun, Moon |
| Phone | Battery, Controls, Storage |
| Weather | Weather (now, hours, days) |
| Yours | Photo, Note, List, Habits, Focus |

**Looks to start with:** Quiet, Foldate, Dots, Paper, Bedside, Soft, Console. **Materials:** glass, dark, light, color, clear.
**Lettering:** the phone's own plus six open fonts, cut down to the characters needed. Check each font's license file before adding it.

## How it's built

- One painter draws every widget on a `Canvas` from its size, look, data and the moment, as `ClockPainter` does now.
- **Cover screen and Side Home:** drawn live, in the grid that's already there.
- **Home and lock screens:** the same painter makes a picture for a normal app widget, with tap areas over it and a spoken description. Other launchers can't be counted on to load our fonts, which is why it's a picture. Drawn again on the minute only while the screen is on, by the service that's already running. If the service is off, clocks fall back to Android's own `TextClock`.
- Home screen widgets can't blur what's behind them: glass is see-through there, not frosted.
- `RemoteViews.DrawInstructions` (API 35) could make home screen widgets move. Its Jetpack library is still alpha (1.0.0-alpha25, December 2026), so not yet.
- **Galaxy Flip:** the `com.samsung.android.appwidget.provider` entry with `display="sub_screen"` and `widgetCategory="keyguard"`. Samsung's guide is from the Flip5 days and unproven on later phones. Needs a tester.

## What building it changed

- **Hinge:** Samsung phones tell apps only 0, 90 and 180 degrees, and late. The widget shows the angle where the phone gives it (Pixel Fold does) and "Closed", "Part open" or "Flat" where it doesn't. For the same reason glass doesn't follow the hinge.
- **Lettering:** Phone, Round, Serif, Tall and Mono are fonts the phone has. Dots is a 5 x 7 dot matrix drawn by Foldate. The open fonts are still to be decided: they'd be downloaded and shipped with the app.
- **Families:** Phone and Yours became one, Yours, while there's only Battery and Photo.
- **Pairs from inside a half:** some apps, such as Google Calendar, start themselves again with the same flags. Told to open "beside", they end up in the wrong half. So `SideHop` goes to the other half first and opens the app plainly from there. An app that restarts itself and is already open in the wrong half can still stay there.
- **Pairs aren't offered on the cover screen:** nothing can be tapped there.

## Data and permissions

- No new permission for any of the twenty. Calendar events would need `READ_CALENDAR`, so they're a later opt-in.
- **Two screens and Folds** come from what `MotionService` already senses. They count only while Fold animation is on, stay on the phone, and have no past before the update.
- **Weather:** Open-Meteo, no key. Free for apps without ads or subscriptions, under 10,000 calls a day, limited by IP address and app. Needs a "Weather data by Open-Meteo.com" link beside it. City search is GeoNames data. It keeps web server logs, which can hold coordinates, for 90 days: say so in PRIVACY.md. Off until someone adds the widget and types a city.
- **No music widget.** It needs a notification listener, one of the four permissions Play Protect's fraud protection blocks sideloaded apps for. A music app's own widget works instead.

## What the research found

- SamMobile (September 2026): Samsung's foldables still don't show screen time for each display. The writer ranks a fold counter lower.
- BGR (December 2026): a fold counter for the iPhone Duo. A small one exists on Android too (FoldMeter), so counting folds isn't new by itself.
- Android Authority's poll, nearly 3,200 votes: weather first with 46%. Its readers chose to answer, so it isn't a fair sample.
- BGR's list from Reddit picks: calendar, clock, notes, music, to-do, weather, photo, streaks. KWGT: "quite complicated".
- KWGT's forum: clocks that stop when the phone puts the app to sleep.
- SammyGuru (November 2026): Flip owners unhappy with One UI 9's cover screen, including few choices for widgets.
- Google's Create My Widget makes one-off widgets from a sentence, on recent phones.
- Apple's guidelines: one idea, 16 pt margins, 11 pt smallest text, a "last updated" time when data can be old.
- Google's quality tiers: fill the grid, use the phone's corner radius, light and dark, show more when bigger, an honest preview in the picker.

Not found: any survey of which widgets foldable owners use. Reddit couldn't be read.

## Order

1. The painter and looks, with Two screens, Folds, Hinge, Pairs, Clock, Calendar, Countdown, Year, Battery and Photo, on the cover screen and in Side Home, and a picker that shows ours first.
2. The same ten as home screen widgets, with battery use measured.
3. Weather, World clock, Sun, Moon, Note, List, Habits, Focus, Controls, Storage, and the Flip's cover screen.
