/**
 * The Praxis Companion's Quick Task (runs in a WebView). Since 0.2.0 it is Praxis's own Quick Task
 * window, `QuickAddModal`, shown as this page's card: the same parser, rows to edit, clear and add,
 * pickers, steps and notes. This file only adds what a phone needs:
 *
 * - the text box wraps and grows, and the keyboard's Enter adds the task;
 * - Reminder has ready-made choices to tap, and several can be on;
 * - Notes waits behind "+ Notes";
 * - "Add task" hands the lines, the day and the next 60 days of reminders to the app through
 *   `window.Android`, and stays open with a message if they can't be saved.
 *
 * It overrides methods that are `private` in the plugin's TypeScript, so it is bundled by esbuild,
 * not type-checked against it. If one is renamed, web/test-quickadd.cjs fails.
 */
import { setIcon } from "obsidian";
import { QuickAddModal } from "/home/claude/praxis/src/ui/quickAdd";
import { refreshInk } from "/home/claude/praxis/src/ui/ink";
import { formatReminder, momentOf, remindersBetween, reminderProblem } from "/home/claude/praxis/src/task/remind";
import { addDays, setLocale } from "/home/claude/praxis/src/task/datetime";
import { describeMoment, setRemindDefaultTime } from "/home/claude/praxis/src/nl/remindWords";
import { remindOptions } from "/home/claude/praxis/src/nl/remindOptions";
import { NewTask } from "/home/claude/praxis/src/task/format";
import type { Project } from "/home/claude/praxis/src/model/types";
/* eslint-disable @typescript-eslint/no-explicit-any */

interface Bridge {
  data(): string; // JSON: { projects, settings } from the reminders note, or "{}"
  add(json: string): string; // "" on success, else a message
  close(): void;
  today?(): string;
}
const bridge: Bridge = (window as any).Android ?? { data: () => "{}", add: () => "", close: () => undefined };

interface PhoneData {
  projects?: { short: string; shorts: string[]; title: string; colour?: string }[];
  settings?: { weekStart: number; clock12: boolean; monthFirst: boolean; remindTime: string; linkDates: boolean };
}
let data: PhoneData = {};
try {
  data = JSON.parse(bridge.data() || "{}");
} catch {
  // An unreadable note: Quick Task still works, without projects.
}
const st = data.settings;
// 0.2.0: Saturday (6) too; before, it became Monday.
if (st) setLocale({ weekStart: st.weekStart === 0 || st.weekStart === 6 ? st.weekStart : 1, clock12: !!st.clock12, monthFirst: !!st.monthFirst });
const defaultTime = /^\d{2}:\d{2}$/.test(st?.remindTime ?? "") ? st!.remindTime : "09:00";
// 0.2.0: "remind me tomorrow" uses this time; before, always 09:00.
setRemindDefaultTime(defaultTime);

const projects = (data.projects ?? []).map(
  (p) => ({ path: `${p.title}.md`, name: p.title, title: p.title, short: p.short, shorts: p.shorts?.length ? p.shorts : [p.short], status: "doing", colour: p.colour }) as unknown as Project,
);
const byShort = new Map<string, Project[]>();
for (const p of projects) for (const s of p.shorts) byShort.set(s.toLowerCase(), [...(byShort.get(s.toLowerCase()) ?? []), p]);
const model = { projects: new Map(projects.map((p) => [p.path, p])), byShort };

const today = () => bridge.today?.() ?? momentOf(new Date()).slice(0, 10);
const now = () => momentOf(new Date());

/** Praxis's styles tell light from dark by a class on the page. */
const dark = window.matchMedia("(prefers-color-scheme: dark)");
function theme(): void {
  document.body.classList.toggle("theme-dark", dark.matches);
  document.body.classList.toggle("theme-light", !dark.matches);
  refreshInk({ workspace: {} } as any);
}

class PhoneQuickAdd extends (QuickAddModal as any) {
  private message!: HTMLElement;

  onOpen(): void {
    // The plugin's one-line box becomes one that wraps: a phone is too narrow for a whole task.
    const proto = HTMLElement.prototype as any;
    const createEl = proto.createEl;
    proto.createEl = function (tag: string, o: any) {
      const wraps = tag === "input" && o?.cls === "praxis-quick-input";
      if (!wraps) return createEl.call(this, tag, o);
      return createEl.call(this, "textarea", { ...o, type: undefined, attr: { ...o.attr, rows: "1", spellcheck: "true", autocapitalize: "sentences", enterkeyhint: "done" } });
    };
    try {
      super.onOpen();
    } finally {
      proto.createEl = createEl;
    }
    const input = this.input as HTMLTextAreaElement;
    input.id = "text";
    input.addEventListener("beforeinput", (e) => {
      // Some keyboards send a line break rather than an Enter key.
      if (e.inputType !== "insertLineBreak" && e.inputType !== "insertParagraph") return;
      e.preventDefault();
      void this.submit();
    });
    // Notes, out of the way until asked for: a phone is short with the keyboard up.
    this.contentEl.querySelector(".praxis-quick-notes").hidden = true;
    const foot = this.contentEl.querySelector(".praxis-quick-foot") as HTMLElement;
    this.message = document.createElement("div");
    this.message.className = "message";
    this.message.setAttribute("role", "alert");
    foot.before(this.message);
    this.render();
  }

  private render(): void {
    super.render();
    this.grow();
    if (this.message) this.message.textContent = "";
  }

  private grow(): void {
    const el = this.input as HTMLTextAreaElement;
    // Text pasted from elsewhere may hold line breaks; a task is one line.
    if (/\n/.test(el.value)) {
      this.setLine(el.value.replace(/\s*\n\s*/g, " "));
      return this.render();
    }
    el.style.height = "auto";
    el.style.height = `${el.scrollHeight + 2}px`;
  }

  private drawAddBar(rows: unknown[]): void {
    super.drawAddBar(rows);
    const notes = this.contentEl.querySelector(".praxis-quick-notes") as HTMLElement | null;
    if (!notes?.hidden) return;
    const b = this.addBar.createEl("button", { cls: "praxis-quick-add-field", attr: { type: "button", "data-field": "notes" } });
    setIcon(b.createSpan({ cls: "praxis-quick-add-icon" }), "plus");
    b.createSpan({ text: "Notes" });
    this.addBar.toggleClass("is-hidden", false);
    b.addEventListener("click", () => {
      notes.hidden = false;
      b.remove();
      notes.querySelector("textarea")!.focus();
    });
  }

  private buildEditRow(el: HTMLElement, field: string): void {
    super.buildEditRow(el, field);
    if (field === "remind") this.reminderChoices(el);
  }

  /** Ready-made reminders under the box, as chips: tap to add or take out; several can be on. */
  private reminderChoices(el: HTMLElement): void {
    const input = el.querySelector("input.praxis-quick-field") as HTMLInputElement;
    const task: NewTask = { ...(this.parsed() ?? { title: "" }), reminders: undefined };
    const box = document.createElement("div");
    box.className = "choices";
    box.setAttribute("role", "group");
    box.setAttribute("aria-label", "Ready-made reminders");
    const words = () => input.value.split(",").map((w) => w.trim()).filter(Boolean);
    const buttons = remindOptions(task, now(), defaultTime).map((o) => {
      const b = document.createElement("button");
      b.type = "button";
      b.className = "choice";
      b.innerHTML = '<span class="l"></span><span class="w"></span>';
      b.querySelector(".l")!.textContent = o.label;
      b.querySelector(".w")!.textContent = o.label.includes(o.whenLabel) ? "" : o.whenLabel;
      const text = formatReminder(o.reminder);
      const mark = () => b.setAttribute("aria-pressed", String(words().includes(text)));
      b.addEventListener("mousedown", (e) => e.preventDefault()); // keeps the keyboard as it is
      b.addEventListener("click", () => {
        const have = words();
        input.value = (have.includes(text) ? have.filter((w) => w !== text) : [...have, text]).join(", ");
        input.dispatchEvent(new Event("input", { bubbles: true }));
      });
      mark();
      input.addEventListener("input", mark);
      box.append(b);
      return b;
    });
    if (buttons.length) el.querySelector(".praxis-quick-field-wrap")!.after(box);
  }

  private async submit(): Promise<void> {
    const task = this.parsed() as NewTask | undefined;
    if (!task?.title) return;
    const bad = ["project", "when", "deadline", "repeat", "remind", "priority", "tags"].find((f) => this.errors[f]);
    if (bad) {
      if (this.editing !== bad) this.startEdit(bad);
      return;
    }
    const problem = (task.reminders ?? []).map((r) => reminderProblem(task, r)).find(Boolean);
    if (problem) {
      this.message.textContent = problem;
      return;
    }
    const n = now();
    const reminders = remindersBetween(task, n, `${addDays(n.slice(0, 10), 60)} 23:59`, { defaultTime }).map((d) => ({ when: d.when, label: describeMoment(d.when, today()) }));
    const start = task.scheduled ? { date: task.scheduled.date, time: task.scheduled.start } : task.deadline;
    const project = byShort.get((task.projects?.[0] ?? "").toLowerCase())?.[0].title ?? "";
    const error = bridge.add(
      JSON.stringify({ line: this.text(task), added: today(), title: task.title.trim(), project, reminders, start: start ? [start.date, start.time].filter(Boolean).join(" ") : "" }),
    );
    if (error) {
      this.message.textContent = error;
      return;
    }
    this.forceClose();
  }

  onClose(): void {
    super.onClose();
    bridge.close();
  }
}

dark.addEventListener("change", theme);
theme();
const page = new (PhoneQuickAdd as any)({}, model, today(), !!st?.linkDates, () => "today's daily note", async () => undefined);
page.open();

// When the keyboard opens the page gets shorter; keep the box being typed in in view.
window.addEventListener("resize", () => {
  const a = document.activeElement as HTMLElement | null;
  if (a && /^(INPUT|TEXTAREA)$/.test(a.tagName)) a.scrollIntoView({ block: "nearest" });
});
// A tap outside the card closes it, as for any Android dialog.
document.querySelector(".scrim")!.addEventListener("click", () => bridge.close());
