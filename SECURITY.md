# Security

## Read this first

- **Anyone who can edit a project, and anyone who holds the allowed role, can run any code as the gateway's
  operating-system user.** `system.python3.exec` is an arbitrary Python 3 interpreter on the gateway server. Python
  can read the gateway's files, open network connections and start programs.
- **There is no sandbox.** Earlier versions had a module allow-list; it could be bypassed and was removed. The
  boundary is who may author scripts: Ignition project access (Designer) and the roles below. Treat the Python
  processes like the gateway itself, and run the gateway as an unprivileged user in a container or VM sized for
  what that user can reach.
- **By default the gateway downloads executables from the internet.** With no Python configured, the module
  downloads a Python build from `github.com` (python-build-standalone) and checks it against a SHA-256 built into
  the module. Installing a package (**Packages**) runs `pip`, which downloads from `pypi.org` and may run the
  package's own build code. Searching PyPI downloads PyPI's project list. To stop the Python download set
  `-Dignition.python3.autodownload=false` and install Python yourself.

## Who may do what

The gateway web page and its routes need a signed-in gateway user. Within that:

| Action | Roles needed |
| --- | --- |
| Run code, save, delete and call scripts, install packages and Pythons | one of `ignition.python3.roles.author` (default `Administrator`, `Designer`), or an administrator role |
| Change the pool size | one of `ignition.python3.roles.admin` (default `Administrator`) |
| Call `system.python3.*` from gateway Jython (a project script) | none: the script already runs on the gateway; `-Dignition.python3.scriptingFunctions.allowed=false` switches it off |
| Call `system.python3.*` from the Designer Script Console | a Designer session (run on the real 8.3.10 Designer by `tests/designer.js`) |
| `exec`, `eval`, `callModule` from a Vision client script | one of `ignition.python3.roles.client.exec` (default: the author roles). The gateway checks this on every call (run as an administrator in a real Vision client by `tests/vision.js`; a user without the role is unit-tested only) |
| `callScript` from a Vision client script | one of `ignition.python3.roles.client.script`; default: any signed-in user, so saved scripts that a project calls keep working in a Vision client |
| Any `system.python3.*` call from a client session with no signed-in user | refused, before the role lists are read (`RpcRoleGateTest.aVisionSessionWithNoSignedInUserIsRefusedEverything`). Ignition 8.3.10 itself issues a Vision session only at a successful sign-in and removes it at sign-out, so `tests/vision.js` checks live that a client at its login window, or after signing out, has no session the RPC route accepts |
| Save or delete a script from the Designer | an author role, as for the web page (run as an administrator on the real Designer; a user without the role is unit-tested only) |
| Designer Script Console and Project Browser | a Designer login |

`callModule` is arbitrary code (`callModule("os", "system", [...])`), so unlike `callScript` it is not open to every user.

Of the module's RPC methods only `scriptingCall` (what `system.python3.*` uses) is open to a Vision client session at
Ignition's RPC router (`@RpcDelegate.RunsOnClient(clientPermissionId = "unrestricted")`), so that the call reaches the role
check above; every other RPC method stays Designer-only (`RpcRoleGateTest.onlyScriptingCallIsOpenToVisionClientsAtTheRouter`).

Setting the role names lets a gateway whose identity provider calls its roles something else grant access.
A signed-in user without the role is refused with a message naming the roles that would work.

A session token from `/auth/session` stays valid for up to 8 hours, even if the user's role is removed in that time
(the gateway re-reads roles when a token is issued and for the routes that change something, but not for every other request).

There is no API key. Since 5.0.0 nothing outside a logged-in gateway session or a Designer session can run code
through the module. Remote automation has to log in to the gateway like a person.

## Injection

The real risk from inside is injection, as with SQL: never pass text a user typed (a Perspective text field, a tag
value from outside) into `exec` or `eval`. Save a script and give the input to `callScript` as an argument.

## What is logged

Each execution through `exec`, `eval`, `callModule` or `callScript` appends one JSON object per line to
`logs/python3-audit-<date>.log`: time, user (for Designer and Vision client calls; "no user" for gateway scripts), address, a SHA-256 of
the code, whether it succeeded, how long it took, and the error. That file holds a hash, not the code; a call made
through the REST API (the web page) also writes the code to the gateway log at INFO level.

## Reporting a problem

Report it privately: private vulnerability reporting is on for this repository. On its GitHub **Security** tab choose
**Report a vulnerability**, or go straight to
<https://github.com/Gaskony-Ignition/module-python3/security/advisories/new>. This is independent software with no
guaranteed support (see [NOTICE.md](NOTICE.md)).
