// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Walks the screens of an application on the stand-in browser and holds them to the rules of use: what destroys asks first,
// typed input is not lost, a narrowed empty list offers the way back, no tab repeats an item of the menu, and a control that
// shows only a sign has a name. The screens, the words of the application and the names of what destroys are the caller's.
// Names that the walk of the installed product has for the same thing (commons-test-browser) are used here too.
import { act, screen, waitFor, within } from "@testing-library/react";
import type { Device } from "../core/types.js";
import type { Harness, Opened, PageData } from "./harness.js";

/** A screen to walk. */
export interface WalkScreen {
  /** The name by which findings tell it; no two screens of a walk have the same. */
  name: string;
  /** The data of the page, which also holds what the screen needs to show every way of it, such as long lists. */
  page: PageData;
}

/** The names of the controls that the walk knows, in the language of the page that is open. */
export interface WalkWords {
  /** The question over typed input, and its two answers. */
  question: string;
  keep: string;
  discard: string;
  cancel: string;
  close: string;
  /** The ways back from a narrowed list, as buttons or links. */
  resets: readonly string[];
  /** The name of the navigation that holds the menu, and of the one that says where the screen is. */
  navigation: string;
  location: string;
  /** The names (or starts of names) of what stands in the head of a phone and is no action of the page, such as the search. */
  headLeft: readonly string[];
}

export interface WalkDanger {
  /** What the names of the actions that take something away say; an action with `data-danger` counts without it. */
  names: RegExp;
  /** An action that is taken back with one choice where it was taken, so it needs no question. */
  restoredInPlace?: (name: string, inDialog: boolean) => boolean;
}

export interface WalkEmpty {
  /** Whether the server narrows the list of this screen, such as by filters. */
  narrows: (screen: WalkScreen) => boolean;
  /**
   * The page as the server gives it when its filters let no row through. `parameters` are those that the search boxes of the
   * screen put into the address, which a sample has no field for while they are not set.
   */
  filtered: (screen: WalkScreen, parameters: readonly string[]) => PageData;
}

export interface WalkOptions<App extends object> {
  /** Opens the pages, from the harness of the application. */
  open: Harness<App>["openPage"];
  screens: readonly WalkScreen[];
  /** The devices on which every screen is walked; one call for each lets them run at the same time. */
  devices: readonly Device[];
  /** The languages in which the tabs are told apart from the menu, as `app.locale` of the pages. */
  locales: readonly string[];
  /** Read after each page is open, so that it gives the words of the language of that page. */
  words: () => WalkWords;
  danger: WalkDanger;
  empty: WalkEmpty;
}

/** Something that is wrong on a screen. */
export interface Finding {
  screen: string;
  device: Device;
  /** The names of what was pressed to get there, empty for the screen as it opens. */
  trail: string[];
  /** What kind of thing is wrong. */
  check: string;
  /** What is wrong, in full. */
  detail: string;
}

export interface Unit {
  screen: string;
  device: Device;
}

/** What a walk did and found. A test asserts what was reached as well, so that a walk that reaches nothing does not pass. */
export interface WalkReport {
  findings: Finding[];
  walked: Unit[];
  /** Those of them with nothing to press, no part to open, no form that can be left and no search. */
  nothingToOpen: Unit[];
  /** The screens on which an action that destroys something was pressed. */
  destroying: string[];
  /** The screens with a search of the browser that left rows out. */
  searched: string[];
  /** The screens whose narrowed list was looked at. */
  serverFiltered: string[];
  /** The screens without a menu. */
  withoutMenu: string[];
  /** How many forms in dialogs and on pages were left with typed input. */
  dialogForms: number;
  pageForms: number;
  /** How many tabs that lead to an address were compared with the menu, and how many controls with a sign only were looked at. */
  tabsCompared: number;
  signs: number;
}

/** One finding as a text, with everything that it says. */
export const describeFinding = ({ screen: name, device, trail, check, detail }: Finding): string =>
  `[${name}] [${device}] pressed: ${trail.length === 0 ? "(nothing)" : trail.join(" > ")}\n  ${check}: ${detail}`;

/** What the walk types to find no row. */
const NOTHING = "zzzz-no-such-row";
/** A dialog that an action of a dialog opens is followed once more, not further. */
const DEEPEST = 3;
const MENU_BUTTON = 'button[aria-haspopup="menu"]:not(:disabled)';
/** Items that lead to another address are links and are left out. */
const ITEM = '[role=menuitem]:not(a):not([aria-disabled="true"])';
const SELECTION = "tbody input[type=checkbox], li input[type=checkbox]";
/** The fields that a form sends and that a person types into; a search inside a form has no name. */
const TYPED =
  'input[name]:is(:not([type]), [type=text], [type=password], [type=number]):not([readonly], :disabled), textarea[name]:not([readonly], :disabled)';
/** What a form can lose besides typed text. */
const CHOSEN = "input[name]:is([type=checkbox], [type=radio]):not(:checked, :disabled), select[name]:not(:disabled)";

const escaped = (text: string) => text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
/** A name, with or without a count after it. */
const named = (name: string) => new RegExp(`^${escaped(name)}(\\s*[\\d,.]+.*)?$`);
const pathOf = (link: Element) => new URL(link.getAttribute("href")!, location.href).pathname;
const nameOf = (element: Element) => (element.getAttribute("aria-label") ?? element.textContent ?? "").replace(/\s+/g, " ").trim();

/** The open dialogs, the newest one last. */
const dialogs = () =>
  [...document.querySelectorAll<HTMLElement>('[role=dialog][aria-modal="true"], [role=alertdialog]')].filter(
    (one) => !one.closest("[data-ending-style]"),
  );
/** Where the reader is: an open modal dialog hides the main part from a screen reader, so its parts are those of the dialog. */
const main = () => dialogs().at(-1) ?? screen.getByRole("main");
/** What is on the screen now: not in a part that is kept hidden or is leaving. */
const shown = <T extends Element>(scope: Element, selector: string): T[] =>
  [...scope.querySelectorAll<T>(selector)].filter((one) => !one.closest("[hidden], [inert], [data-ending-style]"));

const frames = () => act(() => new Promise<void>((done) => requestAnimationFrame(() => requestAnimationFrame(() => done()))));

/**
 * jsdom gives a frame every 16 ms, and a walk waits for thousands of them. Here a frame is the next turn of the event loop: what
 * asked for one still runs in the order in which it asked. Returns what puts the frames of the browser back.
 */
function quickFrames(): () => void {
  const request = window.requestAnimationFrame;
  const cancel = window.cancelAnimationFrame;
  let last = 0;
  const cancelled = new Set<number>();
  window.requestAnimationFrame = (callback) => {
    const id = (last += 1);
    setImmediate(() => {
      if (!cancelled.delete(id)) callback(performance.now());
    });
    return id;
  };
  window.cancelAnimationFrame = (id) => void cancelled.add(id);
  return () => {
    window.requestAnimationFrame = request;
    window.cancelAnimationFrame = cancel;
  };
}

/** What a person could tell two states of the screen apart by: the elements, what is typed or chosen, and what the browser keeps. */
function sight(): string {
  const fields = [...document.querySelectorAll<HTMLInputElement>("input, textarea, select")].map((field) => `${field.value}:${field.checked}`);
  return JSON.stringify([document.body.innerHTML, fields, { ...localStorage }, location.href]);
}

/** The words that are seen: without what is hidden from the eye and what is a mere sign. */
function seen(element: Element): string {
  const copy = element.cloneNode(true) as Element;
  copy.querySelectorAll('[aria-hidden="true"], .sr-only, svg').forEach((hidden) => hidden.remove());
  return (copy.textContent ?? "").trim();
}

/** The name that a control without seen words still has for a screen reader. */
function told(element: Element): string {
  const by = (element.getAttribute("aria-labelledby") ?? "")
    .split(" ")
    .map((id) => document.getElementById(id)?.textContent ?? "")
    .join(" ");
  const hidden = [...element.querySelectorAll(".sr-only, img[alt], svg > title")]
    .map((part) => part.getAttribute("alt") ?? part.textContent ?? "")
    .join(" ");
  return [by, element.getAttribute("aria-label"), hidden, element.getAttribute("title")].join(" ").trim();
}

async function choosePart(user: Opened["user"], words: string): Promise<boolean> {
  const tab = shown<HTMLElement>(main(), "[role=tab]").find((one) => one.textContent === words);
  if (!tab) return false;
  await user.click(tab);
  await frames();
  return true;
}

/** Looks at the screen, then at each of its tabs in turn, also the ones inside a tab; `path` are the tabs pressed to get there. */
async function eachPart(user: Opened["user"], look: (path: string[]) => Promise<void> | void): Promise<void> {
  const path: string[] = [];
  await look([]);
  for (;;) {
    const next = shown(main(), "[role=tab]").find((tab) => !path.includes(tab.textContent!));
    if (!next) return;
    path.push(next.textContent!);
    if (!(await choosePart(user, path.at(-1)!))) throw new Error(`the tab ${path.at(-1)} cannot be pressed`);
    await look([...path]);
  }
}

/**
 * The rows of the lists on the screen; a choice of a form, a box or a radio that the form sends by its name, is no row of a
 * list. The box that selects a row has no name, and its row is one.
 */
const listRows = () =>
  shown(main(), "tbody tr, li").filter((row) => !row.querySelector("input[name]:is([type=checkbox], [type=radio])")).length;

const fieldIn = (scope: Element) =>
  shown<HTMLElement>(scope, `form :is(${TYPED})`)[0] ?? shown<HTMLElement>(scope, `form :is(${CHOSEN})`)[0];

async function change(user: Opened["user"], field: HTMLElement) {
  if (field instanceof HTMLSelectElement) {
    const other = [...field.options].find((option) => option.value !== field.value && !option.disabled);
    if (other) await user.selectOptions(field, other);
  } else if (field.matches("[type=checkbox], [type=radio]")) await user.click(field);
  else await user.type(field, "1");
}

const writes = (opened: Opened, from: number) =>
  opened.sent.slice(from).filter((request) => request.method !== "GET").map((request) => `${request.method} ${request.url}`);

/** Something that can be pressed: a button of its own, or an item of the menu behind the button number `menu`. */
interface Trigger {
  path: string[];
  menu: number | null;
  name: string;
  /** A row of the list is selected first, which enables the action on the selected rows. */
  select: boolean;
  destroys: boolean;
}

/**
 * A screen or an open dialog that the walk stands on, from where it goes into one action after another. Its page stays open
 * between them: it is drawn again only when closing what an action opened does not leave the screen as it was.
 */
interface Place {
  /** The actions that led here from the screen. */
  chain: Trigger[];
  opened: Opened | null;
  mark: string;
}

/** What the walk of one report shares. */
class Walker<App extends object> {
  readonly findings: Finding[] = [];
  readonly walked: Unit[] = [];
  readonly nothingToOpen: Unit[] = [];
  readonly destroying = new Set<string>();
  readonly searched = new Set<string>();
  readonly serverFiltered = new Set<string>();
  readonly withoutMenu = new Set<string>();
  dialogForms = 0;
  pageForms = 0;
  tabsCompared = 0;
  signs = 0;
  /** The page that is on the screen; opening another one takes it away. */
  private standing: Opened | null = null;
  private readonly options: WalkOptions<App>;

  constructor(options: WalkOptions<App>) {
    this.options = options;
  }

  private words(): WalkWords {
    return this.options.words();
  }

  private report(one: WalkScreen, device: Device, check: string, detail: string, trail: Trigger[] = []): void {
    this.findings.push({ screen: one.name, device, trail: trail.map((step) => step.name), check, detail });
  }

  private async draw(page: PageData, device: Device, locale?: string): Promise<Opened> {
    const app = locale === undefined ? {} : { app: { locale } as unknown as Partial<App> };
    this.standing = await this.options.open(page, { device, ...app });
    return this.standing;
  }

  private destroys(element: Element): boolean {
    return element.hasAttribute("data-danger") || this.options.danger.names.test(nameOf(element).split(":")[0]!);
  }

  /** The head of a phone stands before the main part and holds the other actions of the page. */
  private headControls(selector: string): HTMLElement[] {
    const head = dialogs().length > 0 ? null : screen.getByRole("main").previousElementSibling;
    if (head?.tagName !== "HEADER") return [];
    const left = this.words().headLeft;
    return shown<HTMLElement>(head, selector).filter((control) => !left.some((name) => nameOf(control).startsWith(name)));
  }

  /** What can be pressed where the reader is: in the open dialog, or on the page with the actions of its head. */
  private controls<T extends HTMLElement>(selector: string): T[] {
    return [...(this.headControls(selector) as T[]), ...shown<T>(main(), selector)];
  }

  /** Presses the trigger on the screen or dialog that is open. False when it is not there a second time. */
  private async press(one: WalkScreen, device: Device, user: Opened["user"], trigger: Trigger, trail: Trigger[]): Promise<boolean> {
    for (const part of trigger.path) {
      if (!(await choosePart(user, part))) {
        this.report(one, device, "gone", `not there a second time: the tab ${part}`, trail);
        return false;
      }
    }
    if (trigger.select) await user.click(shown<HTMLElement>(main(), SELECTION)[0]!);
    if (trigger.menu === null) {
      const button = this.controls("button:not(:disabled)").find((element) => nameOf(element) === trigger.name);
      if (!button) {
        this.report(one, device, "gone", `not there a second time: the button ${trigger.name}`, trail);
        return false;
      }
      await user.click(button);
    } else {
      await user.click(this.controls(MENU_BUTTON)[trigger.menu]!);
      const list = await screen.findByRole("menu");
      const item = [...list.querySelectorAll<HTMLElement>(ITEM)].find((element) => nameOf(element) === trigger.name);
      if (!item) {
        this.report(one, device, "gone", `not there a second time: the menu item ${trigger.name}`, trail);
        return false;
      }
      await user.click(item);
    }
    await frames();
    return true;
  }

  /** The buttons and menu items of the screen or of the open dialog, each once: the rows of a list repeat the same ones. */
  private async triggers(
    one: WalkScreen,
    device: Device,
    user: Opened["user"],
    trail: Trigger[],
    look: () => Promise<void>,
  ): Promise<Trigger[]> {
    const found = new Map<string, Trigger>();
    const inDialog = dialogs().length > 0;
    await eachPart(user, async (path) => {
      await look();
      let select = false;
      const disabled = () => (inDialog ? [] : shown(main(), "button:disabled").filter((button) => this.destroys(button)));
      if (disabled().length > 0) {
        const box = shown<HTMLElement>(main(), SELECTION)[0];
        if (box) {
          await user.click(box);
          select = true;
        }
        for (const button of disabled()) {
          this.report(one, device, "never-enabled", `"${nameOf(button)}" is never enabled, so what it asks is not known`, trail);
        }
      }
      const add = (element: Element, menu: number | null) => {
        const name = nameOf(element);
        // the name after a colon says which row the control belongs to
        const key = `${menu === null ? "button" : "item"} ${name.split(":")[0]}`;
        if (!found.has(key)) found.set(key, { path, menu, name, select, destroys: this.destroys(element) });
      };
      for (const button of this.controls<HTMLButtonElement>("button:not(:disabled):not([role=tab])")) {
        if (button.hasAttribute("aria-haspopup") && button.getAttribute("aria-haspopup") !== "dialog") continue;
        // closing and cancelling are looked at with the forms; a button that sends its form is the form itself
        const words = this.words();
        const leaves = inDialog && [words.close, words.cancel].includes(nameOf(button));
        const sends = button.getAttribute("type") === "submit" && !this.destroys(button);
        if (!leaves && !sends) add(button, null);
      }
      const menus = this.controls(MENU_BUTTON).length;
      for (let menu = 0; menu < menus; menu += 1) {
        await user.click(this.controls(MENU_BUTTON)[menu]!);
        const list = await screen.findByRole("menu");
        for (const item of list.querySelectorAll(ITEM)) add(item, menu);
        await user.keyboard("{Escape}");
        await waitFor(() => {
          if (screen.queryByRole("menu")) throw new Error("the menu is still open");
        });
      }
    });
    return [...found.values()];
  }

  private resetsIn(scope: HTMLElement): HTMLElement[] {
    return this.words().resets.flatMap((name) => [
      ...within(scope).queryAllByRole("button", { name }),
      ...within(scope).queryAllByRole("link", { name }),
    ]);
  }

  /** A search that the browser answers: the list that it empties offers the way back, and that brings the rows back. */
  private async searches(one: WalkScreen, device: Device, user: Opened["user"], trail: Trigger[]): Promise<void> {
    const boxes = shown(main(), "search input").length;
    for (let box = 0; box < boxes; box += 1) {
      const input = () => shown<HTMLInputElement>(main(), "search input")[box];
      const before = listRows();
      await user.type(input()!, NOTHING);
      // a search that the server answers changes nothing before Enter
      if (listRows() < before) {
        this.searched.add(one.name);
        const reset = shown<HTMLElement>(main(), "[data-empty]").flatMap((empty) => this.resetsIn(empty))[0];
        if (!reset) this.report(one, device, "empty-without-reset", "the narrowed empty list offers no reset", trail);
        else {
          await user.click(reset);
          if (listRows() !== before || input()?.value !== "") {
            this.report(one, device, "empty-without-reset", "the reset does not bring the list back", trail);
          }
        }
      }
      const left = input();
      // without its box the person cannot take the words back, and the boxes after it cannot be looked at
      if (!left) {
        this.report(one, device, "empty-without-reset", "the search takes its own box away", trail);
        return;
      }
      await user.clear(left);
    }
  }

  private question(): HTMLElement | null {
    return screen.queryByRole("alertdialog", { name: this.words().question });
  }

  private async keep(user: Opened["user"]) {
    await user.click(screen.getByRole("button", { name: this.words().keep }));
    await frames();
  }

  /**
   * What was typed into a form of the open dialog is not lost: Escape asks first, and each Cancel either asks or leaves the
   * field on the screen as it was, as the Cancel of another small form of the dialog does. A dialog without a form has nothing
   * to lose.
   */
  private async leavesDialog(one: WalkScreen, device: Device, user: Opened["user"], trail: Trigger[]): Promise<void> {
    const box = dialogs().at(-1);
    const field = box && fieldIn(box);
    if (!box || !field) return;
    this.dialogForms += 1;
    await change(user, field);
    const value = () => `${(field as HTMLInputElement).value} ${(field as HTMLInputElement).checked}`;
    const typed = value();
    // a closed dialog that is gone from the page still answers a query inside of it, so it has to be among the open ones
    const stays = () => dialogs().includes(box) && shown(box, "input, textarea, select").includes(field) && value() === typed;
    await user.keyboard("{Escape}");
    await frames();
    if (!this.question()) {
      this.report(one, device, "leaves-typed-input", "Escape closes over typed input", trail);
      return;
    }
    await this.keep(user);
    // by the buttons that were not pressed yet: a Cancel that closes its own small form goes away and moves the ones after it
    const pressed = new Set<HTMLElement>();
    const cancel = this.words().cancel;
    const unpressed = () =>
      shown<HTMLElement>(box, "button").filter((button) => nameOf(button) === cancel && !pressed.has(button));
    for (let way = unpressed().length; way > 0; way -= 1) {
      const button = unpressed()[0];
      if (!button) return;
      pressed.add(button);
      await user.click(button);
      await frames();
      if (this.question()) await this.keep(user);
      else if (!stays()) {
        this.report(one, device, "leaves-typed-input", "Cancel leaves typed input", trail);
        return;
      }
    }
  }

  private cancelsIn(form: HTMLElement): HTMLElement[] {
    const name = this.words().cancel;
    return [...within(form).queryAllByRole("button", { name }), ...within(form).queryAllByRole("link", { name })];
  }

  /** A Cancel beside a form of the page asks before the typed input is lost. */
  private async leavesPage(one: WalkScreen, device: Device, path: string[]): Promise<void> {
    if (dialogs().length > 0) return;
    const forms = () => shown<HTMLFormElement>(main(), "form").filter((form) => fieldIn(form));
    const count = forms().filter((form) => this.cancelsIn(form).length > 0).length;
    for (let index = 0; index < count; index += 1) {
      const { user } = await this.draw(one.page, device);
      for (const part of path) await choosePart(user, part);
      const form = forms().filter((candidate) => this.cancelsIn(candidate).length > 0)[index]!;
      this.pageForms += 1;
      await change(user, fieldIn(form)!);
      await user.click(this.cancelsIn(form)[0]!);
      await frames();
      if (!this.question()) this.report(one, device, "leaves-typed-input", "Cancel of the form of the page does not ask");
    }
  }

  /** A form that an action has put on the page itself: its Cancel asks too. */
  private async leavesRevealed(one: WalkScreen, device: Device, user: Opened["user"], trail: Trigger[]): Promise<void> {
    const form = shown<HTMLFormElement>(main(), "form").find((candidate) => fieldIn(candidate) && this.cancelsIn(candidate).length > 0);
    if (!form) return;
    this.pageForms += 1;
    await change(user, fieldIn(form)!);
    await user.click(this.cancelsIn(form)[0]!);
    await frames();
    if (!this.question()) this.report(one, device, "leaves-typed-input", "Cancel of the form that opened on the page does not ask", trail);
  }

  /** The page at the place: the one that is open when what was opened from there closes again, and otherwise a new one. */
  private async standAt(one: WalkScreen, device: Device, place: Place): Promise<Opened> {
    if (place.opened && place.opened === this.standing) {
      // a question first, then the dialog under it
      for (let step = 0; step < 4 && sight() !== place.mark; step += 1) {
        const discard = screen.queryByRole("button", { name: this.words().discard });
        // with nothing left to close, the page is still putting itself back: what was behind a dialog is inert a little longer
        if (discard) await place.opened.user.click(discard);
        else if (dialogs().length > 0 || screen.queryByRole("menu")) await place.opened.user.keyboard("{Escape}");
        await frames();
      }
      if (sight() === place.mark) return place.opened;
    }
    const opened = await this.draw(one.page, device);
    for (const [index, step] of place.chain.entries()) {
      await this.press(one, device, opened.user, step, place.chain.slice(0, index + 1));
    }
    place.opened = opened;
    place.mark = sight();
    return opened;
  }

  /** Presses the trigger from the place, looks at what it does and opens, and follows the actions of a dialog that it opens. */
  private async follow(one: WalkScreen, device: Device, place: Place, trigger: Trigger): Promise<void> {
    const chain = [...place.chain, trigger];
    const opened = await this.standAt(one, device, place);
    const before = dialogs();
    const words = this.words();
    const cancels = () => screen.queryAllByRole("button", { name: words.cancel }).length;
    const waysBefore = cancels();
    const sent = opened.sent.length;
    const inPlace = this.options.danger.restoredInPlace?.(trigger.name, before.length > 0) ?? false;
    for (const part of trigger.path) await choosePart(opened.user, part);
    // a button inside a form edits what is not sent yet, so it needs no question as long as it writes nothing
    const inForm = trigger.menu === null && shown(main(), "form button").some((button) => nameOf(button) === trigger.name);
    if (!(await this.press(one, device, opened.user, trigger, chain))) return;
    const asked = dialogs().some((box) => !before.includes(box)) || cancels() > waysBefore;
    if (trigger.destroys) {
      this.destroying.add(one.name);
      if (inPlace) return;
      const written = writes(opened, sent);
      if (written.length > 0) this.report(one, device, "destroys-without-asking", `sends ${written.join(", ")}`, chain);
      else if (!asked && !inForm) this.report(one, device, "destroys-without-asking", "asks nothing", chain);
    }
    if (!asked) return;
    // A question (an alert dialog) is what stands before an action: its confirming button sends because the person was asked,
    // so it is not followed as an action of its own. Until it is answered nothing is written.
    if (dialogs().some((box) => !before.includes(box) && box.getAttribute("role") === "alertdialog")) {
      const written = writes(opened, sent);
      if (!trigger.destroys && written.length > 0) {
        this.report(one, device, "destroys-without-asking", `sends ${written.join(", ")} before its question is answered`, chain);
      }
      await this.leavesDialog(one, device, opened.user, chain);
      return;
    }
    // what destroys something is asked about by its own dialog, whose reason is typed input as well; a dialog that another action
    // opens has actions of its own, which are followed once more
    if (!trigger.destroys && chain.length < DEEPEST && dialogs().length > 0) {
      // the dialog as the action opened it, which its actions start from
      const here: Place = { chain, opened, mark: sight() };
      const inner = await this.triggers(one, device, opened.user, chain, () => this.searches(one, device, opened.user, chain));
      for (const next of inner) await this.follow(one, device, here, next);
      // last, as it types into the forms of the dialog
      const { user } = await this.standAt(one, device, here);
      await eachPart(user, () => this.leavesDialog(one, device, user, chain));
      return;
    }
    if (dialogs().length === 0) await this.leavesRevealed(one, device, opened.user, chain);
    else await this.leavesDialog(one, device, opened.user, chain);
  }

  /** Every part of the screen, every action, the dialogs that they open and their forms. */
  private async actions(one: WalkScreen, device: Device): Promise<void> {
    const paths: string[][] = [];
    const forms = this.dialogForms + this.pageForms;
    let searches = 0;
    await eachPart((await this.draw(one.page, device)).user, (path) => {
      paths.push(path);
      searches += shown(main(), "search input").length;
    });
    const first = (await this.draw(one.page, device)).user;
    const found = await this.triggers(one, device, first, [], async () => {});
    for (const path of paths) {
      const opened = await this.draw(one.page, device);
      for (const part of path) await choosePart(opened.user, part);
      await this.searches(one, device, opened.user, []);
      await this.leavesPage(one, device, path);
    }
    const root: Place = { chain: [], opened: null, mark: "" };
    for (const trigger of found) await this.follow(one, device, root, trigger);
    if (found.length === 0 && paths.length === 1 && searches === 0 && this.dialogForms + this.pageForms === forms) {
      this.nothingToOpen.push({ screen: one.name, device });
    }
  }

  /** The parameters that the search boxes of the screen put into the address. */
  private async textParameters(one: WalkScreen, device: Device): Promise<string[]> {
    const boxes: { path: string[]; box: number }[] = [];
    await eachPart((await this.draw(one.page, device)).user, (path) => {
      shown(main(), "search input").forEach((_, box) => boxes.push({ path, box }));
    });
    const names = new Set<string>();
    // each box on a screen of its own: what was searched can take the box, or the part that holds it, away
    for (const { path, box } of boxes) {
      const opened = await this.draw(one.page, device);
      for (const part of path) await choosePart(opened.user, part);
      const input = shown<HTMLInputElement>(main(), "search input")[box];
      if (!input) throw new Error(`there is no search box ${box} of ${path.join(" > ")}`);
      const sent = opened.sent.length;
      await opened.user.type(input, `${NOTHING}{Enter}`);
      await opened.answered();
      for (const request of opened.sent.slice(sent)) {
        for (const [name, value] of new URL(request.url, location.href).searchParams) if (value === NOTHING) names.add(name);
      }
    }
    return [...names];
  }

  /** A list that the server narrowed to nothing says so and offers the way back. */
  private async narrowedByServer(one: WalkScreen, device: Device): Promise<void> {
    if (!this.options.empty.narrows(one)) return;
    const parameters = await this.textParameters(one, device);
    const { user } = await this.draw(this.options.empty.filtered(one, parameters), device);
    await eachPart(user, () => {
      // the filters say that they narrow by offering the way back: a part without it has no filter that is set
      if (this.resetsIn(main()).length === 0) return;
      this.serverFiltered.add(one.name);
      const empties = shown<HTMLElement>(main(), "[data-empty]");
      if (empties.length === 0) {
        this.report(one, device, "empty-without-reset", "the narrowed list is empty without an empty state");
      }
      if (empties.some((empty) => this.resetsIn(empty).length === 0)) {
        this.report(one, device, "empty-without-reset", "the filtered empty list offers no reset");
      }
    });
  }

  /** No tab is a second way to what an item of the menu leads to. */
  private async tabsAndMenu(one: WalkScreen, device: Device, locale: string): Promise<void> {
    // the menu of a desktop stands open and names every place; the other devices lead to the same ones
    await this.draw(one.page, "desktop", locale);
    const menu = screen.queryByRole("navigation", { name: this.words().navigation });
    if (!menu) {
      this.withoutMenu.add(one.name);
      return;
    }
    const items = within(menu)
      .getAllByRole("link")
      .map((link) => ({ name: (link.textContent ?? "").replace(/[\d,]+$/, "").trim(), path: pathOf(link) }))
      .filter((item) => item.name !== "");
    const { user } = await this.draw(one.page, device, locale);
    const placeName = this.words().location;
    await eachPart(user, () => {
      // a tab that shows a part of this screen in place leads nowhere; a tab that is a link is a second way when it leads where
      // the menu item of its name leads. The place of the screen above its title leads back up and is no tab.
      const tabs = shown(main(), "nav a[href], a[role=tab][href]").filter(
        (tab) => tab.closest("nav")?.getAttribute("aria-label") !== placeName,
      );
      for (const tab of tabs) {
        this.tabsCompared += 1;
        const item = items.find((entry) => named(entry.name).test((tab.textContent ?? "").trim()));
        if (item && pathOf(tab) === item.path) {
          this.report(one, device, "tab-and-menu", `${locale}: the tab "${tab.textContent}" leads where the menu item does`);
        }
      }
    });
  }

  /** A button or link that shows only a sign has a name for a screen reader. */
  private async signNames(one: WalkScreen, device: Device): Promise<void> {
    const { user } = await this.draw(one.page, device);
    await eachPart(user, () => {
      // the whole document: the bars and the menu of the frame stand outside the main part
      for (const control of shown(document.body, "button, a[href], summary, [role=button]")) {
        if (control.closest('[aria-hidden="true"]') || seen(control) !== "") continue;
        this.signs += 1;
        if (told(control) === "") this.report(one, device, "unnamed-control", control.outerHTML);
      }
    });
  }

  async walk(one: WalkScreen, device: Device): Promise<void> {
    this.walked.push({ screen: one.name, device });
    try {
      await this.actions(one, device);
      await this.narrowedByServer(one, device);
      for (const locale of this.options.locales) await this.tabsAndMenu(one, device, locale);
      await this.signNames(one, device);
    } catch (failure) {
      this.report(one, device, "walk-failed", failure instanceof Error ? (failure.stack ?? failure.message) : String(failure));
    }
  }
}

/** Walks every screen on every device and tells what it did and what is wrong. */
export async function walkRules<App extends object>(options: WalkOptions<App>): Promise<WalkReport> {
  if (options.screens.length === 0 || options.devices.length === 0 || options.locales.length === 0) {
    throw new Error("nothing to walk: screens, devices and locales are needed");
  }
  if (new Set(options.screens.map((one) => one.name)).size !== options.screens.length) {
    throw new Error("two screens have one name");
  }
  const walker = new Walker(options);
  const restore = quickFrames();
  try {
    for (const device of options.devices) {
      for (const one of options.screens) await walker.walk(one, device);
    }
  } finally {
    restore();
  }
  return {
    findings: walker.findings,
    walked: walker.walked,
    nothingToOpen: walker.nothingToOpen,
    destroying: [...walker.destroying],
    searched: [...walker.searched],
    serverFiltered: [...walker.serverFiltered],
    withoutMenu: [...walker.withoutMenu],
    dialogForms: walker.dialogForms,
    pageForms: walker.pageForms,
    tabsCompared: walker.tabsCompared,
    signs: walker.signs,
  };
}
