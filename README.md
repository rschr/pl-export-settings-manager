## PL Export Settings Manager

A graphical application to **manage DxO PhotoLab's export settings**: reorder and rename them, and compare and copy them between 
PhotoLab versions and installations.

Latest beta release (Windows .msi): https://github.com/rschr/pl-export-settings-manager/releases/tag/0.4.0  

<img src="https://github.com/user-attachments/assets/411c2c7f-2ce5-43b6-8999-b62bdeb8a3e5" alt="img1" width="200" />

<img src="https://github.com/user-attachments/assets/ce1b0cfb-6cac-4846-aee4-392c6f93334e" alt="img1" width="200" />

<img src="https://github.com/user-attachments/assets/3eb9eb05-039b-433d-88e2-00b7db74ecfa" alt="img1" width="200" />

<img src="https://github.com/user-attachments/assets/7d5243ce-b565-404e-865a-97ce594b7de9" alt="img1" width="227" />

<img src="https://github.com/user-attachments/assets/0d2cbce8-1a0c-41e5-8e84-764109eca3fd" alt="img1" width="227" />



Opens a user config file from the list of available ones. You’ll then see the settings listed in their current order. You can reorder 
any entry by clicking on it and using the up/down buttons. If you want, you can also edit the names of the individual settings. When 
you’re done, click Save, and the changes will be saved in PhotoLab. Just in case, the original config is kept as a backup with a 
timestamp and can be restored as needed, either using the application itself or manually.

A view of every named setting's full parameters-and-values list as in DxO's config file can also be opened.

The app works with the export settings of PhotoLab 3 to 10.

With **Compare/Import**, a second list of export settings appears next to the open one: from another PhotoLab version, or from another 
installation, for example one under Wine and one under Windows. You can copy single settings or all of them in either direction, and 
optionally make one side identical to the other. PhotoLab keeps settings from earlier versions on the system. This should come in handy 
when, like I've been experiencing it, a new PhotoLab version does not import the last version's settings.

Settings are recognized by their internal Id even if you renamed them on one side. PhotoLab has changed the format of its export settings 
several times. Settings are converted to the newer format when you copy them, following what PhotoLab itself does on an update. Copying 
them to an older format is not possible.

UI languages implemented so far are English and German.

The app finds all PhotoLab versions on the system. On Linux, that means **PhotoLab running under Wine** in `~/.wine`, any 
other `~/.wine…` prefix, `$WINEPREFIX` and the usual places of Bottles, Lutris, PlayOnLinux and CrossOver, and PhotoLab on **mounted 
Windows partitions**. If there is more than one installation, you can choose which one to open or import from. (To get PhotoLab running under 
Wine, see [DxO-PhotoLab-Wine](https://github.com/rschr/DxO-PhotoLab-Wine).)

The application is written – with massive help of Claude Code – in Java with JavaFx. `mvn package` on Linux builds a .deb package for 
Debian, Ubuntu and Linux Mint, which needs Java 25 or later. The Windows installers (.msi and .exe) are built on Windows with 
`mvn -Ppackage-windows package` and include Java. Apple macOS packaging is easy to add, but since I have no Apple myself I didn't do 
that yet.

Disclaimer: this is beta software, no warranties that it doesn't break things.

In first tests with PhotoLab 9.5 and user configs dating back to PhotoLab 3 though it did what it's supposed to do.
