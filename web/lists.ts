/**
 * Home-screen lists run on the phone (0.3.0), with Praxis's own code: `digest` boils each note down to
 * what Praxis needs from it, which the app keeps so a note is only read again when it changes, and
 * `run` builds Praxis's picture of the vault from those and runs the lists' queries. Bundled by
 * build.sh into assets/lists.js and run by ListEngine.kt in Android's JavaScriptEngine, where there is
 * no page, no console and no Obsidian. Text in, text out.
 */
import { buildModel } from "/home/claude/praxis/src/model/build";
import { DEFAULT_PROJECT_TAG, isInFolder, projectTemplatePath, skippedTemplateFolders } from "/home/claude/praxis/src/model/projectTemplate";
import { DEFAULT_STATUSES, ProjectStatusDef } from "/home/claude/praxis/src/model/statuses";
import { IndexedTask, NoteInput } from "/home/claude/praxis/src/model/types";
import { runWidget, WidgetResult } from "/home/claude/praxis/src/query/phoneWidgets";
import { setLocale, systemLocale } from "/home/claude/praxis/src/task/datetime";
import { readNoteBlock } from "/home/claude/praxis/src/task/note";
import { parseTaskLine } from "/home/claude/praxis/src/task/parse";
import { DEFAULT_FOLDER, isPhoneFile, setPraxisFolder } from "/home/claude/praxis/src/task/phoneFiles";
import { InboxEntry, readInboxFile, withBlockId } from "/home/claude/praxis/src/task/phoneInbox";
import { isClosed } from "/home/claude/praxis/src/task/types";
import { digestNote, NoteDigest } from "./noteReader";

/** The settings that change what a query finds, with Praxis's defaults (checked against the plugin's by test-lists.mjs). */
export const DEFAULTS = {
  planHeading: "Plan",
  excludeTag: "no-task",
  excludeFolders: [] as string[],
  excludeTemplates: true,
  projectTag: DEFAULT_PROJECT_TAG,
  projectTemplate: "",
  projectStatuses: DEFAULT_STATUSES,
  praxisFolder: DEFAULT_FOLDER,
  praxisFoldersBefore: [] as string[],
  weekStart: 1 as 0 | 1 | 6 | "auto",
  clock12: false as boolean | "auto",
  monthFirst: false as boolean | "auto",
};
type Settings = typeof DEFAULTS;

interface RunInput {
  today: string;
  /** The phone's language, for the "Automatic" region settings. */
  language: string;
  /** The Praxis folder as set in the app. */
  folder: string;
  /** Every note's path, for links between notes. */
  paths: string[];
  /** What `digest` made of the notes that have anything in them. */
  notes: [path: string, digest: NoteDigest][];
  lists: { id: string; title: string; query: string }[];
  /** The files waiting in the Praxis folder's inbox. */
  inbox: { name: string; text: string }[];
  /** Settings files from the vault, as text, where the phone has them. */
  praxis?: string;
  templates?: string;
  templater?: string;
  /** The region settings in the reminders note, for when Praxis's own settings aren't on the phone. */
  noteSettings?: Partial<Settings>;
}

function json(text: string | undefined): Record<string, unknown> | undefined {
  if (!text) return undefined;
  try {
    const v: unknown = JSON.parse(text.replace(/^\ufeff/, ""));
    return v && typeof v === "object" && !Array.isArray(v) ? (v as Record<string, unknown>) : undefined;
  } catch {
    return undefined;
  }
}

/** Saved settings over the defaults, leaving out any of the wrong kind. */
function settle(saved: Record<string, unknown> | undefined): Settings {
  const out: Record<string, unknown> = { ...DEFAULTS };
  for (const [k, d] of Object.entries(DEFAULTS)) {
    const v = saved?.[k];
    if (v === undefined || v === null) continue;
    if (k === "weekStart" || k === "clock12" || k === "monthFirst") out[k] = v;
    else if (Array.isArray(d) ? Array.isArray(v) : typeof v === typeof d) out[k] = v;
  }
  return out as Settings;
}

/** The note a link means, as Obsidian picks it: the path itself, or by name, nearest first. */
function linkResolver(paths: string[]): (target: string, source: string) => string | undefined {
  const byName = new Map<string, string[]>();
  const nameOf = (p: string) => p.slice(p.lastIndexOf("/") + 1).toLowerCase();
  const folderOf = (p: string) => p.slice(0, p.lastIndexOf("/") + 1);
  for (const p of paths) byName.set(nameOf(p), [...(byName.get(nameOf(p)) ?? []), p]);
  return (target, source) => {
    let t = target.trim().replace(/^\/+/, "");
    if (/^\.\.?\//.test(t)) {
      const parts = folderOf(source).split("/").filter(Boolean);
      for (const s of t.split("/")) s === ".." ? parts.pop() : s !== "." && parts.push(s);
      t = parts.join("/");
    }
    const wanted = (/\.md$/i.test(t) ? t : `${t}.md`).toLowerCase();
    const found = (byName.get(nameOf(wanted)) ?? []).filter((p) => `/${p.toLowerCase()}`.endsWith(`/${wanted}`));
    return (
      found.find((p) => p.toLowerCase() === wanted && wanted.includes("/")) ??
      found.find((p) => folderOf(p) === folderOf(source)) ??
      [...found].sort((a, b) => a.split("/").length - b.split("/").length || a.length - b.length || a.localeCompare(b))[0]
    );
  };
}

function noteInput(path: string, d: NoteDigest): NoteInput {
  const tasks: NoteInput["tasks"] = [];
  for (const t of d.tasks) {
    const parsed = parseTaskLine(t.lines[0]);
    if (parsed) tasks.push({ line: t.line, parentLine: t.parentLine, parsed, noteBlock: readNoteBlock(t.lines, 0) });
  }
  return { path, basename: path.slice(path.lastIndexOf("/") + 1).replace(/\.md$/i, ""), frontmatter: d.frontmatter, tags: d.tags, headings: d.headings, tasks };
}

/** Whether a "done" file waiting in the inbox is about this task (as the plugin's PhoneInbox.find decides). */
function ticks(e: Extract<InboxEntry, { type: "done" }>, tasks: IndexedTask[]): IndexedTask | undefined {
  const open = tasks.filter((t) => !isClosed(t.status));
  const byBlock = e.block ? open.find((t) => t.blockId === e.block) : undefined;
  const same = open.filter((t) => t.path === e.path && t.title.trim() === e.title.trim());
  const t = byBlock ?? same.find((x) => x.lineNo === e.line) ?? same[0];
  // A later time of a repeating task: the one the list shows is still to do.
  return t && e.occurrence && t.scheduled && e.occurrence > t.scheduled.date ? undefined : t;
}

export type PhoneResult = WidgetResult & { groups: { rows: { inboxFile?: string }[] }[] };

export function runLists(input: RunInput): { results: Record<string, PhoneResult>; settingsFound: boolean; notes: number; tasks: number } {
  const saved = json(input.praxis);
  const st = settle(saved ?? (input.noteSettings as Record<string, unknown> | undefined));
  const sys = systemLocale(input.language || "en-GB");
  setLocale({
    weekStart: st.weekStart === "auto" ? sys.weekStart : st.weekStart === 0 ? 0 : st.weekStart === 6 ? 6 : 1,
    clock12: st.clock12 === "auto" ? sys.clock12 : !!st.clock12,
    monthFirst: st.monthFirst === "auto" ? sys.monthFirst : !!st.monthFirst,
  });
  setPraxisFolder(input.folder, [st.praxisFolder, ...st.praxisFoldersBefore]);

  // The notes Praxis leaves out: its own files, templates, and the folders you've set.
  const folderIn = (text: string | undefined, key: string) => {
    const v = json(text)?.[key];
    return typeof v === "string" ? v : undefined;
  };
  const template = projectTemplatePath(st.projectTemplate, folderIn(input.templates, "folder") ?? "");
  const templateFolders = st.excludeTemplates ? skippedTemplateFolders(template, [folderIn(input.templates, "folder"), folderIn(input.templater, "templates_folder")]) : [];
  const left = (path: string) => path === template || isInFolder(path, templateFolders) || isInFolder(path, st.excludeFolders) || isPhoneFile(path);

  const notes = input.notes.filter(([path]) => !left(path)).map(([path, d]) => noteInput(path, d));

  // Tasks added on the phone that Praxis hasn't filed yet, each as a note of its own.
  const entries = input.inbox.map((f) => ({ name: f.name, entry: readInboxFile(f.text) }));
  const filed = new Set(notes.flatMap((n) => n.tasks.map((t) => t.parsed.blockId)).filter(Boolean));
  const waiting = new Map<string, string>();
  for (const { name, entry } of entries) {
    if (entry?.type !== "task" || filed.has(entry.id)) continue;
    const d = digestNote(withBlockId(entry.lines, entry.id).join("\n"));
    if (!d) continue;
    const path = `${input.folder}/inbox/${name}`;
    waiting.set(path, name);
    notes.push(noteInput(path, d));
  }

  const statuses = (st.projectStatuses as ProjectStatusDef[]).filter((s) => s && typeof s.name === "string" && Array.isArray(s.matches));
  const model = buildModel(notes, {
    planHeading: st.planHeading,
    excludeTag: st.excludeTag,
    resolveLink: linkResolver(input.paths),
    statuses: statuses.length ? statuses : DEFAULT_STATUSES,
    projectTag: st.projectTag || undefined,
  });

  // Ticked off on the phone, and Praxis hasn't ticked them in their notes yet.
  const gone = new Set<string>();
  for (const { entry } of entries) {
    const t = entry?.type === "done" ? ticks(entry, model.tasks) : undefined;
    if (t) gone.add(t.id);
  }
  const shown = gone.size ? { ...model, tasks: model.tasks.filter((t) => !gone.has(t.id)) } : model;

  const results: Record<string, PhoneResult> = {};
  for (const w of input.lists) {
    const r = runWidget(w, shown, input.today, `${input.folder}/widgets/${w.id}.md`) as PhoneResult;
    for (const g of r.groups) {
      for (const row of g.rows) {
        const file = waiting.get(row.path);
        if (!file) continue;
        row.inboxFile = file; // no note to open yet
        row.path = "";
      }
    }
    results[w.id] = r;
  }
  return { results, settingsFound: !!saved, notes: notes.length, tasks: model.tasks.length };
}

const api = {
  /** [{ path, text }] → for each, its digest as JSON, "" when there's nothing in it for Praxis, or "!" if it can't be read. */
  digest: (input: string): string =>
    JSON.stringify((JSON.parse(input) as { path: string; text: string }[]).map((n) => {
      try {
        const d = digestNote(n.text);
        return d ? JSON.stringify(d) : "";
      } catch {
        return "!"; // one odd note mustn't stop every list
      }
    })),
  run: (input: string): string => JSON.stringify(runLists(JSON.parse(input) as RunInput)),
};
(globalThis as unknown as { PraxisLists: typeof api }).PraxisLists = api;
