# REST API

Base path `/data/python3integration/api/v1/`; the session route is `/data/python3integration/auth/session`.
These routes exist for the gateway web page. Every one needs a signed-in gateway user; there is no API key, and a
request with none gets `401`. A caller that is signed in but lacks the role gets `403` and
`{"success": false, "error": "..."}` naming the roles that would work.

From a script or another tool, sign in to the gateway the way a browser does, then `POST /auth/session` with
`{"client_id": "my-tool"}`; the answer has `token` (send as `X-CSRF-Token` on every `POST`) and `api_token` (send as
`Authorization: Bearer <api_token>`). Both are valid for 8 hours. The routes marked "author" need the Bearer token.

A save, load or delete that would collide with or is ambiguous between scripts answers `409` with a plain message.

A request the gateway refuses as invalid (a bad name, empty code, a script to move that is not there) is `400`; a name clash or an ambiguous name is `409`; a missing role is `403`; each with `{"success": false, "error": "..."}`. The run routes (`exec`, `eval`, `call-module`, `call-script`, `check-syntax`, `example`) allow 100 runs a minute per signed-in user (per remote address for a caller with no gateway session); the 101st is `429` with a `Retry-After` header giving the seconds until that user's minute ends. Other failures are `200` with the same body.

## Run code (author)

| Route | Body | Returns |
| --- | --- | --- |
| `POST /exec` | `code`, `variables`, `version` | `result`, `output`, `executionTimeMs` |
| `POST /eval` | `expression`, `variables`, `version` | `result` |
| `POST /call-module` | `module`, `function`, `args`, `kwargs` | `result` |
| `POST /call-script` | `scriptPath`, `args`, `kwargs`, `version` | `result` |
| `POST /check-syntax` | `code` | `errors: [{line, column, message}]` |
| `POST /completions` | `code`, `line`, `column` | `completions` (needs Jedi) |
| `GET /example` | | runs a small built-in script |

## Saved scripts

| Route | Notes |
| --- | --- |
| `POST /scripts/save` | `name`, `code`, `description`, `folderPath`, `pythonVersion`, `expectedHash` (the `hash` that `GET /scripts/load` returned: if the script's code is no longer that, or the script is gone, the answer is `409` and nothing is written), `createOnly` (`true` for a new script: if anything is already at that folder and name, in any case, the answer is `409` and nothing changes; the check and the write are one step, so two callers cannot both create it), and `previousPath` (`Folder/Name`) when the script is being moved or renamed. Folder names are matched without regard to case: a save that names `alpha` where `Alpha` exists writes into `Alpha`; only a rename that names its source (`previousPath`) changes a folder's case. Author role. A save replaces only the script at that folder and name; a name that differs from an existing one only by case in the same folder is refused with `409`, unless `previousPath` names that same script: that is a case-only rename (`report` to `Report`), which is allowed and leaves one script with the new case on disk |
| `GET /scripts/list`, `GET /scripts/available` | |
| `GET /scripts/load/{name}?folder=` | `folder` is the script's folder (empty: the top level). Without it a bare name finds the top-level script, else the only one of that name; if several folders have one, `409` says to give the folder |
| `POST /scripts/delete/{name}?folder=` | Author role; same rule |

## Packages and Pythons

| Route | Notes |
| --- | --- |
| `GET /packages/catalog`, `GET /packages/status` | |
| `POST /packages/install/{name}`, `POST /packages/uninstall/{name}`, `POST /packages/verify` | install and uninstall: author |
| `GET /packages/search-pypi?q=` | Needs outbound HTTPS to pypi.org |
| `GET /packages/pypi-info/{name}` | |
| `GET /distributions` | Pythons that can be installed on this platform, and which are |
| `POST /distributions/install`, `POST /distributions/uninstall` | `{"version": "3.12"}`; author. The default version cannot be uninstalled |

## Status and monitoring

| Route | Returns |
| --- | --- |
| `GET /status` | `state` (`ready`, `starting`, `failed`), `pythonFound`, `pythonPath`, `source`, and when failed `reason` and `fix` |
| `GET /health`, `GET /version`, `GET /versions` | |
| `GET /pool-stats`; `POST /pool-size` `{"size": n}` (1 to 20) | pool size: administrator role |
| `GET /diagnostics` also lists `scriptWarnings`: two script files in one folder that differ only by case (one is hidden). `GET /diagnostics`, `/metrics`, `/gateway-impact`, `/metrics/script-metrics`, `/monitoring/metrics` | |
| `GET /logs` | Recent module log lines |

Removed in 5.0.0: `/monitoring/prometheus`, `/monitoring/circuit-breaker`, `/monitoring/alerts`,
`/metrics/alerts`, `/metrics/historical`, and the admin key.
