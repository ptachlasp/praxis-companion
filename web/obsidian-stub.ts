// The few Obsidian names Praxis's shared UI code touches, for the app's Quick add page, and the
// helpers Obsidian adds to every element (createDiv, addClass, setText…).
import { ICONS } from "./icons";
/* eslint-disable @typescript-eslint/no-explicit-any */
const P = HTMLElement.prototype as any;
function opts(el: HTMLElement, o: any) {
  if (typeof o === "string") { el.className = o; return el; }
  o = o || {};
  if (o.cls) el.className = Array.isArray(o.cls) ? o.cls.join(" ") : o.cls;
  if (o.text !== undefined) el.textContent = o.text;
  if (o.type) el.setAttribute("type", o.type);
  if (o.attr) for (const [k, v] of Object.entries(o.attr)) el.setAttribute(k, String(v));
  return el;
}
P.createEl = function (t: string, o: any) { const el = opts(document.createElement(t), o); this.appendChild(el); return el; };
P.createDiv = function (o: any) { return this.createEl("div", o); };
P.createSpan = function (o: any) { return this.createEl("span", o); };
// Obsidian's global makers and the active window, which Praxis's code uses since 0.9.
(Node.prototype as any).instanceOf = function (type: any) { return this instanceof type; };
Object.assign(window, {
  createEl: (t: string, o?: any) => opts(document.createElement(t), o),
  createDiv: (o?: any) => opts(document.createElement("div"), o),
  createSpan: (o?: any) => opts(document.createElement("span"), o),
  activeDocument: document,
  activeWindow: window,
});
P.empty = function () { this.innerHTML = ""; };
P.addClass = function (...c: string[]) { this.classList.add(...c); };
P.removeClass = function (...c: string[]) { this.classList.remove(...c); };
P.toggleClass = function (c: string, v?: boolean) { this.classList.toggle(c, v); };
P.hasClass = function (c: string) { return this.classList.contains(c); };
P.setAttr = function (k: string, v: string) { this.setAttribute(k, v); };
P.setText = function (t: string) { this.textContent = t; };
P.appendText = function (t: string) { this.append(document.createTextNode(t)); };
export class Component {}
/** Quick add runs as the page's own card: the window is `.sheet`, already in the page (0.2.0). */
export class Modal {
  modalEl = document.querySelector<HTMLElement>(".sheet")!;
  contentEl = document.querySelector<HTMLElement>("#content")!;
  constructor(public app: unknown) {}
  onOpen(): void {}
  onClose(): void {}
  open(): void { this.onOpen(); }
  close(): void { this.onClose(); }
}
// Named by parts of Praxis that Quick add imports from but never runs here.
export class ItemView {}
export class Menu {}
export class Notice {}
export class FuzzySuggestModal {}
export class AbstractInputSuggest {}
export const requestUrl = async (): Promise<never> => { throw new Error("not in the app"); };
export class PluginSettingTab {}
export class Setting {}
export class TFile {}
export class TFolder {}
export class WorkspaceLeaf {}
export class App {}
export const Platform = { isMobile: true, isPhone: true, isDesktop: false, isDesktopApp: false };
export const MarkdownRenderer = { render: async () => {} };
export function setIcon(el: HTMLElement, name: string): void {
  el.dataset.icon = name;
  if (!ICONS[name]) return;
  el.innerHTML = `<svg class="svg-icon" viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${ICONS[name]}</svg>`;
}
export function getIcon(): null {
  return null;
}
export function getIconIds(): string[] {
  return [];
}
