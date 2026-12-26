# `system.python3.*`

Available in gateway-scope Jython (Perspective, tag-change, timer, startup, message-handler and other gateway
event scripts, and the gateway scope of a project script library), in the Designer's Script Console, and in
Vision client scripts (those two scopes have not yet been run against a real Designer or Vision client). In the Designer and Vision client, `exec`, `eval`, `callModule` and `callScript` run on the
gateway over the module's authenticated channel and return the same values.

Numbers come back as Python wrote them, in every scope: an int as an int (`42`; a long when it is larger), a float as a
float (`0.5`, `30.0`). Lists come back as lists, dicts as dicts, `True`/`False` as booleans, `None` as `None`, anything else
as text. In Jython 2.7 `/` on two ints divides whole (`30 / 7` is `4`): write `30 / 7.0` or `float(x) / 7` for a fraction.

| Function | What it does |
| --- | --- |
| `exec(code, variables=None)` | Runs statements. Returns the value of the variable `result` if the code sets one. `variables` (a dict) become variables in the code. |
| `eval(expression, variables=None)` | Evaluates one expression and returns its value. |
| `callModule(module, function, args, kwargs=None)` | Imports `module` and calls `function(*args, **kwargs)`: `callModule("math", "sqrt", [16])`. |
| `callScript(path, args=None, kwargs=None, pythonVersion=None)` | Runs a saved script, `"Folder/Name"`. Inside it `args` and `kwargs` hold the arguments and `result` is returned. |
| `isAvailable()` | `True` when a Python is running. |
| `getVersion()` | Python version information. |
| `getPoolStats()` | Pool size, processes free and in use. |
| `getAvailableScripts()` | The saved scripts and their folders. |
| `getDistributionInfo()` | Where the Python is installed and which versions are installed. |
| `getExecutionStats()` | Counts and timings of executions since the module started. |
| `example()` | Runs a small built-in script; a quick smoke test. |

## Which Python

`callScript` runs on `pythonVersion` if you pass one (`"3.12"`), otherwise on the Python saved with the script
(the selector in the web IDE toolbar), otherwise on the default. A version that is not installed and running is an
error that names the versions that are; it never quietly runs on another Python. `exec` and `eval` run on the default.

## Errors

A Python error raises a Java `RuntimeException` in Jython whose message holds Python's error and traceback. Jython
2.7 does not catch a Java exception with `except Exception:`; use a bare `except:` or
`except java.lang.Exception, e:`.

## Limits

Each execution may use `ignition.python3.max.cpu.seconds` of CPU (default 60; Linux and macOS only). A script that
passes it is stopped and sees "The script used more than the CPU limit of N s for one run and was stopped"; raise the
setting if it needs longer. It is a guard against runaway loops, not a sandbox, and a script can lift it for itself. A
process may map `ignition.python3.max.memory.mb` (default 2048). A run longer than `ignition.python3.exec.timeout.seconds` (default 30) is stopped
with "The script ran longer than N s". Calls queue when every process in the pool is busy and fail with "All N Python
processes were busy" (raise the pool size, or shorten long scripts). With no Python the error says why and what to do.

## Who can call

Every project script already runs as the gateway; `system.python3.*` is allowed to all of them unless an
administrator sets `-Dignition.python3.scriptingFunctions.allowed=false`, when each call raises an error saying so.
Every call to `exec`, `eval`, `callModule` and `callScript` writes a line to the audit log
(`logs/python3-audit-<date>.log` in the gateway folder).
