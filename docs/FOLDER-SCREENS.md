# The folder screens before the mirrored folder (decisions 379, 380)

Step 0 of the plan in docs/FILES.md ("A folder on the phone, mirrored with the PC"): every control and every piece of
information of the screens the work changes, read from the code on 2026-12-22 (branch feature/mirrored-folders, from
main e33f647), so that each keeps its place (the owner's rule, 15 December 2026). At the end of the work a second reader
checks the new screens against this list; anything dropped needs the owner's word.

Line form: control or information · file:line · when shown. Phone files in android/app/src/main/java/org/mininotes/android,
PC files in windows/src/main/java/org/mininotes/android.

## Phone

### 1. A folder's tile (HomeScreen.icon / faced)

- Face on top, name under it · HomeScreen.java:1478-1490 · always
- Face: its picture, else its icon on its washed colour, else the mini-grid of 0 to 4 places (a.countIn) · IconFace.java:74-92 · in that order
- Name, two lines at most, "…" · HomeScreen.java:1487-1490 · always
- Sync mark top right on a paper disc; tap: aboutSharing (whatWaits when WAITING); hold: aboutSharing · HomeScreen.java:1529-1534, MainActivity.java:7468-7494 · scope()!=null
- Star top left · HomeScreen.java:1535-1539 · a favourite, on Home or in a card
- Timer bottom left · HomeScreen.java:1542-1546 · temporary
- "new" pill top middle · HomeScreen.java:1549-1561 · fresh or updated
- No count, size, on-disk or linked mark on a phone folder tile before the mirrored folder · HomeScreen.java:1523-1591 (the on-disk mark is there now: see Added by the mirrored folder)
- Screen reader: "Open the folder {0}", ", a favourite", ", temporary", ", new" · HomeScreen.java:1795-1801 · always
- Tap: opens the card / goes in / opens where it lives (Favourites); a waiting share goes to arrival · HomeScreen.java:1817-1822, 1505
- Hold: its menu; hold and move carries it · HomeScreen.java:1506
- Archive or bin: tap or hold opens awaySheet; in the bin hold and move carries it out · HomeScreen.java:1492-1501

### 2. A folder's long-press menu (MainActivity.menuFor, 5030 to 5231)

- Text-size ladder · MainActivity.java:5246 / 6026-6028 · always
- Colour palette; Colour strength slider · MainActivity.java:5247-5248 / 6060, 6107-6123 · scope()!=null
- "Undo {what}" and a line · MainActivity.java:5254 · something to undo
- "Order by" · MainActivity.java:5256 · room menu, a folder or Temp
- Heading "This folder" · MainActivity.java:5259-5262 · a folder
- "Icon…"; "Remove the picture" · IconPicker.java:62-69 · the notebook has it; wears a picture
- "Remove from Recent" · MainActivity.java:5271-5272 · Recent open
- "New note", "New folder", "From another device…" · MainActivity.java:5276-5283 · room menu or ⋮ of a folder card
- "Add a file…" · MainActivity.java:5320 · COLLECTION
- "Add photos…" · MainActivity.java:5324 · album
- Switch "Show as an album" · MainActivity.java:5325 · COLLECTION
- "Move to…" · MainActivity.java:5329 · always
- "Add to favourites" / "Remove from favourites" · MainActivity.java:5339-5346 · always
- "Add to the dock" / "Remove from the dock" · MainActivity.java:5343-5349 · note or COLLECTION
- "Temporary…" · MainActivity.java:5350 · always
- "Archive", "Move to bin" · MainActivity.java:5371-5372 · always
- Heading "Sync and sharing" · MainActivity.java:5399-5400
- "Sync now" · MainActivity.java:5405-5408 · reaches somebody (mark not HERE)
- "Sync parameters…", "Share…" · MainActivity.java:5409-5410 · always
- ⋮ only: "From another device…", "People and devices…", "History…", "My profile…" · MainActivity.java:5414
- "Send to another app…" · MainActivity.java:5383-5386 · not a place
- ⋮ only: Send / Find / places · MainActivity.java:5388, 5799ff

### 3. A folder's card (Folder.java)

- Dimmed Home behind; tap closes ("Close {0}") · Folder.java:189-193
- Rounded card about 62% of Home, in the folder's colour; shrinks with the keyboard · Folder.java:225-235, 249-267
- Bar left "‹ {parent}" ("Back to {0}"); tap goes up; hold while carrying goes up · Folder.java:521-531 · depth > 1, else a spacer
- Bar: the folder's face, tap opens the icon picker · Folder.java:548-556 · a folder
- Bar: the name, bold, tap renames · Folder.java:532-533, 568-574 · a folder; a place shows its glyph and name, not renamable (535-546)
- Bar right: sync mark (Temp's for Temp) · Folder.java:561-562
- Bar right: "⋮" opens menuFor (section 2 with the app rows) · Folder.java:564
- No path line on a folder card (PathLine only on a note, MainActivity.java:2577, 3731)
- Name typed at once for a folder just made · HomeScreen.java:1940
- "Waiting for you" strip with Refuse and Accept · Folder.java:200-202, 429-480 · Shared with me
- Album: picture squares, "Notes and other files", the grid · Folder.java:207-212, 393-411 · album
- Grid of icons with empty cells · Folder.java:412
- Empty: "Nothing in it yet. Tap + to add a note or a folder." · Folder.java:492 (other places 485-491)
- Toast "“{0}” was put away" · Folder.java:349-357 · trail stale
- Hold on the empty room: roomFor(folder) · HomeScreen.java:1324-1328
- Files dragged in from another app kept here · Folder.java:217, HomeScreen.java:2152 · not a place
- Round "+" bottom right ("New") · Folder.java:220-221, HomeScreen.java:1011-1033 · not in a place that refuses new things
- "+" menu: "Note", "Folder", "Take a photo", "Record a note", "From this device…", "Paste", line, "From another device…" · HomeScreen.java:1022-1024
- "+" menu, album: "Add photos…", "Take a photo", line, "Note", "Folder", "Record a note", "From this device…", "Paste", line, "From another device…" · HomeScreen.java:1019-1021
- "This folder is read only here. Ask whoever shared it to let you write in it." · HomeScreen.java:1904, 1922
- "Could not make that folder. Nothing was changed." · HomeScreen.java:1944
- Opening counts for Recent · Folder.java:173-174

### 4. A file's long-press menu (HomeScreen.fileMenu, 1953-2014)

- Heading "Linked to a file on {device}" · HomeScreen.java:1963 · store.linkedOn(id) not empty
- Heading "New · {size}", then "From {name} · {when}", "Keep it here", "Move to…", "Move to bin", line · HomeScreen.java:1966-1971 · fresh
- "From {name} · {when}" and a line · HomeScreen.java:1974-1976 · a sender, not fresh
- "Open" (its app as second line), "Open with…" · HomeScreen.java:1980-1981
- "Rename…", "Replace with another file…" · HomeScreen.java:1984-1985 · mayChangeFile
- "Copy" · HomeScreen.java:1990
- "Choose several…" · HomeScreen.java:1994 · opened in Home, Temp or a folder
- Parlons! send; "Send with another app…"; "Save on my phone…" · HomeScreen.java:1995-1997
- "Stamp on Minima…" (On Minima / Waiting for Minima) · HomeScreen.java:1999-2000
- "Send to a device…", "Put in a note…", "Move to…", "Share…" · HomeScreen.java:2001-2005
- Favourites; "Temporary…" / "Temporary · {time left}" · HomeScreen.java:2007-2009
- Line, "Archive", "Move to bin" · HomeScreen.java:2010-2012 (no "Remove from Mininotes" on the phone)
- Tile: the picture, or the extension on a pale square · HomeScreen.java:1597-1621; sync mark once shared · MainActivity.java:7471; "uploading" pill · HomeScreen.java:1564-1574; stamp disc · 1577-1588; a fresh file's tap opens this menu · 1813

### 5. Sync and sharing box (aboutSharing, sharedWith, drawShare: MainActivity.java:5594, 10484, 10567)

- Title "{name} folder" / the file's name · MainActivity.java:10546-10551
- "‹ {page}" back · MainActivity.java:10614-10615 · from People and devices
- Mark and its words (Only on this phone; Paused · not receiving; Waiting to send; Uploading…; Sent · waiting…; not heard from for days; Up to date) · MainActivity.java:10619-10638
- Main button Share / Resume / Sync now · MainActivity.java:10650-10655
- Switch "Send its Integritas report too" · MainActivity.java:10658-10664 · a file with a report
- "From" · MainActivity.java:10668 · a file with a sender
- "Devices" and a row per device · MainActivity.java:10669-10675 · a file with standing rows
- "Who has access": owner, you, groups ("Remove {group}?"), people and roles, "Add someone" · MainActivity.java:10686-10729, 10774-10790 · shared
- "Syncing": "Sync automatically", "Delay", the cost note · MainActivity.java:10734-10744 · shared, not a file
- "Pause receiving" · MainActivity.java:10745-10749 · theirs, not a file
- "Unfollow" · MainActivity.java:10754-10755 · theirs with a place
- Settings › Sharing "What is shared with you arrives in" · MainActivity.java:889-891, 4131-4138; Shared with me's menu 5300

## PC

### 6. A folder's menu, kept on disk or synced (Desktop.thingMenu 2693-2755, DesktopOnDisk.rows 1066-1084)

- Colour submenu · Desktop.java:2698; "Icon…", "Remove the picture" · 2761-2762
- Sync and sharing: "Sync now", "Sync parameters…", "Share…" · Desktop.java:2700-2704
- "Undo …" · Desktop.java:2706; "Rename…" (F2) · 2707
- "Add a file…" · 2717; "Add photos…" · 2721 · album; tick "Show as an album" · 2722
- "Move to…" · 2726; favourites · 2728; dock · 2731-2732
- "Save on my device…" (box "Keep as a folder on disk", button "Keep here") · DesktopOnDisk.java:1071-1073, 1147-1157 · not kept
- "On this PC: {path}", disabled · DesktopOnDisk.java:1078 · kept, top of its tree
- "Show in Explorer" · DesktopOnDisk.java:1079 · kept, subfolders too
- "Find it…" · DesktopOnDisk.java:1080 · a note, lost
- "Keep it inside only" · DesktopOnDisk.java:1081 · kept, top of its tree
- "Remove from the app…" ("Removed from Mininotes. {0} stays where it is") · DesktopOnDisk.java:1083, 1090-1097 · kept, top
- None of the on-disk rows for a private thing or without onDisk
- "Temporary…", "Archive", "Move to bin" · Desktop.java:2744-2752
- Room menu: the above, "Order by ▸", "Create": "New note", "New folder" · Desktop.java:2908-2915
- Card ⋯ menu = thingMenu · DesktopFolder.java:468-475, 512-515
- Main ⋯ with a card open: colour, Icon, Sync and sharing, "New folder in “{0}”" · Desktop.java:3337-3340, 3385, 3392
- Card bar: "‹ {parent}" ("Back to {0} (Esc)") · DesktopFolder.java:452-460; mark · 462-464; ⋯ ("Menu") · 469-475; face ("Change its icon") · 500-504; name ("Click to rename (F2)") · 482-488
- Empty: "Nothing in it yet. Click + to add a note or a folder, or drop files here." · DesktopFolder.java:427
- "+" menu: "Note", "Folder", ("Add photos…", "Take a photo…"), "From this device…", line, "From another device…" · DesktopHome.java:946-959

### 7. A linked file's menu (decision 178; DesktopHome.fileMenu 985-1059)

- "From {name} · {when}" · DesktopHome.java:988-994 · a sender
- "Linked to {folder}\{name}", disabled, full path as tip · DesktopHome.java:997-1004 · linked on its own
- "Which version to keep…" · DesktopHome.java:1006 · ASK
- "Open" (program's name), "Open with…" · DesktopHome.java:1009-1010
- "Show in Explorer" · DesktopHome.java:1012 · linked
- Tick "Synced with the file on this PC" ("Not synced any more. {0} on this PC stays as it is" / "Synced again with {0} on this PC") · DesktopHome.java:1014-1017 · linked
- "Rename…", "Replace with another file…" · DesktopHome.java:1020-1022 · mayChangeFile
- "Copy" · 1024; "Choose several…" · 1026; stamp line · 1028
- "Save on my computer…", "Send to a device…", "Put in a note…", "Move to…", "Share…" · DesktopHome.java:1029-1034
- Favourites, "Temporary…" · DesktopHome.java:1036-1042
- "Remove from Mininotes…" ("Remove “{0}” from Mininotes on this PC?", nothing deleted, put back to link again, other devices keep theirs) · DesktopHome.java:1043-1054 · linked, in place of Archive and Move to bin
- "Archive", "Move to bin" · DesktopHome.java:1056-1057 · not linked, which includes a file inside a synced folder
- Attachment card: "Show in Explorer" · DesktopFileCards.java:310 · linked
- Both-changed box: "Changed in two places", "Keep the file on this PC" / "Keep the version from Mininotes" / "Decide later", "{0} waits: which version to keep, from its menu" · DesktopOnDisk.java:1035-1052

### 8. Marks, the Strip, lost words

- Badge bottom right of a tile · DesktopHome.java:2411-2425 · state set or sync off; not in the dock, archive or bin: folder-sync (kept folder, top), file-check (a note kept as a file, anything inside a kept folder), link (a file linked alone), link-2-off in QUIET (sync off), file-exclamation-point on a warning disc (lost)
- No tooltip or screen-reader words on the badge before the mirrored folder (both are there now: see Added by the mirrored folder)
- Lost codes GONE, DRIVE, OTHER, LONG, ASK, OUT, OFF · DesktopOnDisk.java:40-56
- lostWords: "{0} is on {1}, not connected", "{0} now holds another note", "{0} is too long to take in", "{0} changed here and in its file. Which words should it keep?", "{0} is no longer in {1}" · DesktopOnDisk.java:1056-1063
- Strip on the open note: warning band, icon, the words; ASK: "Keep Mininotes' words", "Keep the file's words"; else "Keep it inside only" (not under a folder) and "Find it…" · DesktopOnDisk.java:1292-1334, Desktop.java:925, 1655
- Status: "Taken in from {0}", "{0} added from the folder on disk", "Read only here. What {0} said is kept in Versions", "{0} found again" · DesktopOnDisk.java:1013-1019
- Show in Explorer when gone: opens the parent and says the words, or "Explorer could not be opened" · DesktopOnDisk.java:1236-1245
- Refusals: "Mininotes is locked, so nothing is written out.", "What is private is never written out of Mininotes." (166-167), "This folder is already kept on disk." (298), "That folder, or one in it, is already kept in step." (342), "A whole drive cannot be kept in step. Pick a folder on it." (340), "The file is not encrypted." added when locked (1120)

### 9. Create and sharing entries

- "Share a file through Mininotes…" (box of that name; "Taking in {0}…", "{0} stays where it is. Each version you save goes to your devices") · Desktop.java:3449, DesktopOnDisk.java:1160-1177 · Sync and sharing
- "Sync a folder of this PC…" (box of that name, "Keep here"; "Taking in {0}…", "{0} is kept in step with Mininotes and your devices") · Desktop.java:3451, DesktopOnDisk.java:1180-1190 · Sync and sharing
- "Open a Markdown file…" ("Opening the file…", "{0} opened as a note", "{0} Markdown files opened as notes") · Desktop.java:3641, DesktopOnDisk.java:1193-1233 · Create
- "Edit a file…" (box "Edit a file", never kept) · Desktop.java:3643, DesktopEditFile.java:26-31 · Create
- Create's other rows: "Send files…", "Sent files…" · Desktop.java:3638-3639; "New note" (Ctrl+N), "New folder", "New folder in “{0}”" · 3390-3392
- Sync and sharing rows in every ⋯ and Home's room menu · Desktop.java:2901, 3385, 3438-3459; Create · 2904, 3388-3393

## Missing before the mirrored folder (to add, not to keep)

- The phone had no mark, menu row or path for a folder or file kept on disk; only "Linked to a file on {device}" on a file
  shared alone. Built: the tile mark, the rows and the path line (see below).
- On the PC a file inside a synced folder got the ordinary file menu: no "Linked to", no Show in Explorer, no switch. Built:
  Show in Explorer (DesktopHome.java:1012). Not built, on purpose: "Linked to" and the switch, which are for a file linked on
  its own; a file of a kept folder goes with its folder (Keep it inside only on the folder).
- The PC's on-disk badge had no tooltip. Built: diskTip (DesktopHome.java:2378-2393).

## Added by the mirrored folder

Rows and words the mirrored folder (decisions 379, 380) added, with where they are and when they show.

- Where it lives, the first lines of a folder's menu, dimmed, not buttons, then a line: "On this phone: {0}" (Documents › Mininotes › Projects, an SD card's name first) / "On this PC: {0}" (the path), then "Also on {0}: {1}" (the device, where it keeps the folder), one per device · PhoneMirror.java:226-233 called from MainActivity.java:5258; DesktopOnDisk.java:303-310 called from Desktop.java:2698 · a folder kept outside here, or by another of the owner's devices; a folder inside one kept outside too (its own path here; on the other devices, their line and the names below it, FolderMirror.withFoldersInside)
- "Keep on this phone too…" in place of "Keep as a folder on this phone…" · PhoneMirror.java:207 · a folder kept outside on another device, not yet on this phone
- On every + (Home or a folder of Mininotes not kept outside, not Temp), below "From this device…": "Sync a folder of this PC…" / "Sync a folder of this phone…", the folder picked kept in step where it is and made where the + is (the owner, 2026-12-22: "in + here, I should be able to add a folder, not importing it in the app but simply mirroring it"). The entries of the same name in the PC's sharing menu and the phone's app menu stay, and still make it on Home · DesktopHome.plusMenu, HomeScreen (the round +)
- "Copy to…" below "Move to…" · MainActivity.java:5344 (note, folder), HomeScreen.java:1982 (a fresh file's first rows) and 2022 (file), Desktop.java:2729 and 3385 (folder, open note), DesktopHome.java:1035 (file) · everywhere Move to… is, but the private space: its menus (PrivateScreen.java:774, 793; DesktopPrivate.java:598) have no Copy to… on either app, since nothing copies out of a private space and the space has no copy of a note inside it
- Phone carry bar while copying: "←" says "Stop copying" (moving: "Stop moving") · MainActivity.java:4491; "Copying {0}", "Tap the folder to copy it into." / "Tap the folder to copy it into, or Home."; then "Copied to Home" / "Copied into {0}", or "Could not copy that. Nothing was changed.", "That is not here any more. Nothing was added." · MainActivity.java:7251-7253, doCopy
- PC box "Copy “{0}”", "Where to?", "Copy here"; "There is nowhere to copy it." · Desktop.java:3144-3145 · Copy to… on the PC
- Remove from the app asks first: "Remove “{0}” from Mininotes on this phone?" / "…on this PC?", "Nothing is deleted. {0} on this phone (this PC) stays where it is, as it is. What is in Mininotes goes to the bin, where you can put it back. Your other devices keep theirs.", "Remove from Mininotes", and on the phone "Cancel" · PhoneMirror.java:458, DesktopOnDisk.java:319 · Remove from the app… on a folder or note kept outside. The PC's box has the one button, as every PC confirm box (DesktopUi.confirm): Esc or its close button is the way out
- After Keep it inside only or Remove from the app, where a file could not be brought in (gone outside, or in the bin with no bytes here): "{0} could not be brought into Mininotes: no copy of it can be read here", the rest let go · PhoneMirror.java:438, DesktopOnDisk.java:478. A file on a drive not connected still refuses, said as lost words
- Status after a look: "{0} was deleted from its folder on this phone. It is in the bin" / "…on this PC…" · PhoneMirror.java:129, DesktopOnDisk.java:230 · a note, file or folder deleted outside, missing from its folder's listing at two looks a minute apart (FolderMirror.GONE_FOR); a thing lost before never counts
- Status: "{0} cannot be put back yet: none of your devices has sent it" · PhoneMirror.java:131, DesktopOnDisk.java:232 · a file put back from the bin with no copy of its bytes here; said once
- Status for a file only read here, changed outside when a new version came: "Read only here. Your changes are kept beside it as {0}" · PhoneMirror.java:123, DesktopOnDisk.java:224
- Lost words on the phone for its own storage whose permission was taken back: "Mininotes may no longer open the folder of {0}" (an SD card or USB drive: "{0} is on {1}, not connected") · PhoneMirror.java:149
- Status for a file only read here: "Read only here. What changed in {0} is not sent" (was the note's words) · PhoneMirror.java:122, DesktopOnDisk.java:211 · a file of somebody else's changed outside
- Phone note or folder menu rows, after Stamp on Minima… (PhoneMirror.rows, called at MainActivity.java:5387): "Keep as a file…" (a note) / "Keep as a folder on this phone…" (a folder) / "Keep on this phone too…" · PhoneMirror.java:208 · not kept here; once kept: "Show in Files" · 211; "Which version to keep…" · 212 · a note changed in both places; "Find it…" · 213 · a note lost; "Keep it inside only" · 215 and "Remove from the app…" · 217 · kept, not inside a kept folder
- Phone file menu: "Which version to keep…" before Open · HomeScreen.java:1992 · a file changed in both places; "Show in Files" after Open with… · HomeScreen.java:1998 · a file kept on this phone
- Phone ⋮, Sync and sharing: "Sync a folder of this phone…" after "From another device…" · MainActivity.java:5432
- Phone tile mark, lower right on a paper disc (lower left where a stamp is there): folder-sync (a folder kept in step), link (a file linked alone), file-check (a note kept as a file, anything inside a kept folder), link-2-off (sync off), file-exclamation-point on a warning disc (lost) · HomeScreen.java:1593-1599, PhoneMirror.java:249-271; its screen-reader words after the tile's name, "{0}, {1}": "kept in step with a folder on this phone", "in a folder kept in step on this phone", "kept as a file on this phone too", "linked to a file on this phone", "not synced with the file on this phone", "its file on this phone needs a look" · HomeScreen.java:1504-1505, PhoneMirror.java:273-283
- Phone "Changed in two places" box: a file: "{0} was changed on this phone and in Mininotes. Which version should it keep? The other one is replaced.", "Keep the file on this phone" (filled), "Keep the version from Mininotes"; a note: "{0} changed here and in its file. Which words should it keep?", "Keep the file's words", "Keep Mininotes' words"; both: "Decide later", then "{0} waits: which version to keep, from its menu" · PhoneMirror.java:162-186
- PC badge tooltip (diskTip), only over the badge: the lost words; "Not synced with the file on this PC"; "Synced with the file on this PC"; "Kept in step with a folder on this PC" (the kept folder, folder-sync); "In a folder kept in step on this PC" (a folder inside it, file-check, as the badge); "Kept as a file on this PC too" · DesktopHome.java:2378-2393
- PC file menu: "Show in Explorer" for a file of a folder kept on disk · DesktopHome.java:1012
