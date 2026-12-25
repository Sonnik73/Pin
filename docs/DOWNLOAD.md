# Download Pin by Sonnik73

Pin is an open-source planner for tasks, habits, reminders and calendars. It works offline and lets you share your planner across Windows and Android using a file you control.

**[Download the latest stable release](https://github.com/Sonnik73/Pin/releases/latest)** · [All versions](https://github.com/Sonnik73/Pin/releases)

| Platform | Asset | Installation |
| --- | --- | --- |
| Windows 10 or 11, x64 | `Pin-X.Y.msi` | Installs for the current user, bundles Java and creates desktop and Start menu shortcuts. |
| Windows Portable, x64 | `Pin-X.Y-Portable.zip` | Extract the whole archive into a writable folder, then run `Pin-Portable/Pin.exe`. Java is included. |
| Android 8 or later | `Pin-X.Y.apk` | Open with the Android package installer. |

The installed Windows edition can start Pin at sign-in if you enable that option. Pin checks for new versions. Its updater can download installers, share them through your planner folder and update Pin while it is idle.

## Moving and updating Pin Portable

1. Extract the archive into a separate folder outside any MSI installation. Keep `Pin.exe`, `app` and `runtime` together. The first launch creates `data` next to `Pin.exe`.
2. Save your planner as `data/Pin.zip` to keep it with the app. You can also select an existing planner elsewhere. External files retain their original paths and must be available separately.
3. Before moving the folder or disconnecting a drive, wait for saves to finish and choose **Quit** in the system tray. Back up the entire `data` folder. Copy the full `Pin-Portable` folder to move Pin.
4. To update, extract the new Portable ZIP into a fresh folder. With Pin closed, copy your old `data` folder into it before first launch. Reopen Pin and verify your tasks before removing your old copy. The portable updater checks GitHub and offers the ZIP in your browser. Startup registration and automatic MSI installation are disabled.
5. On another computer, enter the shared archive password again. Protect the whole drive if necessary. Local working copies and extracted attachments in `data` are unencrypted. Keep your backup when removing the portable folder.

## Code signing policy

[Read the Code signing policy](CODE_SIGNING.md) for verification instructions and signing roles. Pin has applied to SignPath Foundation for Windows code signing. The v1.22 MSI is unsigned. Windows may show a SmartScreen warning. Check the source and file digest before installation.

## Uninstall

Back up any planner data you need first. On Windows, quit Pin from the tray, open **Settings → Apps**, select **Pin** and choose **Uninstall**. On Android, open **Settings → Apps → Pin → Uninstall**. Files in shared folders and cloud storage must be managed separately.

[Privacy policy](PRIVACY.md) · [Source and documentation](../README.md)
