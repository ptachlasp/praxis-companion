// Quick add in Chrome at phone size (light and dark), with a stand-in for the app's bridge. 0.2.0: the
// page runs Praxis's own Quick add window, so this checks what the app adds and that it all fits.
// Shots go to web/shots/.   node web/test-quickadd.cjs   (needs playwright; CHROME=/path/to/chrome)
const path = require('path');
const fs = require('fs');
const { chromium } = require(require.resolve('playwright', { paths: [process.env.PLAYWRIGHT_DIR || process.cwd(), process.cwd()] }));
const page = 'file://' + path.join(__dirname, '../app/src/main/assets/quickadd.html');
const shots = path.join(__dirname, 'shots');
fs.mkdirSync(shots, { recursive: true });
let failures = 0;
const check = (label, ok, extra = '') => { console.log(`${ok ? 'ok  ' : 'FAIL'} ${label}${!ok && extra ? ' — ' + extra : ''}`); if (!ok) failures++; };
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
const DATA = { projects: [{ short: 'Kitchen', shorts: ['Kitchen'], title: 'Kitchen refit', colour: 'blue' }, { short: 'Fair', shorts: ['Fair'], title: 'Summer fair', colour: 'yellow' }], settings: { weekStart: 1, clock12: false, monthFirst: false, remindTime: '08:00', linkDates: false } };

async function run(b, scheme) {
  const say = (l, ok, x) => check(`${scheme}: ${l}`, ok, x);
  const ctx = await b.newContext({ viewport: { width: 390, height: 780 }, colorScheme: scheme, hasTouch: true, isMobile: true });
  // Tuesday 1 December 2026, 09:30.
  const open = async (data = DATA, error = '') => {
    const p = await ctx.newPage();
    p.on('pageerror', (e) => { console.log('PAGE ERROR', e.stack); failures++; });
    await p.clock.setFixedTime(new Date(2026, 11, 1, 9, 30));
    await p.addInitScript(([d, err]) => {
      window.__added = [];
      window.Android = { data: () => JSON.stringify(d), add: (j) => { if (err) return err; window.__added.push(JSON.parse(j)); return ''; }, close: () => { document.body.dataset.closed = '1'; }, today: () => '2026-12-01' };
    }, [data, error]);
    await p.goto(page);
    await p.waitForTimeout(80);
    return p;
  };
  const rows = (p) => p.evaluate(() => [...document.querySelectorAll('.praxis-quick-detail:not(.is-editing)')].map((r) => `${r.dataset.detail}: ${r.querySelector('dd').textContent}`));
  const added = async (p) => { await p.click('.praxis-quick-submit'); await p.waitForTimeout(30); return p.evaluate(() => window.__added.at(-1)); };
  const shot = async (p, name) => { await p.waitForTimeout(200); await p.screenshot({ path: path.join(shots, `quickadd-${name}-${scheme}.png`) }); };
  const fits = (p) => p.evaluate(() => { const c = document.querySelector('.sheet').getBoundingClientRect(); return [...document.querySelectorAll('.sheet *')].filter((e) => { const r = e.getBoundingClientRect(); return r.width && (r.right > c.right + 1 || r.left < c.left - 1) && getComputedStyle(e).position !== 'absolute'; }).map((e) => e.className).slice(0, 3); });

  // The card, and the keyboard making the page shorter.
  let p = await open();
  const card = () => p.evaluate(() => { const r = document.querySelector('.sheet').getBoundingClientRect(), t = document.getElementById('text').getBoundingClientRect(), a = document.querySelector('.praxis-quick-submit').getBoundingClientRect(); return { top: r.top, bottom: r.bottom, mid: (r.top + r.bottom) / 2, tt: t.top, tb: t.bottom, ab: a.bottom, h: innerHeight }; });
  let c = await card();
  say('the card sits in the middle', Math.abs(c.mid - c.h / 2) <= 2, JSON.stringify(c));
  say('the box has the focus', await p.evaluate(() => document.activeElement?.id === 'text'));
  say('every field can be added, and notes', same(await p.evaluate(() => [...document.querySelectorAll('.praxis-quick-add-field')].map((x) => x.textContent)), ['Project', 'When', 'Deadline', 'Repeats', 'Reminder', 'Priority', 'Tags', 'Notes']));
  await p.click('.praxis-quick-submit');
  say('nothing typed: nothing added', (await p.evaluate(() => window.__added.length)) === 0);

  // The line reported in December, and the time for date-only tasks (08:00 here).
  await p.fill('#text', 'Peer review due 11 Dec +Kitchen p2 remind me next Monday');
  say('the reported line is read in full', same(await rows(p), ['Project: Kitchen refit', 'Deadline: Fri 11 Dec', 'Reminder: Mon 7 Dec 08:00', 'Priority: Medium']), JSON.stringify(await rows(p)));
  say('a long line wraps, whole', await p.evaluate(() => { const t = document.getElementById('text'); return t.scrollHeight <= t.clientHeight + 2 && t.clientHeight > 55; }));
  await shot(p, 'read');
  await p.setViewportSize({ width: 390, height: 330 }); await p.waitForTimeout(120);
  c = await card();
  say('keyboard up: the card fits, with Add task in view', c.top >= 0 && c.bottom <= 330 && c.ab <= 330, JSON.stringify(c));
  say('…and the text box in view', c.tt >= 0 && c.tb <= 330, JSON.stringify(c));
  await p.setViewportSize({ width: 390, height: 780 });
  let a = await added(p);
  say('added as Praxis writes it', a.line === '- [ ] Peer review +Kitchen {2026-12-11} remind 2026-12-07 08:00 p2', a.line);
  say('…with its reminder, project and date for the phone', same(a.reminders.map((r) => r.when), ['2026-12-07 08:00']) && a.project === 'Kitchen refit' && a.start === '2026-12-11' && a.title === 'Peer review', JSON.stringify(a));
  say('…and the card closes', await p.evaluate(() => document.body.dataset.closed === '1'));
  await p.close();

  // Clearing and changing.
  p = await open();
  await p.fill('#text', 'Organise cover for next week');
  await p.click('[data-field=when] .praxis-quick-clear');
  say('× clears a date the words gave', (await rows(p)).length === 0);
  a = await added(p);
  say('…and the words stay in the title', a.line === '- [ ] Organise cover for next week', a.line);
  await p.close();
  p = await open();
  await p.fill('#text', 'Call Bob');
  await p.click('button[data-field=when]');
  await p.click('.praxis-field-picker'); await p.waitForTimeout(60);
  await shot(p, 'picker');
  say('the picker fits the card', (await fits(p)).length === 0, JSON.stringify(await fits(p)));
  await p.click('.praxis-mini-day[data-date="2026-12-10"]');
  await p.click('.praxis-picker-chip[data-time="15:00"]');
  await p.click('.praxis-picker-set');
  await p.click('#text');
  await p.waitForTimeout(250);
  say('+ When with the picker', same(await rows(p), ['When: Thu 10 Dec · 15:00']), JSON.stringify(await rows(p)));

  // Ready-made reminders: several, in and out.
  await p.click('button[data-field=remind]'); await p.waitForTimeout(60);
  const choices = await p.evaluate(() => [...document.querySelectorAll('.choice .l')].map((x) => x.textContent));
  say('ready-made reminders suit the task', choices[0] === '15 minutes before' && choices.includes('At the start'), JSON.stringify(choices));
  await p.click('.choice >> text=15 minutes before');
  await p.click('.choice >> text=At the start');
  await p.click('.choice >> text=1 hour before');
  await p.click('.choice >> text=1 hour before');
  await shot(p, 'reminder');
  say('two on', (await p.evaluate(() => document.querySelectorAll('.choice[aria-pressed=true]').length)) === 2);
  say('the choices fit the card', (await fits(p)).length === 0, JSON.stringify(await fits(p)));

  // Priority and notes.
  await p.click('button[data-field=priority]'); await p.waitForTimeout(60);
  await shot(p, 'priority');
  say('the priority switch fits', await p.evaluate(() => [...document.querySelectorAll('.praxis-quick-pill')].every((x) => x.scrollWidth <= x.clientWidth + 1)));
  await p.click('.praxis-quick-pill.is-p1');
  await p.click('button[data-field=notes]');
  await p.keyboard.type('Ask about the van\nand the keys');
  await shot(p, 'notes');
  a = await added(p);
  say('reminders, priority and a two-line note are written', a.line === '- [ ] Call Bob 2026-12-10 15:00 remind 15m before, at start p1\n\tnote: Ask about the van\n\t\tand the keys', JSON.stringify(a.line));
  say('…and both reminders go to the phone', same(a.reminders.map((r) => r.when), ['2026-12-10 14:45', '2026-12-10 15:00']), JSON.stringify(a.reminders));
  await p.close();

  // Steps.
  p = await open();
  await p.fill('#text', 'Quiz night: draft fri then review 2d after then post');
  say('steps are shown', (await rows(p)).some((r) => /Steps: 1 draft → 2 review → 3 post/.test(r)), JSON.stringify(await rows(p)));
  await shot(p, 'steps');
  a = await added(p);
  say('…and written under the task', a.line === '- [ ] Quiz night\n    1. [ ] draft 2026-12-04\n    2. [ ] review 2d after\n    3. [ ] post', JSON.stringify(a.line));
  await p.close();

  // What can't be read, and problems.
  p = await open();
  await p.fill('#text', 'Call Bob due 11 Dec remind me sometime');
  say('"Not read" says so', (await rows(p)).some((r) => /^Not read: remind me sometime/.test(r)), JSON.stringify(await rows(p)));
  await p.click('button[data-field=when]'); await p.waitForFunction(() => document.activeElement.id === 'praxis-quick-field-when'); await p.keyboard.type('blah'); await p.click('.praxis-quick-submit'); await p.waitForTimeout(250);
  say('a box that can\'t be read stops the add, and is shown', (await p.evaluate(() => window.__added.length)) === 0 && (await rows(p)).some((r) => /^When: blah: Can't read/.test(r)), JSON.stringify(await rows(p)));
  await p.close();
  p = await open(DATA, 'Choose your vault folder in the app first.');
  await p.fill('#text', 'Buy stamps'); await p.click('.praxis-quick-submit');
  say('a failed save says so and keeps the task', (await p.textContent('.message')) === 'Choose your vault folder in the app first.' && (await p.inputValue('#text')) === 'Buy stamps' && !(await p.evaluate(() => document.body.dataset.closed)));
  await p.close();

  // The + list, Enter, and pasted lines.
  p = await open();
  await p.type('#text', 'Ask about stalls +fai');
  await shot(p, 'projects');
  await p.keyboard.press('Enter');
  say('Enter picks from the + list, not adds', (await p.inputValue('#text')) === 'Ask about stalls +Fair ' && (await p.evaluate(() => window.__added.length)) === 0, await p.inputValue('#text'));
  await p.keyboard.press('Enter'); await p.waitForTimeout(30);
  say('Enter then adds', (await p.evaluate(() => window.__added[0]?.line)) === '- [ ] Ask about stalls +Fair');
  await p.close();
  p = await open();
  await p.fill('#text', 'Buy stamps\nfor the letters');
  say('pasted lines become one', (await p.inputValue('#text')) === 'Buy stamps for the letters');
  await p.evaluate(() => document.getElementById('text').dispatchEvent(new InputEvent('beforeinput', { inputType: 'insertLineBreak', cancelable: true })));
  say('a keyboard that sends a line break adds too', (await p.evaluate(() => window.__added.length)) === 1);
  await p.close();
  p = await open();
  await p.type('#text', 'Book the van tomorrow remind');
  await shot(p, 'remind-list');
  say('the reminder list fits', (await fits(p)).length === 0, JSON.stringify(await fits(p)));
  await p.touchscreen.tap(195, 8); await p.waitForTimeout(60);
  say('a tap outside closes', await p.evaluate(() => document.body.dataset.closed === '1'));
  await p.close();

  // Region: a Saturday week, the 12-hour clock.
  p = await open({ ...DATA, settings: { ...DATA.settings, weekStart: 6, clock12: true } });
  await p.fill('#text', 'Call Bob tomorrow 3pm remind me at 2pm');
  say('the 12-hour clock', (await rows(p)).some((r) => /^Reminder: .*2 pm/.test(r)), JSON.stringify(await rows(p)));
  await p.click('[data-field=when] dd'); await p.click('.praxis-field-picker');
  const first = await p.evaluate(() => document.querySelector('.praxis-mini-day').dataset.date);
  say('a week can start on Saturday', new Date(first + 'T12:00Z').getUTCDay() === 6, first);
  await p.close();
  // No note yet.
  p = await open({});
  await p.fill('#text', 'Buy stamps tomorrow');
  a = await added(p);
  say('works before the note has been read', a.line === '- [ ] Buy stamps 2026-12-02', a.line);
  await ctx.close();
}
(async () => {
  const b = await chromium.launch(process.env.CHROME ? { executablePath: process.env.CHROME } : {});
  await Promise.all(['light', 'dark'].map((s) => run(b, s)));
  await b.close();
  console.log(failures ? `${failures} FAILED` : 'all ok');
  process.exit(failures ? 1 : 0);
})();
