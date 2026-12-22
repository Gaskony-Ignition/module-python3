"""Gateway REST routes against a real gateway on a rig, including the refusals.

Phase "key" runs with the admin API key (ADMIN mode); phase "session" logs in through the
real gateway login page and calls the routes from the browser's own session.
"""
import json
import os

from playwright.sync_api import sync_playwright

import common as c
from common import API, BASE, check, http

K = True  # use the admin key


def ok(r):
    return r[0] == 200 and isinstance(r[1], dict) and r[1].get("success") is not False


def key_phase():
    # ---- refusals: no credentials, wrong credentials -------------------------------
    routes_get = ["version", "pool-stats", "health", "versions", "diagnostics", "metrics", "gateway-impact",
                  "metrics/script-metrics", "metrics/historical", "metrics/alerts", "monitoring/metrics",
                  "monitoring/circuit-breaker", "monitoring/alerts", "monitoring/prometheus", "logs",
                  "scripts/list", "scripts/available", "packages/catalog", "packages/status", "distributions",
                  "example"]
    for p in routes_get:
        s, _ = http("GET", API + "/" + p)
        check("GET %s without credentials is refused" % p, s in (401, 403), s)
    for p in ["exec", "eval", "call-module", "call-script", "check-syntax", "completions", "pool-size",
              "scripts/save", "packages/verify", "distributions/install", "distributions/uninstall"]:
        s, _ = http("POST", API + "/" + p, {"code": "result=1"})
        check("POST %s without credentials is refused" % p, s in (401, 403), s)
    s, _ = http("POST", BASE + "/auth/session", {"client_id": "x"})
    check("POST /auth/session without a login is refused", s in (401, 403), s)
    s, _ = http("POST", API + "/exec", {"code": "result=1"}, key="not-the-key-" + "x" * 70)
    check("exec with a wrong Bearer key is refused", s in (401, 403) or (s == 200 and _.get("success") is False), (s, _))
    s, _ = http("GET", API + "/version", key="wrong")
    check("GET version with a wrong Bearer key is refused", s in (401, 403), s)

    # ---- removed shell routes --------------------------------------------------------
    for p in ["shell-exec", "shell-interactive", "shell-interactive/start", "shell-interactive/input"]:
        for m in ("GET", "POST"):
            s, _ = http(m, API + "/" + p, {"command": "id"}, key=K)
            check("removed route %s %s is 404" % (m, p), s == 404, s)

    # ---- execution ---------------------------------------------------------------------
    r = http("POST", API + "/exec", {"code": "print('hi')\nresult = 6*7"}, key=K)
    check("POST exec runs code and returns result and output",
          ok(r) and r[1]["result"].startswith("42") and "hi" in (r[1].get("output") or ""), r)
    r = http("POST", API + "/exec", {"code": "result = n + 1", "variables": {"n": 4}}, key=K)
    check("POST exec passes variables", ok(r) and r[1]["result"].startswith("5"), r)
    r = http("POST", API + "/exec", {"code": "x = "}, key=K)
    check("POST exec reports a syntax error", r[1].get("success") is False and "SyntaxError" in r[1].get("error", ""), r)
    r = http("POST", API + "/exec", {"code": ""}, key=K)
    check("POST exec refuses empty code", r[1].get("success") is False, r)
    r = http("POST", API + "/eval", {"expression": "a*2", "variables": {"a": 21}}, key=K)
    check("POST eval evaluates an expression", ok(r) and r[1]["result"].startswith("42"), r)
    r = http("POST", API + "/eval", {"expression": ""}, key=K)
    check("POST eval refuses an empty expression", r[1].get("success") is False, r)
    r = http("POST", API + "/call-module", {"module": "math", "function": "sqrt", "args": [16]}, key=K)
    check("POST call-module calls math.sqrt", ok(r) and r[1]["result"].startswith("4"), r)
    r = http("POST", API + "/call-module", {"module": "math", "function": "nope", "args": []}, key=K)
    check("POST call-module reports a missing function", r[1].get("success") is False, r)
    r = http("POST", API + "/check-syntax", {"code": "def f(:\n  pass"}, key=K)
    check("POST check-syntax reports the error line", ok(r) and len(r[1]["errors"]) >= 1 and r[1]["errors"][0]["line"] == 1, r)
    r = http("POST", API + "/check-syntax", {"code": "x = 1"}, key=K)
    check("POST check-syntax is clean for valid code", ok(r) and r[1]["errors"] == [], r)
    r = http("POST", API + "/completions", {"code": "import os\nos.pa", "line": 2, "column": 5}, key=K)
    texts = [x["text"] for x in r[1].get("completions", [])] if ok(r) else []
    check("POST completions offers os.path", "path" in texts, r)
    r = http("GET", API + "/example", key=K)
    check("GET example runs the built-in example", ok(r) and "Python 3 is working" in r[1]["result"], r)

    # ---- scripts ---------------------------------------------------------------------------
    name = "livecov_a"
    http("POST", API + "/scripts/delete/" + name, key=K)
    r = http("POST", API + "/scripts/save", {"name": name, "code": "result = 7*6", "description": "d", "folderPath": "livecov"}, key=K)
    check("POST scripts/save saves a script", ok(r) and r[1]["script"]["name"] == name, r)
    code, out = c.rig_sh("cat /usr/local/bin/ignition/data/python3-integration/scripts/livecov/%s.py" % name)
    check("saved script landed as a .py file on the gateway", "result = 7*6" in out, out)
    r = http("GET", API + "/scripts/load/" + name, key=K)
    check("GET scripts/load returns the code", ok(r) and r[1]["script"]["code"] == "result = 7*6", r)
    r = http("GET", API + "/scripts/load/does_not_exist", key=K)
    check("GET scripts/load of a missing script fails", r[1].get("success") is False, r)
    r = http("GET", API + "/scripts/list", key=K)
    check("GET scripts/list lists it", ok(r) and any(x["name"] == name for x in r[1]["scripts"]), r)
    r = http("GET", API + "/scripts/available", key=K)
    check("GET scripts/available gives its path", ok(r) and any(x["path"] == "livecov/" + name for x in r[1]["scripts"]), r)
    r = http("POST", API + "/call-script", {"scriptPath": "livecov/" + name, "args": []}, key=K)
    check("POST call-script runs the saved script", ok(r) and r[1]["result"].startswith("42"), r)
    r = http("POST", API + "/call-script", {"scriptPath": "livecov/missing"}, key=K)
    check("POST call-script of a missing script fails", r[1].get("success") is False, r)
    r = http("POST", API + "/scripts/delete/" + name, key=K)
    check("POST scripts/delete deletes it", ok(r), r)
    code, out = c.rig_sh("ls /usr/local/bin/ignition/data/python3-integration/scripts/livecov/ 2>&1")
    check("deleted script's file is gone from the gateway", name + ".py" not in out, out)
    r = http("GET", API + "/scripts/load/" + name, key=K)
    check("deleted script no longer loads", r[1].get("success") is False, r)

    # ---- monitoring --------------------------------------------------------------------------
    r = http("GET", API + "/version", key=K)
    check("GET version reports module and python versions", ok(r) and r[1]["moduleVersion"] and r[1]["pythonVersion"].startswith("3."), r)
    r = http("GET", API + "/pool-stats", key=K)
    check("GET pool-stats counts the pool", r[0] == 200 and r[1]["poolSize"] >= 1 and r[1]["healthy"] >= 1, r)
    r = http("GET", API + "/health", key=K)
    check("GET health is HEALTHY", r[0] == 200 and r[1]["status"] == "HEALTHY", r)
    r = http("GET", API + "/versions", key=K)
    check("GET versions lists the default version", ok(r) and r[1]["default"] in r[1]["versions"], r)
    r = http("GET", API + "/diagnostics", key=K)
    check("GET diagnostics has pool and distribution info", r[0] == 200 and "poolStats" in r[1] and "distributionInfo" in r[1], r)
    http("POST", API + "/exec", {"code": "result=1"}, key=K)
    r = http("GET", API + "/metrics", key=K)
    check("GET metrics counts executions", r[0] == 200 and r[1]["total_executions"] >= 1, r)
    r = http("GET", API + "/gateway-impact", key=K)
    check("GET gateway-impact has an impact level", r[0] == 200 and r[1].get("impactLevel") in ("LOW", "MEDIUM", "HIGH", "CRITICAL"), r)
    for p, field in [("metrics/script-metrics", "script_metrics"), ("metrics/historical", "historical_metrics"),
                     ("metrics/alerts", "alerts")]:
        r = http("GET", API + "/" + p, key=K)
        check("GET %s answers" % p, ok(r) and field in r[1], r)
    r = http("GET", API + "/monitoring/metrics", key=K)
    check("GET monitoring/metrics counts borrows", ok(r) and r[1]["totalBorrows"] >= 1, r)
    r = http("GET", API + "/monitoring/circuit-breaker", key=K)
    check("GET monitoring/circuit-breaker is CLOSED", ok(r) and r[1]["state"] == "CLOSED", r)
    r = http("GET", API + "/monitoring/alerts", key=K)
    check("GET monitoring/alerts answers", ok(r) and "totalAlerts" in r[1], r)
    s, text, hdrs = http("GET", API + "/monitoring/prometheus", key=K, raw=True)
    check("GET monitoring/prometheus is Prometheus text",
          s == 200 and "python3_pool_size_total" in text and hdrs.get("Content-Type", "").startswith("text/plain"), (s, text[:80]))
    r = http("GET", API + "/logs", key=K)
    check("GET logs returns module log entries", ok(r) and len(r[1]["entries"]) > 0, r)
    r = http("POST", API + "/pool-size", {"size": 4}, key=K)
    check("POST pool-size resizes", ok(r) and r[1]["poolSize"] == 4, r)
    r = http("GET", API + "/pool-stats", key=K)
    check("pool-stats shows the new size", r[1]["poolSize"] == 4, r)
    r = http("POST", API + "/pool-size", {"size": 3}, key=K)
    check("POST pool-size restores", ok(r) and r[1]["poolSize"] == 3, r)
    r = http("POST", API + "/pool-size", {}, key=K)
    check("POST pool-size without a size is refused", r[0] == 400, r)

    # ---- packages -------------------------------------------------------------------------------
    r = http("GET", API + "/packages/catalog", key=K)
    check("GET packages/catalog lists jedi", ok(r) and "jedi" in r[1]["packages"], r)
    r = http("GET", API + "/packages/status", key=K)
    check("GET packages/status answers", ok(r) and "installed" in r[1], r)
    r = http("POST", API + "/packages/install/jedi", key=K, body={})
    check("POST packages/install installs a catalog package", ok(r), r)
    r = http("GET", API + "/packages/status", key=K)
    check("status lists jedi as installed", "jedi" in json.dumps(r[1].get("installed")), r)
    r = http("POST", API + "/exec", {"code": "import jedi\nresult = jedi.__name__"}, key=K)
    check("installed package imports in exec", ok(r) and "jedi" in r[1]["result"], r)
    r = http("POST", API + "/packages/verify", {}, key=K)
    check("POST packages/verify answers", r[0] == 200 and isinstance(r[1], dict), r)
    r = http("POST", API + "/packages/uninstall/jedi", key=K, body={})
    check("POST packages/uninstall removes it", ok(r), r)
    r = http("GET", API + "/packages/status", key=K)
    check("status no longer lists jedi", "jedi" not in json.dumps(r[1].get("installed")), r)
    r = http("GET", API + "/packages/search-pypi?q=requests", key=K)
    check("GET packages/search-pypi finds requests", ok(r) and any(x["name"].lower() == "requests" for x in r[1]["results"]), r)
    r = http("GET", API + "/packages/pypi-info/requests", key=K)
    check("GET packages/pypi-info gives versions", r[0] == 200 and "requests" in json.dumps(r[1]).lower(), r)

    # ---- distributions ---------------------------------------------------------------------------
    r = http("GET", API + "/distributions", key=K)
    check("GET distributions lists versions", r[0] == 200 and len(r[1]["distributions"]) >= 3, r)
    r = http("POST", API + "/distributions/install", {"version": "3.12"}, key=K)
    check("POST distributions/install installs 3.12", ok(r), r)
    r = http("GET", API + "/distributions", key=K)
    check("3.12 now reported installed", any(d["version"] == "3.12" and d["installed"] for d in r[1]["distributions"]), r)
    code, out = c.rig_sh("ls /usr/local/bin/ignition/data/python3-integration/distributions /usr/local/bin/ignition/data/python3-integration 2>&1 | head -20")
    check("3.12 files exist on the gateway", "3.12" in out, out)
    r = http("POST", API + "/distributions/uninstall", {"version": "3.12"}, key=K)
    check("POST distributions/uninstall removes 3.12", ok(r), r)
    r = http("GET", API + "/distributions", key=K)
    check("3.12 no longer installed", not any(d["version"] == "3.12" and d["installed"] for d in r[1]["distributions"]), r)


def session_phase():
    with sync_playwright() as p:
        b = p.chromium.launch()
        pg = b.new_context().new_page()
        c.gateway_login(pg)
        f = lambda m, path, body=None, h=None: c.page_fetch(pg, m, path, body, h)
        r = f("GET", API + "/version")
        check("session: GET version works from a logged-in browser", r["status"] == 200 and r["json"].get("moduleVersion"), r)
        r = f("POST", API + "/exec", {"code": "result=1"})
        check("session: exec without the API token is refused", r["json"] and r["json"].get("success") is False, r)
        r = f("POST", BASE + "/auth/session", {"client_id": "live"})
        check("session: POST auth/session issues tokens to an Administrator",
              r["json"] and r["json"].get("security_mode") == "DESIGNER_ADMIN" and r["json"].get("api_token") and r["json"].get("token"), r)
        csrf, api_tok = r["json"]["token"], r["json"]["api_token"]
        r = f("POST", API + "/exec", {"code": "result = 2+2"}, {"Authorization": "Bearer " + api_tok})
        check("session: exec with the issued api_token works", r["json"] and r["json"].get("success") and r["json"]["result"].startswith("4"), r)
        # CSRF: cookie session, no Bearer
        name = "livecov_csrf"
        r = f("POST", API + "/scripts/save", {"name": name, "code": "result=1"})
        check("session: scripts/save without X-CSRF-Token is refused", r["json"] and r["json"].get("success") is False
              and "CSRF" in json.dumps(r["json"]), r)
        r = f("POST", API + "/scripts/save", {"name": name, "code": "result=1"}, {"X-CSRF-Token": "wrong"})
        check("session: scripts/save with a wrong X-CSRF-Token is refused", r["json"] and r["json"].get("success") is False, r)
        r = f("POST", API + "/scripts/save", {"name": name, "code": "result=1"}, {"X-CSRF-Token": csrf})
        check("session: scripts/save with the right X-CSRF-Token works", r["json"] and r["json"].get("success") is True, r)
        r = f("POST", API + "/scripts/delete/" + name, None, {"X-CSRF-Token": "wrong"})
        check("session: scripts/delete with a wrong token is refused", r["json"] and r["json"].get("success") is False, r)
        r = f("POST", API + "/scripts/delete/" + name, None, {"X-CSRF-Token": csrf})
        check("session: scripts/delete with the right token works", r["json"] and r["json"].get("success") is True, r)
        # ---- a signed-in user with no Designer/Administrator role ------------------------------
        import secrets
        pw = secrets.token_urlsafe(12) + "aA1!"
        uname = "py3viewer"
        c.create_user(pg, uname, pw)
        pg2 = b.new_context().new_page()
        try:
            c.gateway_login(pg2, uname, pw)
            r = c.page_fetch(pg2, "POST", BASE + "/auth/session", {"client_id": "live"})
            check("roles: POST auth/session refuses a user with no Designer/Administrator role",
                  r["json"] and r["json"].get("success") is False and "Forbidden" in r["json"].get("error", "")
                  and not r["json"].get("api_token"), r)
            r = c.page_fetch(pg2, "POST", API + "/exec", {"code": "result=1"})
            check("roles: that user cannot execute code", r["json"] and r["json"].get("success") is False, r)
        finally:
            c.delete_user(pg, uname)
        b.close()


if __name__ == "__main__":
    phase = os.environ.get("PY3_PHASE", "all")
    if phase in ("all", "key"):
        key_phase()
    if phase in ("all", "session"):
        session_phase()
    c.finish()
