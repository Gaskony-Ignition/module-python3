# `system.python3.*`

Available in gateway-scope Jython (Perspective, tag-change, timer, startup, message-handler and other gateway
event scripts, and the gateway scope of a project script library), in the Designer's Script Console, and in
Vision client scripts. In the Designer and Vision client, `exec`, `eval`, `callModule` and `callScript` run on the
gateway over the module's authenticated channel and return the same values.

Numbers come back as floats (`42.0`), lists as lists, dicts as dicts, anything else as text.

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

Each execution may use `ignition.python3.max.cpu.seconds` of CPU (default 60) and the process may map
`ignition.python3.max.memory.mb` (default 2048); a script that exceeds the CPU allowance is killed and its process
replaced. Calls queue when every process in the pool is busy.

## Who can call

Every project script already runs as the gateway; `system.python3.*` is allowed to all of them unless an
administrator sets `-Dignition.python3.scriptingFunctions.allowed=false`, when each call raises an error saying so.
Every call to `exec`, `eval`, `callModule` and `callScript` writes a line to the audit log
(`logs/python3-audit-<date>.log` in the gateway folder).
