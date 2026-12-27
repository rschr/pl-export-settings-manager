## <img src="src/main/resources/dev/rsems/plexportsettingsmanager/icon-128.png" alt="" width="40" align="top" /> PL Export Settings Manager

A graphical application to **manage DxO PhotoLab's export settings**: reorder and rename them, and compare and copy them between 
PhotoLab versions and installations.

**Downloads** (.deb for Debian, Ubuntu and Linux Mint, .msi for Windows): https://github.com/rschr/pl-export-settings-manager/releases

<img src="doc/screenshot-main.png" alt="The export settings of a PhotoLab installation" width="420" />

Comparing two installations, one under Wine and one under Windows:

<img src="doc/screenshot-compare.png" alt="Two lists of export settings side by side, with arrows to copy settings" width="640" />

Before anything is copied, you see what is going to change:

<img src="doc/screenshot-copy-all.png" alt="Dialog listing the settings that will be overwritten and added" width="640" />

Open a user config file from the list of available ones. You’ll then see the settings listed in their current order. You can reorder 
any entry by clicking on it and using the up/down buttons. If you want, you can also edit the names of the individual settings. When 
you’re done, click Save, and the changes will be saved in PhotoLab. Just in case, the original config is kept as a backup with a 
timestamp and can be restored as needed, either using the application itself or manually.

A view of every named setting's full parameters-and-values list as in DxO's config file can also be opened. While comparing, it shows 
both sides next to each other, with the differences in bold.

The app works with the export settings of PhotoLab 3 to 10.

With **Compare/Import**, a second list of export settings appears next to the open one: from another PhotoLab version, or from another 
installation, for example one under Wine and one under Windows. You can copy single settings or all of them in either direction, and 
optionally make one side identical to the other. PhotoLab keeps settings from earlier versions on the system. This should come in handy 
when, like I've been experiencing it, a new PhotoLab version does not import the last version's settings.

Settings are recognized by their internal Id even if you renamed them on one side. PhotoLab has changed the format of its export settings 
several times. Settings are converted to the newer format when you copy them, following what PhotoLab itself does on an update. Copying 
them to an older format is not possible.

With an **exchange folder**, PhotoLab installations that can't access each other can still exchange their export settings, for example 
Windows and Linux on the same computer, or two computers. Choose a folder that both can access, such as one on a shared partition, a 
network share or a synchronized folder, with "Exchange Folder…" in the app on each system. Whenever the export settings have changed, the 
app saves the `user.config` and your own presets there, also if you changed them in PhotoLab: it checks that when it starts, when you open 
a config and after saving. On the other system, these settings then appear in the list of **Compare/Import**, and you can copy settings from 
them into the PhotoLab installed there. For each PhotoLab version, the last 10 states are kept. Presets are only saved so far, the app 
can't compare them yet.

UI languages implemented so far are English and German.

The app finds all PhotoLab versions on the system. On Linux, that means **PhotoLab running under Wine** in `~/.wine`, any 
other `~/.wine…` prefix, `$WINEPREFIX` and the usual places of Bottles, Lutris, PlayOnLinux and CrossOver, and PhotoLab on **mounted 
Windows partitions**. If there is more than one installation, you can choose which one to open or import from. (To get PhotoLab running under 
Wine, see [DxO-PhotoLab-Wine](https://github.com/rschr/DxO-PhotoLab-Wine).)

The application is written – with massive help of Claude Code – in Java with JavaFx. `./mvnw package` on Linux builds a .deb package for 
Debian, Ubuntu and Linux Mint, which needs Java 25 or later. The Windows installers (.msi and .exe) are built on Windows with 
`mvnw.cmd -Ppackage-windows package` and include Java. Apple macOS packaging is easy to add, but since I have no Apple myself I didn't do 
that yet.

Disclaimer: this is beta software, no warranties that it doesn't break things.

In tests with PhotoLab 9.5, PhotoLab 10.4 under Wine, and user configs dating back to PhotoLab 3, it did what it's supposed 
to do though.

This project is not affiliated with DxO Labs. DxO and PhotoLab are trademarks of their owner.
