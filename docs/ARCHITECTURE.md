# Architecture

Plain Android views, no Compose, no libraries. All code is in `app/src/main/kotlin/io/github/cs1o/senpu`.

| Folder | Content |
| --- | --- |
| `data` | Layout, grid, apps, icons, T9 search, settings, backup, geometry of the fan |
| `ui` | Home screen, pages, transition effects, drag and drop, edit mode, colors, swirl |
| `overlay` | App list, folders, search, T9, fan menu, control panel, icon menu |
| `screen` | Settings, favorites, wallpaper, icon picker |
| `service` | Screen lock, icon counters, moving in |

`Launcher.kt` is the home screen activity and connects the parts. `Core.kt` holds the state that lives as long as the process.

## Fan menu

`data/Fan.kt` is pure geometry without Android classes. `overlay/FanOverlay.kt` draws and handles touches: across means turning, towards the corner means closing. `ui/Home.kt` decides in `begin` and `decide` whether a swipe opens the fan, scrolls pages or opens the app list. `Launcher.fanBase` is the height at which the fan starts. It is the larger of navigation bar and gesture strip.

## Folder suggestions

`data/Topics.kt` assigns apps to topics without internet access. If an app is missing or in the wrong place, add its name to `brands` or its package name to `packages`. Words from app names are recognized in German and English.

## Moving in

`service/ImportService.kt` is an accessibility service that pages through the old home screen once, reads names and positions of the icons and then switches itself off. `data/HomeCopy.kt` turns that into a layout. If another home screen calls folders differently, add the word to `FOLDER_WORDS`. The button for all apps belongs in `DRAWER_WORDS`.

## Languages

Texts are in `res/values-*/strings.xml`. A new language also needs an entry in `Languages.kt` and `res/xml/locales.xml`.

## Test run

Start an emulator, choose the configuration `Testlauf` and press Run. The test operates the app by itself: effects, folders, dragging, widgets, fan menu, settings, backup, moving in, and at the end 4000 random inputs. It takes about seven minutes.

It only runs in an emulator. If a real phone is connected it stops before installing, because the test removes the app and its layout at the end.

Log and screenshots are in `app/build/outputs/connected_android_test_additional_output`.
