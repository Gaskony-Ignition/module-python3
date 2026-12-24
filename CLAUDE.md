# CLAUDE.md — Python 3 Integration Module

Module-specific facts only. Shared standards live in `../CLAUDE.md`; procedures
(building, versioning, testing, releasing, security, SDK patterns) live in the shared
skills under `../.claude/skills/` — load the relevant skill before those tasks.

## What this module is

**Read `docs/PROJECT_CHARTER.md` first** — it is the authoritative statement of
purpose, definition of done, maintenance policy, and the permanent won't-do list.
A release is justified only by the charter's Maintenance Policy.

Bridges Ignition's Jython 2.7 to real Python 3 via a pool of warm subprocesses.
Exposes `system.python3.*` scripting functions, a REST API, a Gateway Web UI (React),
a Designer IDE / Script Console (Java Swing), and `system.python3.*` in the Designer and Vision client scopes (module RPC, `Python3ClientFunctions`).

- **Module ID**: `com.gaskony.python3`
- **Scopes**: Common (GCD) + Gateway + Designer + Client (Vision, `client/`), plus `web-ui/` React bundle
- **Version**: single source of truth is `version = "..."` in `build.gradle.kts`,
  propagated by `syncVersion`; never edit the propagated copies by hand.

## Architecture in one paragraph

`GatewayHook` starts a `Python3ProcessPool` (default 3, max 20 warm processes).
Each `Python3Executor` owns one subprocess and speaks **line-based JSON** over
stdin/stdout (`python_bridge.py` is the Python side, extracted from resources at
runtime). Executors are borrowed/returned via a `BlockingQueue` — always return in
a `finally` block. A health checker thread runs every 30 s. A dedicated daemon
thread drains each subprocess's **stderr** — do not remove it, or an unread
stderr pipe buffer fills and deadlocks the subprocess.

## Layout and single-source-of-truth files

| Path | Contents |
| ---- | -------- |
| `common/.../ApiEndpoints.java` | ALL REST route path constants |
| `common/.../JsonFields.java` | ALL JSON field name constants |
| `common/.../PoolConfig.java` | Pool sizes, timeouts, font sizes |
| `common/src/main/resources/version.properties` | Runtime version; must stay in `common` — it needs to be on the Gateway/Designer (GD) classpath |
| `gateway/.../Python3ProcessPool.java`, `Python3Executor.java` | Pool + subprocess protocol |
| `gateway/.../Python3RestEndpoints.java` + handler companions | REST API |
| `gateway/.../resources/python_bridge.py` | Python-side request handler |
| `designer/.../Python3ScriptConsole.java`, `managers/`, `navtree/`, `ui/` | Designer Script Console + Project Browser nodes |
| `web-ui/` | Gateway Web UI (React + TS, webpack UMD) |
| `docs/` | See `docs/README.md` for the index |
| `tests/` | Live suites: `node tests/run.js` runs a throwaway gateway in Docker and a real browser against it (see `docs/TESTING.md`) |

Build output: `build/Python3-{version}.modl`.

## Script storage

Saved scripts are **file-backed and gateway-global** (not Ignition project
resources): each is a `<Name>.py` (source of truth) + `<Name>.meta.json` sidecar
under `data/python3-integration/scripts/<folderPath>/`. A `WatchService` in
`Python3ScriptRepository` hot-reloads on any create/edit/delete (~1s, no module
restart). Hand-edited files load as written (filesystem write access is the trust
boundary; there is no script signing since 5.0.0) — to add scripts out-of-band,
just drop `.py` files into the folder tree.

## Module-specific gotchas

- **Never `print()` in `python_bridge.py`** — stdout is the JSON protocol; it breaks
  parsing. Requests/responses are single-line JSON; Python runs with `-u`.
- **Designer ↔ Gateway auth**: ALL Designer↔Gateway communication goes over the
  authenticated **module RPC** channel (`Python3Rpc` in common, `Python3RpcHandler`
  in gateway, `GatewayConnection.getRpcInterface` in designer); the RPC gate
  requires a Designer session (`requireDesignerSession`), except `scriptingCall`, which Vision clients reach
  (`@RpcDelegate.RunsOnClient`) and which `requireScriptingRole` gates. The REST API remains for
  the browser Web UI (Bearer token / session auth). The Designer has NO management
  surfaces — packages/versions/pool control are web-UI-only (charter §3); the
  Designer's diagnostics + environment views are read-only.
- **Swing theming**: all theming via `setBackground()`/`setForeground()` and
  `ModernTheme` constants — **never `UIManager.put()`** (it pollutes the whole
  Designer, not just this module's components). Use `Themeable`,
  `ComponentThemeHelper`, `BaseModuleDialog`; preference keys in `PreferenceKeys`.
- **Jython catches**: a Java exception is not caught by `except Exception:` in Jython 2.7; fixtures use a bare `except:`.
- **Gson**: gateway JSON uses Ignition's bundled Gson
  (`com.inductiveautomation.ignition.common.gson.*`) via `ApiResponse.success()/error()`.
- **Subprocesses**: terminate the pool in `shutdown()`; never `waitFor()` without a
  timeout.
- There is no in-process Python sandbox: OS isolation + the Administrator role
  gate are the security boundary. Don't add one — every approach is bypassable.

## Configuration (read in `GatewayHook.setup()`)

Python priority: `-Dignition.python3.venv` → `-Dignition.python3.path` / `IGNITION_PYTHON3_PATH` →
installed distributions → earlier download → download (default on, SHA-256 pinned) → system `python3`. Pool size: `-Dignition.python3.poolsize` (default 3).
Set via `wrapper.java.additional.N=` lines in `ignition.conf`.

## REST API

Base path `/data/python3integration/api/v1/` (Ignition 8.3 OpenAPI convention;
appears in `/openapi.json`). Routes are declared with `ApiEndpoints.ROUTE_*`
constants (`common/.../ApiEndpoints.java`) and mounted in
`Python3RestEndpoints.java` (35 routes). Groups: execute (`exec`, `eval`, `call-module`,
`call-script`, `check-syntax`, `completions`, `example`); scripts (`scripts/save|load|list|delete|available`); packages (`packages/catalog|status|install|
uninstall|verify|search-pypi|pypi-info`); versions (`versions`, `distributions`,
`distributions/install|uninstall`); monitoring (`version`, `status`, `pool-stats`, `pool-size`, `health`,
`diagnostics`, `metrics`, `metrics/script-metrics`, `gateway-impact`,
`monitoring/metrics`, `logs`); and `POST /data/python3integration/auth/session`.
Every route needs a gateway login (there is no API key since 5.0.0); the routes that change something check
Ignition roles (`RoleResolver`, names set by `ignition.python3.roles.author|admin`).
Details: `docs/REST_API.md`.

## Releases

1. Bump `version = "..."` in `build.gradle.kts` (only place — `syncVersion` runs
   during every build and propagates to README badge, web-ui/package.json,
   version.properties, the DesignerHook fallback, and this file).
2. Add a `CHANGELOG.md` entry (full history lives there, not here).
3. Update `docs/CODE_COVERAGE.md` only when its contents actually changed
   (tests added, features shipped); update `SECURITY.md` on security-relevant
   changes.
4. Build and release per the `creating-releases` skill.
