/**
 * What Obsidian works out about a note, worked out from its text alone (0.3.0), for lists that run on
 * the phone: properties, tags, headings, and which lines are list items and under which other item.
 * Follows Obsidian's own reading (CommonMark lists): nothing inside code blocks or comments counts.
 * Pure. Keeps the task lines as written; reading them is Praxis's job (see lists.ts).
 */
import { parse } from "/home/claude/praxis/node_modules/yaml";

export interface NoteDigest {
  frontmatter?: Record<string, unknown>;
  tags: string[];
  headings: { line: number; level: number; text: string }[];
  /** [line, the parent item's line or -1, the line, and the lines under it that may hold its note]. */
  tasks: { line: number; parentLine: number; lines: string[] }[];
}

/** Columns an indent takes, tabs to the next multiple of four. */
function width(s: string, from = 0): number {
  let w = from;
  for (const ch of s) w = ch === "\t" ? w + 4 - (w % 4) : w + 1;
  return w - from;
}

function properties(lines: string[]): { fm?: Record<string, unknown>; start: number } {
  if (!/^---\s*$/.test(lines[0] ?? "")) return { start: 0 };
  const end = lines.findIndex((l, i) => i > 0 && /^---\s*$/.test(l));
  if (end < 0) return { start: 0 };
  try {
    const v: unknown = parse(lines.slice(1, end).join("\n"), { logLevel: "error" });
    return { fm: v && typeof v === "object" && !Array.isArray(v) ? (v as Record<string, unknown>) : undefined, start: end + 1 };
  } catch {
    return { start: end + 1 }; // broken properties: Obsidian shows none either
  }
}

const TAG = /(?:^|\s)#([^\s!"#$%&'()*+,.:;<=>?@^`{|}~[\]\\\u2000-\u200c\u200e-\u206f\u2e00-\u2e7f]+)/gu;

/** The tags in a line of text, with "#". A number on its own isn't one. */
function inlineTags(line: string): string[] {
  if (!line.includes("#")) return [];
  const text = line.replace(/(`+)(?:(?!\1).)+?\1/g, " ` ").replace(/%%.*?%%/g, " ").replace(/<!--.*?-->/g, " ");
  return [...text.matchAll(TAG)].map((m) => m[1]).filter((t) => !/^\d+$/.test(t)).map((t) => `#${t}`);
}

function propertyTags(fm: Record<string, unknown> | undefined): string[] {
  const out: string[] = [];
  for (const [k, v] of Object.entries(fm ?? {})) {
    if (!/^tags?$/i.test(k)) continue;
    const list = Array.isArray(v) ? v.filter((x) => x !== null && x !== undefined).map(String) : typeof v === "string" ? v.split(/[,\s]+/) : [];
    for (const t of list) if (t.trim()) out.push(`#${t.trim().replace(/^#/, "")}`);
  }
  return out;
}

/** Reads a note, or undefined if there's nothing in it for Praxis (no tasks and no properties). */
export function digestNote(text: string): NoteDigest | undefined {
  const lines = text.replace(/^\ufeff/, "").split(/\r?\n/);
  const { fm, start } = properties(lines);
  const tags = propertyTags(fm);
  const headings: NoteDigest["headings"] = [];
  const tasks: NoteDigest["tasks"] = [];

  let fence: { ch: string; len: number } | undefined;
  let comment: RegExp | undefined; // what ends the comment block we're in
  let quote = 0;
  /** Open list items: the line, and the column its own text starts at. */
  let open: { line: number; content: number }[] = [];
  let paragraph = -1; // the line a paragraph outside any list started on
  let blank = true; // the line before was empty

  for (let i = start; i < lines.length; i++) {
    const raw = lines[i];
    const depth = /^(?:[ \t]{0,3}>[ \t]?)*/.exec(raw)![0];
    const level = (depth.match(/>/g) ?? []).length;
    const line = level ? raw.slice(depth.length) : raw;
    if (level !== quote && (level || !line.trim() || blank || fence)) {
      // Into or out of a quote or callout: a list, or a code block, ends with it.
      quote = level;
      open = [];
      fence = undefined;
      paragraph = -1;
      blank = true;
    }
    if (fence) {
      const end = /^\s*(`{3,}|~{3,})\s*$/.exec(line);
      if (end && end[1][0] === fence.ch && end[1].length >= fence.len) fence = undefined;
      blank = false;
      continue;
    }
    if (comment) {
      if (comment.test(line)) comment = undefined;
      continue;
    }
    if (!line.trim()) {
      blank = true;
      paragraph = -1;
      continue;
    }
    const lead = /^[ \t]*/.exec(line)![0];
    const indent = width(lead);
    const rest = line.slice(lead.length);

    const item = /^([-*+]|(\d{1,9})[.)])([ \t]+|$)/.exec(rest);
    const rule = /^(?:(?:\*[ \t]*){3,}|(?:-[ \t]*){3,}|(?:_[ \t]*){3,})$/.test(rest);
    // An indent this deep with no list to be in is a code block, or more of a paragraph.
    const inList = open.length > 0;
    let at = open.length;
    while (at > 0 && indent < open[at - 1].content) at--;
    const base = at ? open[at - 1].content : 0;
    const tooDeep = indent - base >= 4;

    if (item && !rule && !tooDeep && !(paragraph >= 0 && !inList && ((item[2] && Number(item[2]) !== 1) || !item[3]))) {
      open = open.slice(0, at);
      const parent = open.length ? open[open.length - 1].line : -1;
      const gap = width(item[3], indent + item[1].length);
      const after = rest.slice(item[0].length);
      const content = indent + item[1].length + (gap > 4 || !after ? 1 : gap);
      open.push({ line: i, content });
      paragraph = -1;
      blank = false;
      if (/^\[.\][ \t]/u.test(after)) tasks.push({ line: i, parentLine: parent, lines: under(lines, i) });
      const f = /^(`{3,})[^`]*$|^(~{3,})/.exec(after);
      if (f) fence = { ch: (f[1] ?? f[2])[0], len: (f[1] ?? f[2]).length };
      else tags.push(...inlineTags(after));
      continue;
    }

    if (tooDeep && (blank || !(inList || paragraph >= 0))) continue; // indented code
    // Back at the edge after a gap, or something that can't be the rest of an item: the list is over.
    const f = /^(`{3,})[^`]*$|^(~{3,})/.exec(rest);
    const heading = !tooDeep ? /^(#{1,6})(?:[ \t]+(.*?))?(?:[ \t]+#+)?[ \t]*$/.exec(rest) : null;
    const opens = !tooDeep && (f || heading || rule || /^%%|^<!--/.test(rest));
    if (inList && at < open.length && (blank || opens)) open = open.slice(0, at);

    if (!tooDeep && f) {
      fence = { ch: (f[1] ?? f[2])[0], len: (f[1] ?? f[2]).length };
      paragraph = -1;
      blank = false;
      continue;
    }
    if (!tooDeep && /^%%/.test(rest) && !/^%%.*%%/.test(rest)) {
      comment = /%%/;
      paragraph = -1;
      continue;
    }
    if (!tooDeep && /^<!--/.test(rest) && !/-->/.test(rest)) {
      comment = /-->/;
      paragraph = -1;
      continue;
    }
    if (!open.length && !level && paragraph >= 0 && /^(?:=+|-+)[ \t]*$/.test(rest) && !tooDeep) {
      // "Title" with a line of = or - under it.
      headings.push({ line: paragraph, level: rest[0] === "=" ? 1 : 2, text: lines.slice(paragraph, i).map((l) => l.trim()).join("\n") });
      paragraph = -1;
      blank = true;
      continue;
    }
    if (heading) {
      if (!open.length && !level) headings.push({ line: i, level: heading[1].length, text: (heading[2] ?? "").trim() });
      tags.push(...inlineTags(heading[2] ?? ""));
      paragraph = -1;
      blank = true;
      continue;
    }
    if (rule) {
      paragraph = -1;
      blank = true;
      continue;
    }
    if (!open.length && paragraph < 0) paragraph = i;
    blank = false;
    tags.push(...inlineTags(rest));
  }

  if (!tasks.length && !fm) return undefined;
  return { ...(fm ? { frontmatter: fm } : {}), tags: [...new Set(tags)], headings: tasks.length ? headings : [], tasks };
}

const indentOf = (l: string) => width(/^[ \t]*/.exec(l)![0]);

/** A task's line and the deeper lines under it, where Praxis looks for its note. */
function under(lines: string[], at: number): string[] {
  const out = [lines[at]];
  if (/^[ \t]*>/.test(lines[at])) return out;
  const base = indentOf(lines[at]);
  let note = false;
  for (let i = at + 1; i < lines.length && lines[i].trim() && indentOf(lines[i]) > base; i++) {
    out.push(lines[i]);
    note ||= /^[ \t]*(?:[-*+][ \t]+)?note:/i.test(lines[i]);
  }
  return note ? out : out.slice(0, 1);
}
