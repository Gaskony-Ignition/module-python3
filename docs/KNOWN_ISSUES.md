# Known issues

### A gateway killed during a save can lose that script

A save writes the script's files in place. If the gateway JVM is killed while it
is writing, that script's content can be lost or cut short. Other scripts are
not touched. Keep the scripts folder in a backup or in version control.

### A linked script file and a folder swapped during a save

A script file that is an absolute link into the same scripts folder can hold its old content in the new folder if the
folder is swapped mid-save. Use relative links, or link outside the folder.

### Scripts written for pandas 2

The `datascience` bundle installs pandas 3 (3.1.1 since 4.6.5; Linux gateways
have pulled pandas 3 from PyPI since its release). Installed packages are kept
across module upgrades, so a gateway changes only when the bundle is installed
again. These pandas 2 patterns behave differently, checked on a gateway against
pandas 2.3.3:

| Pandas 2 script | Under pandas 3 | Change it to |
| --- | --- | --- |
| `resample("H")`, `freq="H"`, `"30T"`, `"S"` | `ValueError: Invalid frequency` | `"h"`, `"30min"`, `"s"` |
| `resample("M")` (month end) | `ValueError` | `"ME"` (also `"QE"`, `"YE"`) |
| `df["col"][0] = x` | Silently does nothing (copy-on-write) | `df.loc[0, "col"] = x` |
| `df["col"].fillna(0, inplace=True)` | Silently does nothing | `df["col"] = df["col"].fillna(0)` |
| Writing to a column you pulled out (`s = df["col"]; s.iloc[0] = x`) | `df` is unchanged | Write through `df.loc` / `df.iloc` |
| `df["tag"].dtype == object` for text | `False`; text columns are dtype `str` | `pd.api.types.is_string_dtype(...)` |
| Missing text value is `None` | It is `NaN`, so a result shows `NaN`, not null | `df.astype(object).where(df.notna(), None)` before returning |
| `datetime64[ns]` assumed | New datetimes are `datetime64[us]` | Don't hard-code the unit |

Group-bys, rolling windows, pivots, merges, `concat`, `describe`, CSV/JSON
round trips, `to_dict`, string methods and matplotlib output behave the same.

### Audit log records the Designer user, not the REST or gateway-script caller

`Python3SecurityUtils.getCurrentUser()`/`getSourceIP()` read the Designer session behind the
current module RPC call (`RpcDelegate.CURRENT_CONTEXT`). A Designer Script Console run is
audited with that session's username and address. Anything else, a `system.python3.*` call
from a gateway script or Perspective session script (including `callScript`), or a REST call, runs with no RPC session
on the thread and is audited as `user="no user (gateway script or REST)"`, `sourceIP="n/a"`.
The REST caller's gateway user is known to the route's access check but is not passed to the
script module, so REST executions are not attributed. A Perspective/Vision session's user is
not available to a gateway-scope script in 8.3 either. Not an authorisation bypass; the role
gates are separate code. See [SECURITY.md](../SECURITY.md).

### Autocomplete fails silently when `jedi` is missing

If a Python distribution's venv has no `jedi` installed,
`Python3CompletionProvider` returns zero completions and the popup never
appears — no error in the Designer, no user-facing warning; the only
evidence is `ModuleNotFoundError: No module named 'jedi'` in the gateway log.
`jedi` should be installed as part of provisioning a Python version, and a
missing dependency should surface as a visible "completions unavailable"
state rather than silence.

### Audit log concatenates source lines without a separator

`Action=PYTHON_CHECK_SYNTAX, Details=import pandas as pdpd.` is
`import pandas as pd` followed by `pd.`, run together with no separator.
Cosmetic, but it is the audit trail, which should be readable literally.

### What the Vision client suite leaves out

`system.python3.*` is tested from the real Designer and from a real Vision client's startup script (the Designer and Vision
suites in [TESTING.md](TESTING.md)). A Vision button or window script, and a Vision user without an author role, have no
client test; the gateway's rules for that user have unit tests.

### Hints for the new scopes are unchecked

`Python3ClientFunctions.properties` is the gateway module's hint text shipped under the client class's name. Whether the
Designer shows it as tooltips has not been checked.

### The CPU limit is per execution on Linux and macOS only

On Windows the limit is a Job Object on the whole process, set once, so it is still cumulative there.

### Keep the scripts folder on a local file system

Measured on Linux, where the gateway runs in every tested set-up. Saved scripts are found by an
inotify (`WatchService`) watch on every folder of `data/python3-integration/scripts`, so a script
added, edited or removed out of band shows up within about a second. The kernel reports only
changes it makes itself, so these are not seen:

- a scripts folder (or the target of a `scripts` link) on NFS or SMB/CIFS, edited from another host;
- FUSE mounts, and Docker Desktop bind mounts edited on the host side (Windows or macOS), where
  the change happens outside the Linux kernel that runs the gateway.

On those, a change inside the tree is listed only after a save or delete through the module, a
change of the scripts folder itself (its real path, or the folder swapped for another), or a
module restart. The watcher checks only the scripts folder itself every 2 s, not the tree; there
is no tree polling. A folder beyond the user's `fs.inotify.max_user_watches` is not watched
either: the gateway log says "Not watching folder …", and raising that sysctl fixes it.

**A save during a swap of the scripts folder (Linux).** A save that runs while the scripts
folder, or the target of a `scripts` link, is renamed or swapped (`mv T T.old; mv T.new T`) is
refused with "Nothing was saved: … was moved or removed while saving", and whatever it wrote is
put back in the folder it wrote to. One window is left: if the swap lands in the instant after the
save's last check, the save is reported as saved, but its files are in the folder moved away
(`T.old`), and the script is not listed in the new folder. Deploy a scripts folder while no one is
saving, or save again after the deploy. If a refused save's undo itself fails (a full disk, a
permission change), the gateway log says "Could not undo the refused save's … in …": that file is
then left as written, in the folder moved away.

Other operating systems were not run:

- **macOS:** JDK 17's `WatchService` there polls each watched folder (about every 10 s; the module
  passes no sensitivity setting), so an out-of-band change shows up in up to about 10 s, not one.
- **Windows:** `BasicFileAttributes.fileKey()` is null, so the check that tells one folder from
  another at the same path does nothing there: a link target swapped by two renames
  (`mv T T.old; mv T.new T`) is not seen. What still is: a change of the scripts folder's real
  path, the root folder removed (its watch becomes invalid), and any save or delete through the
  module, which finds the root again first.
- **Saves on Windows and macOS:** the JDK has no `SecureDirectoryStream` there, so a save writes
  by path. A folder swapped in during a save is seen before each write and the save refused; a
  refused save is undone by path while the folder at the path is still the one written, and
  otherwise its files are left where they were written: the caller is told which and where
  ("… could not be put back: … left as written in the folder that was at …"), and the log says "A
  refused save left … as written". macOS tells one folder from another by its file key. Windows
  has none, so a save uses the folder's creation time instead: two folders made within the same
  tick of the file system's clock cannot be told apart, and a swap between
  such folders is not seen. NTFS "tunnelling" (a file made again under a name just freed takes the
  old file's creation time) does not affect this, as measured on Windows 11 Pro, NTFS, on
  28/12/2026 with PowerShell's `CreationTimeUtc`: folders do not tunnel (after `T` was renamed to
  `T.old` and `T.new` to `T`, `T` kept `T.new`'s own creation time; a folder made again as `T`
  got a fresh one), while files do (a new `f.txt` made after `f.txt` was renamed away took the
  old file's creation time). The key reads only a folder. Other file systems, such as FAT/exFAT
  or an SMB share, were not measured. The watcher does not use the creation time (see above). The
  window after the save's last check (above) is the same on every system.

### A legacy `index.json` migration cut short

At the first start after an upgrade from a version before 4.5.0, the old `index.json` is
moved to `index.json.migrated-<time>` and its scripts are then written out one by one. If that
start is cut short (the gateway killed, power lost) part-way through, the scripts not yet written
are only in the archive: nothing retries them. To recover, stop the gateway, rename
`index.json.migrated-<time>` back to `index.json` in `data/python3-integration/scripts`, and
start it: scripts already written are skipped (an existing `.py` is not overwritten), a `.py`
the cut-short start left without its sidecar is finished (its code must be the start of the
entry's; any other file is left alone; a failed finish leaves it as it was), and the rest are
migrated. An entry differing only by case from a script already there is refused and recorded
again, not written beside it or skipped, on case-sensitive and case-insensitive file systems
alike. Do it before deleting any
migrated script, or that script comes back. Entries that could not be migrated are listed in
`index.json.refused-<time>` beside it.
