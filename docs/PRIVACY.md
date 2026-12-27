# Pin privacy policy

Pin is a personal planner for Windows and Android. You can use it offline without a Pin account. Pin has no developer-operated backend for planner data and does not send usage analytics to its maintainers.

## Files and sharing

- On Windows, Pin reads and writes the planner file you select. Tasks, habits, notes, contacts (including optional gender), and attachments can contain personal information. A shared folder or sync client can make these files available to other people or devices. Check access permissions before choosing a location.
- Pin Portable for Windows stores settings, local planner copies and attachment previews in `data` next to `Pin.exe`. The shared archive password is protected by the current Windows account. Enter it again after changing computers. The local copies and previews are unencrypted, even if the shared archive has a password. Secure the drive and backups accordingly.
- On Android, the app keeps a local database. The [F-Droid build](FDROID.md) operates without internet permission. A document provider you choose may transfer Pin.zip independently. In the GitHub build, optional Google Drive access uses Google's authorization flow and the `drive.file` scope. If enabled, sync transfers planner content to your Google account. See [Drive setup](DRIVE.md) and [Google's privacy policy](https://policies.google.com/privacy).
- On Windows, a service such as Google Drive for desktop may sync the chosen folder independently of Pin. The provider's privacy policy applies. Exporting, printing or sharing data sends it to the destination you choose.
- Reminders can display planner content on your device. Review your system notification settings if other people can see the screen.

## Notes and revisions

Archived notes and notes in Trash stay in your planner file until you change their status. The file also holds earlier versions of note text, titles and tags for recovery. Anyone with access to the planner contents can read these versions. Consider this before sharing an archive or a Markdown export.

Android voice input opens the speech recognizer on your device. Pin requests offline recognition. Your speech provider determines whether it uses a network connection.

## Update traffic

The F-Droid build has no built-in updater. The GitHub builds of Pin check [GitHub Releases](https://github.com/Sonnik73/Pin/releases) automatically and may download updates from GitHub and its delivery network. Requests disclose the network address and HTTP request metadata, including a Pin user agent and, on Windows, the app version. Update requests do not include planner records. See the [GitHub privacy statement](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement).

Pin Portable opens the ZIP download in your browser when requested. The installed Windows edition can share an installer through the folder holding the planner file and install updates when Pin is idle. Offline planning works without access to GitHub. Downloading updates requires connectivity or access to a shared installer.

## Feedback

Feedback is optional. Pin opens a draft in your email app or browser. Technical details are off by default. You can preview the app version, operating system, palette, display mode, style and scale before including them. Pin does not attach planner records, logs or files. Opening a prefilled GitHub issue sends the draft to GitHub in the URL, which may remain in browser history. Published issues are public. Avoid private information. Text you copy may be saved or synced by your system clipboard.

## Retention and contact

For feedback or private support requests, contact [pin.support.app@gmail.com](mailto:pin.support.app@gmail.com).

Uninstalling the app does not erase exported files, shared copies or backups. Delete copies you control and manage cloud retention with your provider. Avoid posting private tasks, credentials, planner archives or unredacted logs in [public issues](https://github.com/Sonnik73/Pin/issues).

### Optional courtyard in Garnizon

On Android you can enable courtyard sharing in Pin settings. Only the locally installed Garnizon app signed with the same key can request each person's name, identifier and counts of open and completed assignments, including people without tasks.

The separate **Families in Krepost** switch lets Garnizon see a spouse’s identifier when both people list each other as spouses. Both switches are off by default. Turning off family sharing hides the links between spouses. Turning off the courtyard revokes access and resets family sharing. Pin excludes task text, phone numbers, profile links and notes from these requests.
