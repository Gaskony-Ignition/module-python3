# Python 3 Integration for Ignition

Real Python 3 — `requests`, `pandas`, `numpy`, and the rest of PyPI — callable from any Ignition 8.3 gateway as if it were a native scripting library. A separate file serves the Ignition 2027 beta.

> **Not an Inductive Automation product, and not supported by Inductive Automation.** Independent work, largely built with AI tools and tested for one purpose on a limited subset of gateway versions and platforms. Take the ideas; fork and review it before it goes near production. Feedback is welcome in Issues; improvements are made where possible, but no support is guaranteed. [NOTICE.md](NOTICE.md) says more.

![Version](https://img.shields.io/badge/version-5.0.2-blue.svg)
[![Ignition](https://img.shields.io/badge/Ignition-8.3+-red.svg)](https://inductiveautomation.com/)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE)

**Repository:** `ignition-module-python3` | **Module ID:** `com.gaskony.python3`

---

## Why this exists

Ignition is built on Jython 2.7 and realistically always will be — but nearly
every programmer today works in Python 3, and the packages that matter
(`requests`, `pandas`, `numpy`, …) are Python 3 only. This module makes
Python 3 feel like a native part of any Ignition 8.3 gateway: write and test
a Python 3 script in a first-class editor, save it into a Project-Library-like
tree, and call it from anywhere Jython runs — Perspective pages, tag scripts,
gateway events — via `system.python3.*`.

The full purpose, definition of done, and permanent won't-do list live in
[docs/PROJECT_CHARTER.md](docs/PROJECT_CHARTER.md) — the charter drives every
release decision.

---

## What it looks like

![The Gateway Web UI IDE with Python 3.11 selected, running a statistics script over 30 days of synthetic production-line data; the Output pane shows the printed rolling means, then the returned summary as JSON](docs/images/ide-script-editor.png)
*The browser-based IDE: real code, run against a real warm Python 3 process. What the script prints appears above the result it returns. No Designer required.*

![Script library tree with a Reports folder of two scripts and a Demos folder of five, production_stats selected, its description, last-modified time and source shown on the right](docs/images/script-library.png)
*Scripts are organised into folders and are real files on disk — select one to see its source, description and last-modified time.*

![Diagnostics view with the process pool (size, active, available, total borrowed, a Healthy health check), six execution cards (total, successful, failed, average latency, maximum latency, error rate) and the module's log stream with level filters](docs/images/diagnostics-view.png)
*Diagnostics: pool utilisation, execution counts, latency and error rate, and the module's own log stream, filterable by level. Click the pool size to change it; Raw Diagnostics opens the raw figures in a popup.*

![Gateway dashboard showing module health as Healthy, the process pool, the installed Python versions, total executions, average latency and error rate, and which Python was found](docs/images/gateway-dashboard.png)
*The landing dashboard: module health, process pool, the installed Python versions, execution totals, latency and error rate, and which Python was found and where it came from.*

![Designer Script Console with the editor and Output side by side: the ProductionStats demo script on the left, and on the right run #1 with its printed lines followed by the returned result as JSON](docs/images/designer-script-editor.png)
*The Designer-scope Script Console: the `ProductionStats` demo script,
syntax-highlighted, run against the same warm process pool as the Web UI — the
Output pane shows what the run printed, then the result it returned, as JSON.*

![Project Browser showing the module's own "Python 3 Scripts" tree node, with a Reports folder (weekly_rollup, daily_summary), a Fixture folder and a Demos folder (word_count, ProductionStats, fizzbuzz, hello_pool)](docs/images/designer-project-browser-tree.png)
*Python 3 Scripts is a node in the Designer's Project Browser, with its own tree icon and folders; the built-in nodes, such
as Scripting and Sequential Function Charts, sit above it, out of this view. Its right-click menu (not shown) has New Script, New Folder, Refresh and Open
Script Console.*

![The Designer's Tools menu with a "Python 3 Script Console" entry, followed by the module version, added above the built-in Console and Script Console items](docs/images/designer-tools-menu.png)
*The module adds its own entry, with its version, to the top of the Designer's Tools menu, above the built-in tools.*

![The script editor with an autocomplete popup open after typing statistics.me, listing mean, median, median_grouped, median_high and median_low by their whole names, median selected and its description pane showing the function signature and docstring](docs/images/designer-autocomplete.png)
*Autocomplete comes from a Jedi engine running on the Gateway, not a static keyword list: completions for what is actually
imported, and the selected one's signature and docstring beside them (Ctrl+Space).*

![The Designer's Diagnostics dialog showing Performance Diagnostics (total executions, success rate, average time, RAM/CPU, impact level and health score) and a Gateway Logs stream with All, Error, Warn, Info and Module Only filters](docs/images/designer-diagnostics.png)
*A read-only Diagnostics view in the Designer: execution stats, resource use and health score, plus the Gateway's log
entries, filterable by level, so there is no need to leave the Designer to see what the module is doing.*

---

## What it does

| Feature | What it gives you |
| ------- | ------------------ |
| `system.python3.*` scripting functions | Call Python 3 from gateway Jython (Perspective events, tag-change scripts, timers) and from the Designer's own Script Console, via `exec`, `eval`, `callScript`, `callModule`. Vision client scripts call them too; the Designer and Vision client suites run them in the real Designer and a real Vision client on 8.3.10 and 2027.2.0-beta4 ([TESTING.md](docs/TESTING.md)) |
| Gateway Web UI IDE | Browser-based editor with syntax highlighting, script folders, autocomplete from Jedi on the gateway (Ctrl+Space), Save As with a folder, unsaved-change markers, and inline output — no Designer needed |
| Designer Script Console + Project Browser | A native Designer editor plus a "Python 3 Scripts" node in the project tree, for developers who live in the Designer |
| Process pool of warm subprocesses | 3–20 pre-warmed Python interpreters (configurable) so `exec` calls skip process-start cost; health-checked every 30 s and self-recovers from a crashed worker |
| Multiple installable Python versions | 3.11–3.14 installed side by side; installing one starts it at once; a script runs on the version saved with it, or the one you pass to `callScript` |
| Package management | Search PyPI and install packages from the gateway UI into every installed Python (a Python added later needs them installed again) |
| REST API | 35 routes under `/data/python3integration/api/v1/` for the web page (a gateway login is required; there is no API key). Listed in [docs/REST_API.md](docs/REST_API.md) |
| File-backed script library | Scripts are real `.py` files on disk (gateway-global, hot-reloaded on external edit), not an opaque blob. Keep the scripts folder on a local file system: edits on a network share or a Docker Desktop bind mount edited from the host are not seen until a save or restart ([known issues](docs/KNOWN_ISSUES.md#keep-the-scripts-folder-on-a-local-file-system)). A save writes the file in place: if the gateway JVM is killed during it, that script's content can be lost ([known issues](docs/KNOWN_ISSUES.md#a-gateway-killed-during-a-save-can-lose-that-script)) |
| Live diagnostics | Pool utilisation, execution metrics and an auditable log of every call, in one view |

The Gateway Web UI meets WCAG 2.1 AA end to end (this module has no Perspective components of its own).

See [CHANGELOG.md](CHANGELOG.md) for the full release history.

---

## How to use it

Download `Python3-<version>.modl` from [Releases](https://github.com/Gaskony-Ignition/module-python3/releases) and install it
under **Platform → System → Modules**. That file is for Ignition 8.3; `Python3-<version>-ignition2027.modl` is for Ignition 2027
(same code), when a release carries it, or build it with `./gradlew assemble -Ptarget2027`. Ignition 2027 is a beta (pre-release) from
Inductive Automation: the 2027 file is tested on 2027.2.0-beta4 only (gateway, Designer and Vision client), and may need rebuilding for the final 2027
release. A gateway refuses the other version's file. Then, from gateway Jython (a tag event, a Perspective event script, the Designer
Script Console):

```python
total = system.python3.exec("import statistics\nresult = statistics.mean([3, 5, 10])")
```

Or open the browser IDE at **Home → Python 3 → IDE** (`/app/python3-ide` on the gateway) to write, run and save
scripts without touching a project. Start with [docs/INSTALL.md](docs/INSTALL.md) and
[docs/FIRST_STEPS.md](docs/FIRST_STEPS.md).

---

## Documentation

- [Install](docs/INSTALL.md) · [First steps](docs/FIRST_STEPS.md) · [Script functions](docs/SCRIPT_FUNCTIONS.md) · [Troubleshooting](docs/TROUBLESHOOTING.md)
- **Security (read before installing)**: [SECURITY.md](SECURITY.md) — anyone who can edit a project or holds the allowed role can run any code as the gateway's OS user, there is no sandbox, and by default the gateway downloads executables from GitHub and PyPI
- [REST API](docs/REST_API.md) · [Changelog](CHANGELOG.md) · [Index of all docs](docs/README.md)

## For developers

```bash
./gradlew assemble --no-daemon                       # build/Python3-<version>.unsigned.modl
./gradlew assemble --no-daemon -Ptarget2027          # build/Python3-<version>-ignition2027.unsigned.modl
./gradlew test --no-daemon                           # unit tests
(cd web-ui && npm test)                              # web page unit tests
(cd tests && npm ci && npx playwright install chromium) && node tests/run.js   # live suites: needs Docker and Node
```

The live suites start a throwaway Ignition 8.3 gateway in Docker (a 2027 one with
`IGNITION_IMAGE=inductiveautomation/ignition:2027.2.0-beta4`, which installs the 2027 file), install the module, and drive it with a real
browser; `node tests/designer.js` drives the real Designer in a container. [docs/TESTING.md](docs/TESTING.md) says what
they cover and what is not covered.

## External resources

- **Official SDK docs**: <https://www.sdk-docs.inductiveautomation.com/>
- **SDK examples**: <https://github.com/inductiveautomation/ignition-sdk-examples>
- **Forum**: <https://forum.inductiveautomation.com/c/module-development/7>
- **Gradle plugin**: <https://github.com/inductiveautomation/ignition-module-tools>

## Credits

Built using the Ignition 8.3 SDK from Inductive Automation.

## Licence

Apache License 2.0 — see [LICENSE](LICENSE).
