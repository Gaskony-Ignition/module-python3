# Python 3 Integration for Ignition

Real Python 3 — `requests`, `pandas`, `numpy`, and the rest of PyPI — callable from any Ignition 8.3 gateway as if it were a native scripting library.

> **Not an Inductive Automation product, and not supported by Inductive Automation.** Independent work, largely built with AI tools and tested for one purpose on a limited subset of gateway versions and platforms. Take the ideas; fork and review it before it goes near production. Feedback is welcome in Issues; improvements are made where possible, but no support is guaranteed. [NOTICE.md](NOTICE.md) says more.

![Version](https://img.shields.io/badge/version-5.0.0-blue.svg)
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

![The Gateway Web UI IDE with Python 3.11 selected, running a pandas/numpy script over 30 days of synthetic production-line data; the Output pane shows the printed rolling-average and correlation tables, then the returned summary dict](docs/images/ide-script-editor.png)
*The browser-based IDE: real code, run against a real warm Python 3 process. What the script prints appears above the result it returns. No Designer required.*

![Script library tree with a Demos folder of five scripts and a Reports folder of two, ProductionStats selected and its full source and description visible](docs/images/script-library.png)
*Scripts are organised into folders and are real files on disk — select one to see its source, description and last-modified time.*

![Diagnostics view showing process pool utilisation, execution metrics for 49 real runs (47 successful, 2 failed from scripts that raised, a 4.08% error rate) at a 36 ms average with a 380 ms max latency, and a live module log of recent calls](docs/images/diagnostics-view.png)
*Diagnostics: pool utilisation, execution counts and latency, and the module's own log stream — including the per-call audit trail (mode, code hash, duration) — filterable by level.*

![Gateway dashboard showing module health as Healthy, a pool of three processes, the running Python version and real execution counts — 48 runs at a 36 ms average and a 4.2% error rate from two scripts that raised](docs/images/gateway-dashboard.png)
*The landing dashboard: module health, process pool, the running Python version and execution counts at a glance.*

![Designer Script Console with the editor and Output side by side: the ProductionStats demo script on the left, and on the right run #1 with its printed tables followed by the returned result dict](docs/images/designer-script-editor.png)
*The Designer-scope Script Console: the `ProductionStats` demo script,
syntax-highlighted, run against the same warm process pool as the Web UI — the
Output pane shows what the run printed, then the result dict it returned.*

![Project Browser showing the module's own "Python 3 Scripts" tree node with its Demos and Reports folders expanded, and the module's own right-click context menu open over it showing New Script, New Folder, Refresh and Open Script Console — the menu covers several of the script names beneath it](docs/images/designer-project-browser-tree.png)
*Python 3 Scripts is a first-class node in the Designer's Project Browser, not
a bolted-on window — it gets its own tree icons and its own right-click menu
alongside the built-in nodes like Perspective and Transaction Groups.*

![The Designer's Tools menu with a "Python 3 Script Console" entry added above the built-in Console and Script Console items](docs/images/designer-tools-menu.png)
*The module registers itself in the Designer's own Tools menu, versioned
alongside the rest of the built-in tools.*

![The script editor with an autocomplete popup open after typing pd., listing real pandas members — annotations, api, array, arrays, ArrowDtype, bdate_range, BooleanDtype — with array selected and its description pane populated with the real function signature and docstring](docs/images/designer-autocomplete.png)
*Autocomplete is powered by a Jedi engine running on the Gateway, not a static
keyword list — it resolves real members of whatever's actually imported,
with descriptions, in a proper editor popup (Ctrl+Space).*

![The Designer's Diagnostics dialog showing Performance Diagnostics (61 executions, a 96.7% success rate after two scripts that raised, RAM/CPU, health score 100) and a live, filterable Gateway Logs stream](docs/images/designer-diagnostics.png)
*A read-only Diagnostics view reachable from the Designer: pool health and
performance stats plus a live tail of the Gateway's own log, filterable by
level — no need to leave the Designer to see what the module is doing.*

---

## What it does

| Feature | What it gives you |
| ------- | ------------------ |
| `system.python3.*` scripting functions | Call Python 3 from gateway Jython (Perspective events, tag-change scripts, timers), the Designer Script Console and Vision client scripts — via `exec`, `eval`, `callScript`, `callModule` |
| Gateway Web UI IDE | Browser-based editor with syntax highlighting, script folders, autocomplete from Jedi on the gateway (Ctrl+Space), Save As with a folder, unsaved-change markers, and inline output — no Designer needed |
| Designer Script Console + Project Browser | A native Designer editor plus a "Python 3 Scripts" node in the project tree, for developers who live in the Designer |
| Process pool of warm subprocesses | 3–20 pre-warmed Python interpreters (configurable) so `exec` calls skip process-start cost; health-checked every 30 s and self-recovers from a crashed worker |
| Multiple installable Python versions | 3.11–3.14 installed side by side; installing one starts it at once; a script runs on the version saved with it, or the one you pass to `callScript` |
| Package management | Search and install PyPI packages per Python version, from the gateway UI |
| REST API | 35 routes under `/data/python3integration/api/v1/` for the web page (a gateway login is required; there is no API key). Listed in [docs/REST_API.md](docs/REST_API.md) |
| File-backed script library | Scripts are real `.py` files on disk (gateway-global, hot-reloaded on external edit), not an opaque blob |
| Live diagnostics | Pool utilisation, execution metrics and an auditable log of every call, in one view |

The Gateway Web UI meets WCAG 2.1 AA end to end (this module has no Perspective components of its own).

See [CHANGELOG.md](CHANGELOG.md) for the full release history.

---

## How to use it

**Two files, one per Ignition line.** `Python3-<version>.modl` is for Ignition 8.3 (required version 8.3.0).
`Python3-<version>-ignition2027.modl` is for Ignition 2027 (required version 2027.2.0). Each gateway refuses the
other's file, so install the one that matches. They are built from the same source:
`./gradlew assemble` makes the 8.3 file, `./gradlew assemble -Ptarget2027` the 2027 file.

Download `Python3-<version>.modl` from [Releases](https://github.com/Gaskony-Ignition/module-python3/releases) and install it
under **Platform → System → Modules**. Then, from gateway Jython (a tag event, a Perspective event script, the Designer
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
./gradlew test --no-daemon                           # unit tests
(cd web-ui && npm test)                              # web page unit tests
(cd tests && npm ci && npx playwright install chromium) && node tests/run.js   # live suites: needs Docker and Node
```

The live suites start a throwaway Ignition 8.3 gateway in Docker, install the module, and drive it with a real
browser; see [docs/TESTING.md](docs/TESTING.md) for what they cover and what is not covered.

## External resources

- **Official SDK docs**: <https://www.sdk-docs.inductiveautomation.com/>
- **SDK examples**: <https://github.com/inductiveautomation/ignition-sdk-examples>
- **Forum**: <https://forum.inductiveautomation.com/c/module-development/7>
- **Gradle plugin**: <https://github.com/inductiveautomation/ignition-module-tools>

## Credits

Built using the Ignition 8.3 SDK from Inductive Automation.

## Licence

Apache License 2.0 — see [LICENSE](LICENSE).
