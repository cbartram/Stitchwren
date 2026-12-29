# Installing Stitchwren on a Mac

For a Mac with Apple silicon (M1 or later). The app isn't signed with an Apple developer account yet, so the Mac asks
you to confirm that you trust it. You do this once for each version.

Only do this with a file that comes from Christian or from this project's own GitHub page.

## Download
Go to the [releases page](https://github.com/cbartram/Stitchwren/releases). Under the newest version, open **Assets**
and click the file that ends in `.dmg`, such as `Stitchwren-0.3.0.dmg`. You don't need a GitHub account.

The Mac shows a different version number for the installed app, with a first number that is one higher: 0.3.0 appears
as 1.3.0.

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

## Finding your sewing machine
From version 0.3.0 on, the app can find your machine: choose **File**, then **Find my machine…**, and click
**Search**. Then pick your machine in the list and click **Use this machine**.
Stitchwren only looks when you click, and only in your own network.

From macOS 15 on, the Mac asks the first time whether Stitchwren may find devices on your local network. Click
**Allow**, then search again if nothing was found. If you said no, open the Apple menu, then **System Settings**, **Privacy & Security**, **Local Network**, and switch
Stitchwren on. The Mac may ask again after you install a new version.

## Sending a design to the machine
Sending from the app worked with one SE700: the machine was found, and the design arrived, opened in the right size and
was sewn without a mistake. You need version 0.3.0 or newer.

1. Switch the machine on and connect it to your home network, in its settings for the wireless LAN.
2. Open a design and choose **Save or send…**.
3. Click your machine in the list. When there is none, click **Find my machine…** there, search, pick it and
   click **Use this machine**.
4. Click **Send**. Stitchwren first asks the machine who it is and how much room it has. Until the design leaves, **Stop**
   ends it and nothing is sent. After that it can't be stopped, and the answer can take up to two minutes.
5. **Sent** means that the machine accepted the design. It can't be read back and compared, and it isn't saved on your
   Mac. **Send** is then off for this design, so that it doesn't arrive twice. To send it once more, click
   **Let me send it again**, then **Send**.

The design has another name on the machine. Look among the designs that came over the wireless network. Other projects
report that the name may look like `32770.PES`, and that the design may be gone after the machine was switched off.

When the window says that **nobody knows whether it arrived**, look on the machine first. Sending that design again is
off until you click **Let me send it again**.

## Keeping your work in a project
A project keeps a design with its changed threads and fixes, so that you can go on with it later and still change
everything. Choose **File**, then **Save project** (Command S). The file ends in `.stitchwren`. **Open recent** in the
same menu lists the last ones, and the library shows projects with the word **Project** on their picture.

**The machine can't read a project**, neither from a USB drive nor over the network. To sew a design, use
**Save or send…**. Keep your projects on your Mac and not on the drive for the machine.

While a design belongs to a project, only **Save project** keeps your changes. A file for the machine holds the
stitches, and doesn't change the project.

## What to try
This list is for version 0.3.0 and newer. The older test build on the releases page can't do all of this. It takes
about twenty minutes. Use a USB drive with nothing on it that you would miss.

**The library**
1. Click **Add folder…** and choose a folder with designs, such as your downloads. Do the pictures show up, and can you
   tell the designs apart? Type part of a name in **Search by name**.
2. Double click a picture. Then drop another file from the Finder on the window.

**The hoop**

3. Is the whole hoop in view, with the design in it? **Pinch** with two fingers and **slide** with two fingers. Does it
   follow you smoothly, and get sharp when you stop?
4. Click a part on the timeline at the bottom. The other parts fade. Press the arrow keys to step through them.
5. In the **View** menu, try **Zoom in**, **Zoom out**, **Whole hoop** and **Real size**. With **Real size**, hold a
   ruler to the screen: the square around the hoop should be 100 mm wide and 100 mm tall.

**Checks and fixes**

6. Read what **Checks** says on the right. When there is a button for a fix, click it, read what will change, apply it,
   and then take it back with **Undo**.

**Threads**

7. Pick a part and click **Change thread…**. Type a color name, choose a thread and click **Change**.
8. Try **Preview match…**, then **Reset threads**.
9. Change a thread again, then open another design. The app should ask before your change is lost.

**Saving**

10. Plug in the USB drive and click **Save or send…**. Is the drive listed? Save, then click the button that ejects it.
11. Pull the drive out, plug it into the machine, and look for the design there. Sew it on scrap fabric first.

**Sending, when the machine is in your network**

12. Send a small design as above. What does the window say, and where on the machine is the design?

**Printing a template**

13. This needs a version after 0.3.0. Open a design and choose **Print a template…** in the File menu, or press
    Command P. Does the preview look right?
14. Click **Print…**. Does the print dialog of the Mac open, and in front? **Nothing may print before you confirm
    there.**
15. Click **Cancel** in that dialog. Nothing may print. The window should say "Nothing was printed.", the Mac should
    not beep, and you should be able to click **Print…** again right away.
16. Click **Print…** and print. If the dialog offers a scale, keep 100%, and leave "Scale to fit" off.
17. Measure the page with a real ruler: the line marked 50 mm, the line marked 2 inches (50.8 mm), and the sides of the
    dashed square, which are 100 mm. Write down all three numbers, even when they are right.
18. Is all the text there and readable, with the right letters? Is anything cut off at an edge?
19. Switch the Mac to the dark appearance and print once more. The text must still be black.

**Looks**

20. Make the window small. Switch the Mac between light and dark in System Settings, Appearance. Can you still read and
    reach everything?

### When something is wrong
Write down what you clicked, what you expected and what happened instead, with the exact words of any message. Add the
name of the design, and take a picture of the window (Shift, Command and 4, then the space bar, then click the window).
Note the version of the app and of macOS. Send the file of the design too, if you are allowed to share it.

## For developers: measure how fast it draws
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
