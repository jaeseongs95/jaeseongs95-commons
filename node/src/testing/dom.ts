// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What the browsers have and jsdom does not.
import { cleanup, configure } from "@testing-library/react";
import { afterEach, vi } from "vitest";

class Observer {
  observe() {}
  unobserve() {}
  disconnect() {}
  takeRecords() {
    return [];
  }
}

// A dialog that the end of a test takes away gives the focus back two frames later (keepFocus); those frames run here, so that
// they never move the focus of the next test.
const twoFrames = () => new Promise<void>((done) => requestAnimationFrame(() => requestAnimationFrame(() => done())));

let prepared = false;

/**
 * Fills what jsdom lacks and cleans up after each test. A setup file of Vitest calls it once
 * (`test.setupFiles`); a second call in the same document does nothing.
 */
export function prepareDom(): void {
  if (prepared) return;
  prepared = true;
  // waitFor and findBy give up after one second, which a slow runner can pass; this only tells how long a test waits for what
  // never comes, and stays below the time of a whole test.
  configure({ asyncUtilTimeout: 20_000 });

  vi.stubGlobal("ResizeObserver", Observer);
  vi.stubGlobal("IntersectionObserver", Observer);
  vi.stubGlobal("scrollTo", () => {});
  Element.prototype.scrollIntoView ??= () => {};
  Element.prototype.scrollTo ??= () => {};
  Element.prototype.getAnimations ??= () => [];
  // jsdom does not know the search element yet, so React would tell of an unknown tag
  type MakeElement = (this: Document, name: string, options?: ElementCreationOptions) => HTMLElement;
  // read without naming its overloads: only the one for the tags that HTML retired is deprecated, not the method
  const makeElement = Reflect.get(Document.prototype, "createElement") as MakeElement;
  const makeKnownElement: MakeElement = function (name, options) {
    const element = makeElement.call(this, name, options);
    if (name === "search") Object.setPrototypeOf(element, HTMLElement.prototype);
    return element;
  };
  Object.defineProperty(Document.prototype, "createElement", { value: makeKnownElement, configurable: true, writable: true });
  window.matchMedia ??= ((query: string) => ({
    matches: false,
    media: query,
    addEventListener() {},
    removeEventListener() {},
  })) as unknown as typeof window.matchMedia;

  // What a test may put in the place of a part of the browser; each test gets the browser as the file found it.
  const replaceable: [object, string][] = [
    [navigator, "clipboard"],
    [navigator, "connection"],
    [navigator, "credentials"],
    [window, "PublicKeyCredential"],
    [document, "referrer"],
  ];
  const found = replaceable.map(([owner, name]) => Object.getOwnPropertyDescriptor(owner, name));
  afterEach(async () => {
    // without the globals of Vitest the library takes down nothing by itself
    cleanup();
    // jsdom draws its frames by a timer and sets no second one while it waits: one that it set as a fake timer must run, or no
    // frame of a later test ever comes
    if (vi.isFakeTimers()) vi.runOnlyPendingTimers();
    vi.useRealTimers();
    await twoFrames();
    replaceable.forEach(([owner, name], index) => {
      const before = found[index];
      if (before) Object.defineProperty(owner, name, before);
      else Reflect.deleteProperty(owner, name);
    });
    window.history.replaceState(null, "", "/");
  });

  // Enter in a field sends its form by the default button of the form: the first submit button whose form owner it is, also
  // one outside of the form that names it with the form attribute (HTML, implicit submission). user-event looks for that
  // button only inside the form, as the actions of a dialog stood once; this finds it the way the browsers do, and holds back
  // the guess of user-event, so that a form is never sent twice. A disabled default button sends nothing, as in the browsers.
  document.addEventListener(
    "keypress",
    (event) => {
      const field = event.target;
      if (event.key !== "Enter" || !(field instanceof HTMLInputElement) || !field.form) return;
      const form = field.form;
      if (form.querySelector('input[type="submit"], button:not([type]), button[type="submit"]')) return;
      const button = Array.from(form.elements).find(
        (element): element is HTMLButtonElement | HTMLInputElement =>
          (element instanceof HTMLButtonElement || element instanceof HTMLInputElement) && element.type === "submit",
      );
      if (!button) return;
      event.preventDefault();
      if (!button.disabled) button.click();
    },
    true,
  );
}
