# Installing Stitchwren on a Mac

For a Mac with Apple silicon (M1 or later). The app isn't signed with an Apple developer account yet, so the Mac asks
you to confirm that you trust it. You do this once for each version.

Only do this with a file that comes from Christian or from this project's own GitHub page.

## Download
Go to the [releases page](https://github.com/cbartram/Stitchwren/releases). Under the newest version, open **Assets**
and click the file that ends in `.dmg`, such as `Stitchwren-0.2.0.dmg`. You don't need a GitHub account.

The Mac shows a different version number for the installed app, with a first number that is one higher: 0.2.0 appears
as 1.2.0.

## Install
1. Open the downloaded `.dmg` file. A window opens with the Stitchwren app.
2. Drag **Stitchwren** into the **Applications** folder.
3. Close the window and eject the Stitchwren disk in the Finder.

## Open it for the first time
1. Double click Stitchwren in the Applications folder. The Mac says that it can't check the app. Click **Done**, not
   "Move to Trash".
2. Open the Apple menu, then **System Settings**, then **Privacy & Security**.
3. Scroll down to **Security**. There is a line about Stitchwren with the button **Open Anyway**. Click it. The button
   is there for about an hour after step 1.
4. Enter your Mac password, then click **Open Anyway** again.

From now on it opens with a double click. Apple describes the same steps in the
[Mac User Guide](https://support.apple.com/guide/mac-help/open-a-mac-app-from-an-unidentified-developer-mh40616/mac).

## If it says the app is damaged
Then the Mac didn't accept the app's signature. Tell Christian, who can check it in the Terminal:

```bash
codesign --verify --deep --strict --verbose=2 /Applications/Stitchwren.app
xattr -dr com.apple.quarantine /Applications/Stitchwren.app
```

The second command removes the mark that the browser put on the download. Use it only if you know where the file came
from.

## What to try in this version
This drawing test takes about ten minutes. The app opens its new window, so start the test in the Terminal:

```bash
/Applications/Stitchwren.app/Contents/MacOS/Stitchwren --drawlab
```

1. **Look.** Is there a window with colorful flowers inside a square? Is the menu at the top of the screen, like in
   other Mac apps?
2. **Pinch** with two fingers on the trackpad to zoom in and out. Does it follow your fingers? Does it ever jump or zoom
   the wrong way? While you pinch, the flowers may look a little blurry, and they should get sharp when you stop.
3. **Slide** with two fingers to move around. Does it feel smooth?
4. Switch between the ways of drawing with **View**, then **A** or **B**, and repeat steps 2 and 3. Which one feels
   better?
5. **File, Open...** and choose one of the `.pes` files. Does the normal Mac file window appear?
6. Switch the Mac between light and dark in System Settings, Appearance. Does the app follow?
7. **File, Measure all.** The picture moves by itself for about half a minute. Don't touch anything until it stops.
8. **File, Copy results and log**, then paste it into a message to Christian.

The log is also in your home folder as `stitchwren-drawlab.log`.

## For Christian: comparing the two graphics systems
JavaFX can draw through OpenGL or Metal on a Mac. To compare them, run each of these in the Terminal and use **Measure
all**. The log keeps the results of both, so copy it once at the end:

```bash
JAVA_TOOL_OPTIONS="-Dprism.verbose=true -Dprism.order=mtl" /Applications/Stitchwren.app/Contents/MacOS/Stitchwren --drawlab
JAVA_TOOL_OPTIONS="-Dprism.verbose=true -Dprism.order=es2" /Applications/Stitchwren.app/Contents/MacOS/Stitchwren --drawlab
```

The line that starts with "Prism pipeline name" shows which one is in use.
