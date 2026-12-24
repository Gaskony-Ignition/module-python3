// Helpers shared by the suites: a real gateway login in a real browser, then authenticated calls
// made from that browser's own session cookie (the same credentials the web UI uses).
const { chromium } = require('playwright');

const API = '/data/python3integration/api/v1';
const AUTH = '/data/python3integration/auth/session';

async function login(browser, url, password, user = 'admin') {
  const ctx = await browser.newContext({ viewport: { width: 1366, height: 640 } });
  const page = await ctx.newPage();
  await page.goto(`${url}/`, { waitUntil: 'load' });
  await page.getByText('Log In').first().click();
  // The form enables CONTINUE on key events, so type rather than fill.
  await page.locator("input.username-field").first().pressSequentially(user);
  await page.locator('.submit-button').click();
  const pw = page.locator("input.password-field").first();
  await pw.waitFor({ state: 'visible' });
  await pw.pressSequentially(password);
  await page.locator('.submit-button').click();
  await page.waitForURL((u) => !u.pathname.startsWith('/idp'), { timeout: 30000 });
  await page.waitForLoadState('load');
  return { ctx, page };
}

// fetch() from inside the logged-in page so the browser's cookies are used.
function pageFetch(page, method, path, body, headers) {
  return page.evaluate(async (a) => {
    const r = await fetch(a.path, {
      method: a.method, credentials: 'include',
      headers: Object.assign({ 'Content-Type': 'application/json' }, a.headers || {}),
      body: a.body === undefined ? undefined : JSON.stringify(a.body),
    });
    const text = await r.text();
    let json = null; try { json = JSON.parse(text); } catch (e) { /* not json */ }
    return { status: r.status, json, text: text.slice(0, 600) };
  }, { method, path, body, headers });
}

// Plain HTTP with no cookies (to prove refusals).
async function bare(url, method, path, body, headers) {
  const r = await fetch(url + path, {
    method, redirect: 'manual',
    headers: Object.assign({ 'Content-Type': 'application/json' }, headers || {}),
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await r.text();
  let json = null; try { json = JSON.parse(text); } catch (e) { /* not json */ }
  return { status: r.status, json, text: text.slice(0, 600) };
}

module.exports = { chromium, login, pageFetch, bare, API, AUTH };
