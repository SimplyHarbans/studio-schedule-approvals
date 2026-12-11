// Optional browser acceptance check. Use a running local instance with Ollama off.
const { chromium } = require('playwright');
const assert = require('node:assert/strict');
const fs = require('node:fs/promises');

async function run() {
  assert.ok(process.env.TIMBRE_PASSWORD, 'Set TIMBRE_PASSWORD in this shell.');
  const port = Number(process.env.SERVER_PORT || 8080);
  assert.ok(Number.isInteger(port) && port > 0 && port <= 65535);
  const browser = await chromium.launch({executablePath: process.env.CHROMIUM_PATH || undefined});
  try {
    const page = await browser.newPage({viewport: {width: 360, height: 800}});
    const click = action => page.locator('[data-act="' + action + '"]').click();
    const get = id => page.locator('#' + id);
    async function readDownload(handler) {
      const [download] = await Promise.all([page.waitForEvent('download'), handler()]);
      return JSON.parse(await fs.readFile(await download.path(), 'utf8'));
    }
    await page.goto('http://127.0.0.1:' + port + '/');
    await page.waitForURL('**/login');
    await page.locator('input[name=password]').fill(process.env.TIMBRE_PASSWORD);
    await page.getByRole('button', {name:'Sign in'}).click();
    await get('norwegian').click();
    await get('draft').click();
    await get('people').fill('4');
    await get('stepFree').selectOption('true');
    await get('start').selectOption('10:00');
    await get('checked').check();
    assert.deepEqual(await readDownload(() => get('download').click()), {
      schema: 'timbre.intake.v1', people: 4, start: '10:00', stepFree: true, source: 'manual'
    });
    await get('start').selectOption('13:00');
    assert.equal(await get('checked').isChecked(), false);
    await get('checked').check();
    await get('open').click();
    await page.waitForURL('**/desk/index.html');
    assert.equal(await get('time').inputValue(), '13:00');
    assert.equal(await get('people').inputValue(), '4');
    assert.equal(await get('access').inputValue(), 'yes');
    await page.locator('#review button').click();
    for (const action of ['approve','conflict','approve','lost']) await click(action);
    await page.reload();
    for (const action of ['recover','retry','stale']) await click(action);
    assert.match(await get('main').innerText(), /NOK 210 under/);
    await click('correct');
    await click('close');
    assert.match(await get('main').innerText(), /One booking and one checked invoice for NOK 540/);
    const receipt = await readDownload(() => click('export'));
    assert.equal(receipt.schema, 'timbre.case.v1');
    assert.equal(receipt.state.stage, 'closed');
    assert.equal(receipt.state.intake.start, '13:00');
    assert.equal(receipt.state.invoice.ore, 54000);
    await page.locator('#session a').click();
    await get('logout').click();
    await page.getByText('Signed out.', {exact:false}).waitFor();
    for (const key of ['timbre.draft.v1','timbre.rehearsal.v1']) {
      assert.equal(await page.evaluate(k => sessionStorage.getItem(k), key), null);
    }
    console.log('Passed sign-in, reviewed intake, conflict, recovery, billing, export and sign-out.');
  } finally {
    await browser.close();
  }
}
run().catch(error => { console.error(error); process.exitCode = 1; });
