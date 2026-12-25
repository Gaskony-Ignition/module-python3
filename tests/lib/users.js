// Creating gateway users and roles through the gateway's own web pages (the only way a real
// administrator does it), so the permission suites can log in as someone who lacks a role.
async function openManage(page, url) {
  await page.goto(`${url}/app/platform/security/user-sources`, { waitUntil: 'load' });
  const row = page.locator('.ia-data-grid-row').filter({ has: page.locator('text=/^default$/') });
  await row.getByLabel('show-more-button').click();
  await page.locator("li[data-label='Manage Users']").click();
  await page.getByText('Users', { exact: true }).first().waitFor();
}

async function createRole(page, url, role) {
  await openManage(page, url);
  await page.getByText('Roles', { exact: true }).click();
  await page.getByRole('button', { name: /Create Role/ }).click();
  await page.locator('#role-name-input').pressSequentially(role);
  await page.getByRole('button', { name: 'Create Role', exact: true }).last().click();
  await page.locator('.ia-data-grid-row').filter({ hasText: role }).first().waitFor();
}

// The role, created unless the gateway already has it (suites that run alone or after another suite made it).
async function ensureRole(page, url, role) {
  await openManage(page, url);
  await page.getByText('Roles', { exact: true }).click();
  await page.locator('.ia-data-grid-row').first().waitFor();
  const have = await page.locator('.ia-data-grid-row').filter({ has: page.getByText(role, { exact: true }) }).count();
  if (!have) await createRole(page, url, role);
}

async function createUser(page, url, username, password, roles = []) {
  await openManage(page, url);
  await page.getByRole('button', { name: 'Create User', exact: true }).click();
  await page.locator('#username-input').pressSequentially(username);
  await page.locator('#password-input').pressSequentially(password);
  await page.locator('#confirm-password-input').pressSequentially(password);
  await page.getByRole('button', { name: 'Create User', exact: true }).last().click();
  await page.locator('.ia-data-grid-row').filter({ hasText: username }).first().waitFor();
  if (roles.length) {
    // Roles are assigned on their own page, not in the create dialog.
    const row = page.locator('.ia-data-grid-row').filter({ hasText: username }).first();
    await row.getByLabel('show-more-button').click();
    await page.locator("li[data-label='Assign Roles']").click();
    // the roles to tick are in the dialog's #groups-input-group; the users grid behind it may show the same role name
    for (const r of roles) await page.locator('#groups-input-group').getByText(r, { exact: true }).click();
    await page.getByRole('button', { name: 'Save Changes' }).click();
    await page.getByText('Edit ' + username).waitFor({ state: 'detached' });
  }
}

module.exports = { createRole, ensureRole, createUser };
