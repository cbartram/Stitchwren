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
The middle of the window now shows the design on the hoop, and you can move around in it. This takes about ten minutes.

1. **Open** a `.pes` or `.dst` file with **File, Open…**, or drop it on the window. Is the whole hoop in view, with the
   design in it and a small cross in the middle?
2. **Pinch** with two fingers on the trackpad. Does it follow your fingers, and does the spot under them stay put? Does
   it ever jump or zoom the wrong way? While you pinch, the threads may look a little blurry. They should get sharp
   when you stop.
3. **Slide** with two fingers to move around. Does it feel smooth?
4. Click a thread in the strip at the bottom. The other colors fade, and the one you picked shows completely, also
   where later ones cover it. Press the arrow keys to step through them. Does the picture ever flash?
5. In the **View** menu, try **Zoom in**, **Zoom out**, **Whole hoop** and **Real size**.
6. **Check real size with a ruler.** Choose **View, Real size** and hold a ruler to the screen. The square around the
   hoop should be 100 mm wide and 100 mm tall. Write down what you measure. If you have a second screen, move the window
   there, choose **Real size** again and measure again.
7. Click the picture and press the arrow keys. Does it move?
8. Switch the Mac between light and dark in System Settings, Appearance. Does the app follow?

### Measure how fast it draws
Quit the app, then run this in the Terminal. The window moves by itself for about half a minute. Don't touch anything
until it closes, then send Christian all the lines it printed.

```bash
/Applications/Stitchwren.app/Contents/MacOS/Stitchwren --measure
```

To compare the two graphics systems of a Mac, run it once with each of these in front, and send both results:

```bash
JAVA_TOOL_OPTIONS="-Dprism.verbose=true -Dprism.order=mtl" /Applications/Stitchwren.app/Contents/MacOS/Stitchwren --measure
JAVA_TOOL_OPTIONS="-Dprism.verbose=true -Dprism.order=es2" /Applications/Stitchwren.app/Contents/MacOS/Stitchwren --measure
```

The line that starts with "Prism pipeline name" shows which one is in use.
