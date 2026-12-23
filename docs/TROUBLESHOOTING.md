# Troubleshooting

Start with the **Dashboard**: its first card says whether a Python was found, where, and how it was chosen. A red
box across the top of every page means it was not.

## "No Python is running"

The box says why. Common causes:

| It says | Do this |
| --- | --- |
| cannot reach github.com | The gateway has no outbound HTTPS. Install Python 3.8+ on the server and set `-Dignition.python3.path=/path/to/python3` in `ignition.conf`, or allow HTTPS to `github.com` (and `release-assets.githubusercontent.com`) and restart the module. |
| The configured Python path does not run as Python 3.8 or newer | Fix `ignition.python3.path` (or `IGNITION_PYTHON3_PATH`). |
| No Python pools could be initialized | The interpreter was found but its processes died on start. The gateway log, searched for `Python3Executor`, has the reason (often a memory cap: raise `ignition.python3.max.memory.mb`). |

The module list shows "Running" because the module itself loaded; the Python pool is separate.

## "You are signed in, but your account has none of the Ignition roles needed"

Your gateway user lacks every role named in the message. Add one of them to the user, or name the roles you do
have: `-Dignition.python3.roles.author=YourRole` (and `.admin` for the pool size).

## Completions do nothing

They come from Jedi, installed in the background after first start. Check **Packages**; install `jedi` if it is
missing.

## Package search shows an error

Search needs outbound HTTPS to `pypi.org`. The first search downloads PyPI's list of project names (about 10 MB)
and keeps it for a week in `data/python3-integration/pypi-project-names.txt`.

## "No Python pool available for version ..."

That Python is not installed or its pool is not running. Install it on **Python Versions** (it starts at once), or
call without a version to use the default.

## A script died after running a long time

An execution that uses more than `ignition.python3.max.cpu.seconds` of CPU is killed. Raise it, or move the work
out of the gateway.

## Where the logs are

The gateway's own log, filtered to `Python3`, or the **Logs** page. Execution records are in
`logs/python3-audit-<date>.log`.
