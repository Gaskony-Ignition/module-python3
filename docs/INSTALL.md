# Installing

## Requirements

- Ignition 8.3.0 or newer (the module is built against the 8.3 SDK; it was tested on 8.3.10).
- A gateway that can reach `github.com` and `pypi.org` over HTTPS, **or** a Python 3.8+ already on the server
  (see "Where the module's Python comes from").

## Install

1. Download `Python3-<version>.modl` from the
   [Releases page](https://github.com/Gaskony-Ignition/module-python3/releases).
2. On the gateway web page go to **Platform → System → Modules**, choose **Install or Upgrade a Module**,
   and select the file.
3. Accept the certificate when the gateway asks.

A `.modl` you build yourself (`./gradlew assemble`) is unsigned. Start the gateway with
`-Dignition.allowunsignedmodules=true` and use **Trust** on the commissioning page.

Once running, the page is at **Home → Python 3 → IDE** (`/app/python3-ide` on the gateway). The Dashboard
says which Python was found and where it came from, or why none was.

## Where the module's Python comes from

Checked in this order; the first that works is the default Python:

1. `-Dignition.python3.venv=/path/to/venv`
2. `-Dignition.python3.path=/path/to/python3` (or the `IGNITION_PYTHON3_PATH` environment variable). It must run
   as Python 3.8 or newer, otherwise it is ignored and the Dashboard says so.
3. A Python you installed from the **Python Versions** page.
4. A Python the module downloaded earlier.
5. A download of Python 3.11 from the python-build-standalone project on GitHub, SHA-256 checked against a hash
   built into the module (on by default; `-Dignition.python3.autodownload=false` turns it off). If the download
   fails and the server has a Python 3, that one is used.
6. With auto-download off: `python3` on the server.

Versions offered on the **Python Versions** page: 3.11, 3.12, 3.13 and 3.14, for Windows x86-64, Linux x86-64 and
ARM64, and macOS Intel and Apple silicon. Installing one starts its processes at once; no restart is needed.
The default Python is not changed by installing another.

## Configuration

Add `wrapper.java.additional.N=-D<name>=<value>` lines to `ignition.conf`, then restart the gateway.

| Property | Default | Meaning |
| --- | --- | --- |
| `ignition.python3.path` / `IGNITION_PYTHON3_PATH` | none | Python to use |
| `ignition.python3.venv` | none | Virtual environment to use |
| `ignition.python3.autodownload` | `true` | Download Python when none is configured |
| `ignition.python3.poolsize` | `3` | Warm Python processes per version (1 to 20) |
| `ignition.python3.max.memory.mb` | `2048` | Address-space cap per process |
| `ignition.python3.max.cpu.seconds` | `60` | CPU seconds one execution may use. Linux and macOS only (not enforced on Windows). Each execution gets the full allowance. It is a guard against runaway loops, not a sandbox: a script can lift it for itself. A script that passes it sees "The script used more than the CPU limit of N s for one run and was stopped"; raise this setting if it needs longer |
| `ignition.python3.exec.timeout.seconds` | `30` | Wall-clock seconds one execution may run before it is stopped ("The script ran longer than N s") |
| `ignition.python3.pip.timeout.seconds` | `600` | Seconds one pip install, uninstall or check may take before it is stopped. A value below 1 counts as 600 |
| `ignition.python3.csrf.expiry.seconds` | `28800` | How long a web-page session's CSRF token is accepted (8 hours); a stricter site may shorten it |
| `ignition.python3.scriptingFunctions.allowed` | `true` | `false` switches `system.python3.*` off for project scripts |
| `ignition.python3.roles.author` | `Administrator,Designer` | Role names allowed to save and call scripts and to use the web page. Administrator roles always count |
| `ignition.python3.roles.admin` | `Administrator` | Role names allowed to change the pool size |
| `ignition.python3.roles.client.exec` | the author roles | Roles a Vision client user needs for `exec`, `eval`, `callModule` |
| `ignition.python3.roles.client.script` | anyone signed in | Roles a Vision client user needs for `callScript` |
| `ignition.python3.skipChecksum` | `false` | `true` skips the SHA-256 check of a downloaded Python. Do not set it |

## Upgrading from 4.x

5.0.0 removes the outside-the-gateway REST execution, script signing, the Prometheus endpoint, alert rules, circuit
breaker and history routes (and the Grafana dashboard), and the standalone page.

- **Remove these lines from `ignition.conf`**: `ignition.python3.admin.apikey`, `.admin.requirehttps`,
  `.admin.ip.whitelist`, `.admin.trusted.proxies` and `ignition.python3.enforce.signatures`. They now do nothing; the
  gateway log warns once at start-up for each one still set.
- **Automation that called the REST API with the admin key stops working.** It must sign in to the gateway like a
  person and use `POST /auth/session` (see [REST_API.md](REST_API.md)). Remote execution without a login no longer exists.
- Saved scripts keep working: a `signature` field in an old `.meta.json` is ignored.
- Python 3.9 and 3.10 are no longer offered (both are end of life); a gateway with one installed keeps it.

See [CHANGELOG.md](../CHANGELOG.md).
