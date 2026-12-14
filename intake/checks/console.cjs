// Exercise authenticated UI and real server persistence, with or without Ollama.
// Only synthetic cases on a dedicated local test instance.
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const fs = require('node:fs/promises');
const path = require('node:path');

async function run() {
  const port = Number(process.env.SERVER_PORT || 8080);
  assert(Number.isInteger(port) && port > 0 && port <= 65535);
  assert(process.env.TIMBRE_PASSWORD, 'Set TIMBRE_PASSWORD for this isolated test server.');
  const origin = 'http://127.0.0.1:' + port;
  const dir = path.resolve('target/console');
  await fs.mkdir(dir,{recursive:true});
  const browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH || undefined});
  try {
    const page = await browser.newPage({viewport:{width:390,height:844},reducedMotion:'reduce'});
    page.setDefaultTimeout(12000);
    const errors = [];
    page.on('pageerror',err=>errors.push(err.name));
    page.on('console',msg=>{if (msg.type()==='error' && /Content Security Policy/i.test(msg.text())) errors.push('CSP');});
    const by = id=>page.locator('#'+id);
    const checkWidth = async () => {
      await page.evaluate(()=>document.fonts.ready.then(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(()=>resolve())))));
      const [inner,scroll] = await page.evaluate(()=>[innerWidth,document.documentElement.scrollWidth]);
      if(scroll>inner) console.log(await page.evaluate(()=>[...document.body.querySelectorAll('*')].filter(el=>el.getBoundingClientRect().right>innerWidth+1).slice(0,12).map(el=>[el.tagName,el.className,el.getBoundingClientRect().right])));
      assert.equal(inner,scroll,'Horizontal overflow at '+inner+' pixels');
    };
    await page.goto(origin+'/');
    await page.waitForURL(origin+'/login**');
    await page.locator('input[name=password]').fill(process.env.TIMBRE_PASSWORD);
    await page.locator('form button[type=submit],form button:not([type])').first().click();
    if (process.env.TIMBRE_CHECK_BROWSER === 'true') {
      await by('evaluate').waitFor();
      await page.waitForFunction(()=>!document.querySelector('#evaluate').disabled);
    } else {
      await by('norwegian').click();
    }
    const response = page.waitForResponse(r=>r.url()===origin+'/api/draft',{timeout:75000});
    await by('draft').press('Enter');
    const ticket = await (await response).json();
    await page.waitForFunction(()=>document.activeElement.id==='notice');
    assert.equal(await by('review').isVisible(),true);
    assert.equal(await by('stages').locator('li[data-status]').count(),4);
    assert((await by('reference').innerText()).includes(ticket.id));
    assert.equal(await by('evaluate').isDisabled(),true);
    assert.equal(await by('checked').isChecked(),false);
    await by('people').fill('4');
    await by('stepFree').selectOption('true');
    await by('start').selectOption('10:00');
    await by('checked').check();
    await by('duration').selectOption('90');
    assert.equal(await by('checked').isChecked(),false);
    for (const width of [320,390,1366]) {
      await page.setViewportSize({width,height:860});
      await checkWidth();
      await page.screenshot({path:path.join(dir,'intake-'+width+'.png'),fullPage:true});
    }
    await by('checked').press('Space');
    assert.equal(await by('checked').isChecked(),true);
    const creation = page.waitForResponse(r=>r.url()===origin+'/api/workspace/cases' && r.request().method()==='POST');
    await by('save').press('Enter');
    assert.equal((await creation).ok(),true);
    await page.waitForURL(origin+'/workspace/index.html#/case/*');
    const savedId = page.url().split('/').pop();
    const persisted = await page.request.get(origin+'/api/workspace/cases/'+savedId);
    assert.equal(persisted.status(),200);
    const record = await persisted.json();
    assert.equal(record.id,savedId);
    assert.equal(record.status,'REQUESTED');
    assert.equal(record.source,ticket.candidate?'spring-ai':'manual');
    assert.equal(record.durationMinutes,90);
    await page.waitForURL(origin+'/workspace/index.html#/case/'+record.id);
    await page.locator('.case-head').waitFor();
    assert.equal(await page.evaluate(()=>document.activeElement.id),'main');
    await page.reload();
    await page.locator('.case-head').waitFor();
    assert.match(await page.locator('.case-head').innerText(),/Fjord ensemble/i);
    await page.setViewportSize({width:320,height:740});
    await page.screenshot({path:path.join(dir,'case-320.png'),fullPage:true});
    await checkWidth();
    await page.locator('.console-link').click();
    await page.waitForFunction(()=>document.querySelector('#runs')?.textContent==='1');
    await by('logout').click();
    await page.waitForURL(origin+'/login?logout**');
    assert.equal((await page.request.get(origin+'/api/observability')).status(),401);
    assert.deepEqual(errors,[]);
    console.log('Passed sign-in, trace, review invalidation, staff handoff, reload and sign-out at three viewport widths.');
  } finally { await browser.close(); }
}
run().catch(error=>{console.error(error);process.exitCode=1;});
