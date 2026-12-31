# First steps

## 1. Run some Python

Open **Home → Python 3 → IDE**. Type

```python
import statistics
result = statistics.mean([3, 5, 10])
```

and press **Run** (or Ctrl+Enter). The output pane shows what the script printed, then the value of `result`.
Set `result` to return a value; everything else a script prints goes to the output.

## 2. Save it

**Save As** asks for a name, an optional folder (`Reports/Daily`) and a description. Scripts are plain files in
`data/python3-integration/scripts/<folder>/<name>.py` on the gateway, with a `<name>.meta.json` beside each; you
can edit them there and the module reloads them within about a second. **Save** (or Ctrl+S) writes back to the
script you loaded, in its own folder. An unsaved change shows a marker in the editor bar and on the sidebar;
switching views does not lose it.

The Python selector in the toolbar is saved with the script: it runs on that Python when called without a version.

A script is identified by its **folder and name**: `Reports/Daily` and `Weekly/Daily` are two scripts, and each folder can have its own `__init__`. Names are not case-sensitive within one folder, so saving `report` where `Report` exists is refused with a message (use the exact name to replace it). To change a script's own case, rename it (the web page and the Designer do this): `report` becomes `Report` and stays one script. If two files in one folder differ only by case (copied in by hand), one is hidden and the Diagnostics page names both: rename or remove one. Moving or renaming a script moves only that script.

## 3. Call it from a project

In any Jython script on the gateway (a Perspective event, a tag-change script, a timer, a message handler):

```python
total = system.python3.callScript("Reports/Daily", [20, 22])
```

Inside the saved script the arguments are `args` (a list) and `kwargs` (a dict); set `result` to return a value:

```python
result = args[0] + args[1]
```

The same `system.python3.*` functions are available in the Designer's Script Console and in Vision client scripts;
there each call runs on the gateway. Both are tested on 8.3.10 and 2027.2.0-beta4, and the 5.0.2 code on 2027.2.0-beta5: the Designer suite runs the functions in the real Designer's Script Console, the Vision suite runs them from the startup script of a real Vision client (not from a button or window script), and the gateway's access rules also have unit tests ([TESTING.md](TESTING.md)). The rules: in the Designer any Designer session may call them; in a Vision client `exec`, `eval` and `callModule` need an author role (`ignition.python3.roles.client.exec`) and `callScript` needs only a signed-in user (`ignition.python3.roles.client.script`). See [SCRIPT_FUNCTIONS.md](SCRIPT_FUNCTIONS.md).

**Never put text a user typed into `exec` or `eval`.** Write a script, and pass the user's input to `callScript` as an
argument. See [SECURITY.md](../SECURITY.md).

## 4. Packages

**Packages** lists what is installed and offers `jedi` (autocomplete), `web` (`requests`) and the other bundled sets
without a network. **Search PyPI** finds any package by name and installs it with pip. A package is installed into every Python that is installed when you install it. pip puts it in that
Python's own site-packages folder; only for a system Python the gateway's OS user cannot write to does pip fall back to that user's own
site-packages (`~/.local/lib/pythonX.Y/site-packages` on Linux). The result names any Python it could not be installed into. A Python
you add later does not receive packages installed earlier: install them again.

## 5. In the Designer

**Tools → Python 3 Script Console** opens a console on the gateway's Python; **Python 3 Scripts** in the Project
Browser lists the same scripts. These need a Designer login; they do not need the gateway web page.

## Who can do what

Running code, and saving, deleting and calling scripts, needs one of the roles in `ignition.python3.roles.author` (default `Administrator` or
`Designer`). Changing the pool size needs a role in `ignition.python3.roles.admin` (default `Administrator`).
A user without the role is told which roles would work.
