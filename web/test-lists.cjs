/*
 * 0.3.0: the lists the phone runs, against the plugin's own.
 *   PRAXIS_SRC=<praxis source, built> HARNESS=<test harness> node web/test-lists.cjs <vault>
 * 1. The note reader on awkward Markdown. 2. The app's settings defaults are the plugin's. 3. The same
 * queries through the plugin (in simulated Obsidian) and through assets/lists.js, which runs in a bare
 * JavaScript context like the phone's: every row must match. 4. A large made-up vault, timed.
 */
const fs = require("fs"), os = require("os"), path = require("path"), vm = require("vm");
const SRC = process.env.PRAXIS_SRC || "/home/claude/praxis";
const assets = path.join(__dirname, "../app/src/main/assets/lists.js");
let failures = 0, checks = 0;
const check = (label, ok, extra = "") => { checks++; if (!ok) { failures++; console.log(`FAIL ${label}${extra ? " — " + extra : ""}`); } };
const eq = (label, got, want) => check(label, JSON.stringify(got) === JSON.stringify(want), `\n  got  ${JSON.stringify(got)}\n  want ${JSON.stringify(want)}`);

// Nothing but the language itself, as in JavaScriptEngine: no console, no timers, no TextDecoder.
const ctx = vm.createContext({});
vm.runInContext(fs.readFileSync(assets, "utf8"), ctx);
const call = (fn, input) => { ctx.input = JSON.stringify(input); return JSON.parse(vm.runInContext(`PraxisLists.${fn}(input)`, ctx)); };
const digest = (text) => { const s = call("digest", [{ path: "a.md", text }])[0]; return s ? JSON.parse(s) : undefined; };
const tasks = (text) => (digest(text)?.tasks ?? []).map((t) => [t.line, t.parentLine]);
const today = (() => { const d = new Date(); return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`; })();
const day = (n) => new Date(Date.parse(today + "T12:00:00Z") + n * 864e5).toISOString().slice(0, 10);

// ── 1. The note reader ──
eq("nothing for Praxis", digest("Just words\n- a bullet"), undefined);
eq("nested", tasks("- [ ] a\n  - [ ] b\n    - [ ] c\n- [ ] d"), [[0, -1], [1, 0], [2, 1], [3, -1]]);
eq("tabs", tasks("- [ ] a\n\t- [ ] b\n\t\t- [x] c"), [[0, -1], [1, 0], [2, 1]]);
eq("under a plain bullet", tasks("- a\n  - [ ] b"), [[1, 0]]);
eq("numbered steps", tasks("- [ ] a\n    1. [ ] b\n    2. [ ] c"), [[0, -1], [1, 0], [2, 0]]);
eq("a blank line keeps the list", tasks("- [ ] a\n\n  - [ ] b"), [[0, -1], [2, 0]]);
eq("a code fence", tasks("```\n- [ ] no\n```\n- [ ] yes"), [[3, -1]]);
eq("a longer fence isn't closed by a shorter", tasks("````\n```\n- [ ] no\n````\n- [ ] yes"), [[4, -1]]);
eq("a tilde fence", tasks("~~~\n```\n- [ ] no\n~~~\n- [ ] yes"), [[4, -1]]);
eq("a fence in a list item", tasks("- [ ] a\n  ```\n  - [ ] no\n  ```\n- [ ] b"), [[0, -1], [4, -1]]);
eq("indented code", tasks("Words\n\n    - [ ] no\n\n- [ ] yes"), [[4, -1]]);
eq("a comment block", tasks("%%\n- [ ] no\n%%\n- [ ] yes"), [[3, -1]]);
eq("an HTML comment", tasks("<!--\n- [ ] no\n-->\n- [ ] yes"), [[3, -1]]);
eq("a callout", tasks("> [!todo] Jobs\n> - [ ] a\n>   - [ ] b\n\n- [ ] c"), [[1, -1], [2, 1], [4, -1]]);
eq("Windows line ends", tasks("---\r\ntitle: x\r\n---\r\n- [ ] a\r\n"), [[3, -1]]);
eq("a rule isn't a bullet", tasks("- - -\n- [ ] a"), [[1, -1]]);
eq("headings", digest("# One\n- [ ] a\n## Two ##\n#nope\nThree\n===\n```\n# no\n```").headings, [{ line: 0, level: 1, text: "One" }, { line: 2, level: 2, text: "Two" }, { line: 4, level: 1, text: "#nope\nThree" }].map((h) => (h.line === 4 ? { line: 3, level: 1, text: h.text } : h)));
eq("tags", digest("---\ntags: [work, home/diy]\ntag: x, y\n---\n#one and `#no` [[a#b]] #2024 #y2024 (#no) %% #no %%\n- [ ] a #three-3\n").tags, ["#work", "#home/diy", "#x", "#y", "#one", "#y2024", "#three-3"]);
eq("properties", digest("---\ntitle: \"A: b\"\nshort:\n  - AB\n  - C\ndeadline: 2027-01-05\ndone: true\n---\n").frontmatter, { title: "A: b", short: ["AB", "C"], deadline: "2027-01-05", done: true });
eq("broken properties", digest("---\ntitle: [oops\n---\n- [ ] a").frontmatter, undefined);
eq("no end to the properties", tasks("---\n- [ ] a"), [[1, -1]]);
eq("a task's note is kept", digest("- [ ] a\n    note: one\n        two\n- [ ] b").tasks[0].lines, ["- [ ] a", "    note: one", "        two"]);

// ── 2, 3. Against the plugin ──
const walk = (root) => { const out = []; (function go(d) { for (const f of fs.readdirSync(d)) { if (f.startsWith(".")) continue; const p = path.join(d, f); if (fs.statSync(p).isDirectory()) go(p); else if (f.endsWith(".md")) out.push(path.relative(root, p).split(path.sep).join("/")); } })(root); return out; };
function phone(vault, lists, extra = {}) {
  const paths = walk(vault), folder = extra.folder ?? "Praxis";
  const read = (p) => fs.readFileSync(path.join(vault, p), "utf8");
  const own = (p) => p === `${folder}/reminders.md` || p.startsWith(`${folder}/inbox/`) || p.startsWith(`${folder}/widgets/`);
  const files = paths.filter((p) => !own(p));
  const got = call("digest", files.map((p) => ({ path: p, text: read(p) })));
  const notes = files.map((p, i) => [p, got[i]]).filter(([, d]) => d).map(([p, d]) => [p, JSON.parse(d)]);
  const inbox = paths.filter((p) => p.startsWith(`${folder}/inbox/`)).map((p) => ({ name: path.basename(p), text: read(p) }));
  return call("run", { today, language: "en-GB", folder, paths, notes, lists, inbox, ...extra });
}

const QUERIES = [
  "not done", "done", "not done\nhappens today", "not done\nhappens this week", "not done\nhappens before today\nsort by priority",
  "not done\ndue before in 2 weeks\ngroup by project", "not done\ngroup by priority\nsort by time", "not done\nhas project\ngroup by project\ngroup by happens",
  "no project\nnot done", "has tags\ngroup by tags", "is recurring", "not done\nhas time\nsort by time", "not done\ngroup by folder\nlimit 7",
  "not done\ngroup by heading", "not done\ngroup by filename", "path includes Daily", "description includes the\nnot done", "has reminder",
  "not done\ngroup by status", "not done\nhas deadline\nsort by due", "not done\ngroup by project group", "when pigs fly", "", "folder includes {{query.file.folder}}",
];

async function against(vaultDir) {
  const sim = require(path.join(process.env.HARNESS, "loadtest/obsidian-sim.cjs"));
  globalThis.Event = sim.document.defaultView.Event;
  const tick = (ms) => new Promise((r) => setTimeout(r, ms));
  const Plugin = require(path.join(SRC, "main.js")).default;
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "lists-"));
  const plain = path.join(dir, "vault");
  fs.cpSync(vaultDir, plain, { recursive: true });
  // The queries written in the vault's own notes, too.
  const lists = [...new Set([...QUERIES, ...walk(plain).flatMap((p) => [...fs.readFileSync(path.join(plain, p), "utf8").matchAll(/```praxis[^\n]*\n([\s\S]*?)```/g)].map((m) => m[1].trim()))])]
    .map((query, i) => ({ id: `w-${i}`, title: `List ${i}`, query }));
  const add = (p, text) => { fs.mkdirSync(path.dirname(path.join(plain, p)), { recursive: true }); fs.writeFileSync(path.join(plain, p), text); };
  for (const l of lists) add(`Praxis/widgets/${l.id}.md`, `---\npraxis: widget\nid: ${l.id}\ntitle: ${JSON.stringify(l.title)}\n---\n\`\`\`praxis\n${l.query}\n\`\`\`\n`);
  add("Awkward/One.md", `---\ntags: work, Home\nproject: "[[Kid]]"\n---\n# Top\nIntro #inline\n\n- [ ] Plain ${today} 09:00-10:30 #a/b\n\t- [ ] Under it, high !!! due ${day(3)}\n\t\tnote: with a note\n\t\t\tand more\n\t1. [ ] step one ${day(1)}\n\t2. [ ] step two 2d after\n- [x] Done ✓${day(-1)}\n- [ ] Every week ${day(-7)} every week\n\n## Second\n\n\`\`\`praxis\n- [ ] not a task\n\`\`\`\n> - [ ] In a quote ${day(-2)}\n* [ ] Star with [[Kid|a link]] and **bold** remind ${day(1)} 08:00\n+ [ ] Plus +kid\n1) [ ] Numbered on its own\n`);
  add("Awkward/Kid.md", `---\ntags:\n  - project\ntitle: The kid\nshort: [kid, kiddo]\ngroup: Home\ncolour: teal\nstatus: on hold\nparent: "[[Mum]]"\n---\n## Plan\n- [ ] First\n- [ ] Second ${day(5)}\n## Other\n- [ ] Third +nosuch\n`);
  add("Awkward/Mum.md", "---\ntags: [project/home]\nshort: mum\n---\n- [ ] Mum's own\n");
  add("Awkward/Left out.md", "#no-task\n- [ ] Not me\n");
  add("Private/Hidden.md", "- [ ] Hidden folder task\n");
  add("Mine/Praxis project.md", "- [ ] In the project template\n");

  const settings = [
    ["defaults", undefined],
    ["own settings", { excludeFolders: ["Private"], projectTag: "area", planHeading: "Other", excludeTag: "a/b", projectTemplate: "Mine/Praxis project", weekStart: 0, clock12: true, monthFirst: true, projectStatuses: [{ id: "todo", name: "Later", matches: ["planned"], finished: false }, { id: "x1", name: "Parked", matches: ["on hold"], finished: false }] }],
  ];
  for (const [name, saved] of settings) {
    const app = sim.makeApp(plain);
    const P = new Plugin(app, {});
    P._loaded = true;
    P.registerEditorSuggest = () => {};
    P._data = JSON.parse(JSON.stringify({ phoneInbox: false, ...(saved ?? {}) }));
    await P.onload();
    for (const cb of app.workspace._layout) cb();
    await tick(500);
    if (!saved) {
      // The defaults written into lists.ts are the plugin's own.
      const { DEFAULTS } = await defaults();
      for (const k of Object.keys(DEFAULTS)) eq(`default ${k}`, DEFAULTS[k], P.settings[k]);
    }
    const theirs = await P.reminders.widgets();
    const ours = phone(plain, lists, { praxis: JSON.stringify(P._data) });
    eq(`${name}: tasks read`, ours.tasks, P.index.model.tasks.length);
    let rows = 0, errors = 0;
    for (const l of lists) {
      const a = JSON.parse(JSON.stringify(theirs[l.id])), b = ours.results[l.id];
      rows += b.groups.reduce((n, g) => n + g.rows.length, 0);
      if (b.error) { errors++; if (process.env.SHOW) console.log(JSON.stringify(l.query), b.error); }
      eq(`${name}: "${l.query.replace(/\n/g, ", ")}"`, b, a);
    }
    console.log(`${name}: ${lists.length} queries, ${rows} rows compared, ${ours.tasks} tasks; ${errors} with a query problem, in both`);
    P.reminders.stop(); P.phoneInbox.stop();
  }

  // The inbox: a task not filed yet shows; ones ticked on the phone don't.
  const v2 = path.join(dir, "v2");
  fs.mkdirSync(path.join(v2, "Praxis/inbox"), { recursive: true });
  const put = (p, t) => fs.writeFileSync(path.join(v2, p), t);
  const task = (id, line) => `---\npraxis: inbox\ntype: task\nid: ${id}\nadded: ${today}\n---\n${line}\n`;
  const all = [{ id: "w-a", title: "", query: "not done" }];
  const titles = (extra) => phone(v2, all, extra).results["w-a"].groups.flatMap((g) => g.rows);
  put("P.md", "---\ntags: project\nshort: proj\n---\n");
  put("Notes.md", `- [ ] Kept\n- [ ] Ticked\n- [ ] Weekly ${today} every week\n- [ ] Filed ^pxa-filed\n`);
  put("Praxis/inbox/task-pxa-new.md", task("pxa-new", `- [ ] New one ${today} +proj\n    1. [ ] step`));
  put("Praxis/inbox/task-pxa-filed.md", task("pxa-filed", "- [ ] Filed"));
  put("Praxis/inbox/done-1.md", '---\npraxis: inbox\ntype: done\nid: pxd-1\npath: "Notes.md"\ntitle: "Ticked"\nline: 1\n---\n');
  put("Praxis/inbox/done-2.md", `---\npraxis: inbox\ntype: done\nid: pxd-2\npath: "Notes.md"\ntitle: "Weekly"\nline: 2\noccurrence: ${day(7)}\n---\n`);
  const rows = titles();
  eq("inbox: what the list shows", rows.map((r) => r.title).sort(), ["Filed", "Kept", "New one", "Weekly", "step"]);
  const mine = rows.find((r) => r.title === "New one");
  eq("inbox: a new task knows its file, id and project", [mine.inboxFile, mine.block, mine.path, mine.project], ["task-pxa-new.md", "pxa-new", "", "proj"]);
  put("Praxis/inbox/done-3.md", "---\npraxis: inbox\ntype: done\nid: pxd-3\nblock: pxa-new\ntitle: x\n---\n");
  check("inbox: ticked by its id", !titles().some((r) => r.title === "New one"));
  check("no settings file: said so", phone(v2, all).settingsFound === false && phone(v2, all, { praxis: "{}" }).settingsFound === true);
  check("a settings file that's broken: defaults", phone(v2, all, { praxis: "{oops" }).results["w-a"].groups.length === 1);
  fs.rmSync(dir, { recursive: true });
}

/** lists.ts's DEFAULTS, bundled on the side. */
async function defaults() {
  const out = path.join(os.tmpdir(), `lists-defaults-${process.pid}.cjs`);
  const text = (f) => fs.readFileSync(path.join(__dirname, f), "utf8").replaceAll("/home/claude/praxis/", `${SRC}/`);
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "ld-"));
  for (const f of ["lists.ts", "noteReader.ts"]) fs.writeFileSync(path.join(dir, f), text(f));
  require(path.join(SRC, "node_modules/esbuild")).buildSync({ entryPoints: [path.join(dir, "lists.ts")], bundle: true, format: "cjs", platform: "node", outfile: out });
  const m = require(out);
  fs.rmSync(out); fs.rmSync(dir, { recursive: true });
  return m;
}

function large() {
  const files = [];
  for (let i = 0; i < 3000; i++) {
    const words = "Some words about nothing much, to make the note as long as a real one. ".repeat(20);
    files.push({ path: `Notes/${i % 40}/Note ${i}.md`, text: `---\ntags: [t${i % 9}]\n---\n# Note ${i}\n${words}\n\n${Array.from({ length: 8 }, (_, j) => `- [${j % 2 ? "x" : " "}] Task ${i}-${j} ${day((i + j) % 30 - 10)}\n    - [ ] sub`).join("\n")}\n` });
  }
  let t = Date.now();
  const got = [];
  for (let i = 0; i < files.length; i += 100) got.push(...call("digest", files.slice(i, i + 100)));
  const first = Date.now() - t;
  t = Date.now();
  const r = call("run", { today, language: "en-GB", folder: "Praxis", paths: files.map((f) => f.path), notes: files.map((f, i) => [f.path, JSON.parse(got[i])]), lists: [{ id: "w", title: "", query: "not done\nhappens today" }], inbox: [] });
  console.log(`large vault: ${files.length} notes, ${r.tasks} tasks; first read ${first} ms, one run ${Date.now() - t} ms (this computer, not a phone)`);
  check("large vault: a list came back", r.results.w.matched > 0);
}

(async () => {
  await against(process.argv[2]);
  large();
  console.log(failures ? `${failures} of ${checks} checks FAILED` : `all ${checks} checks pass`);
  process.exit(failures ? 1 : 0);
})();
