// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What can be opened in the state as it is, and the mark of that state: what a person sees and what the browser keeps. The
// folds that were shut are shut again. What it looks like is told beside the mark: the markup without the names that the
// elements call each other by, which differ from one drawing to the next, and where the popups lie. The query of the address is
// no part of it, nor is what the browser keeps: what they change is seen. Under a popup nothing is looked at or pressed, so with
// one open only the popups tell what the state looks like. Both are told as digests: they are only compared, and the whole of a
// long page would cross to the test at every press.
async function digest(value) {
  const bytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(JSON.stringify(value)));
  return btoa(String.fromCharCode(...new Uint8Array(bytes)));
}

async function state(args) {
  const shut = [...document.querySelectorAll("details:not([open])")];
  const found = openers(args.rules).map(({ key, name, declares, off }) => ({ key, name, declares, off }));
  const told = ["aria-selected", "aria-expanded", "aria-checked", "aria-pressed", "aria-sort", "aria-disabled", "disabled"];
  const fields = (root) => [...root.querySelectorAll("input, select, textarea")].map((field) => [field.value, field.checked]);
  const kept = [{ ...localStorage }, { ...sessionStorage }];
  const blocked = Boolean(window.__blocked);
  const popups = overlays(args.rules);
  const shown = [found.map((one) => one.key), popups.length, document.body.innerText,
      [...document.querySelectorAll(told.map((name) => "[" + name + "]").join())]
          .map((el) => told.map((name) => el.getAttribute(name)).join()),
      fields(document)];
  const mark = [location.href, blocked, shown, kept];
  for (const fold of shut) fold.open = false;
  const names = / (?:id|for|aria-(?:labelledby|describedby|controls|owns|activedescendant))="[^"]*"/g;
  const html = (el) => el.outerHTML.replace(names, "");
  const looks = popups.length === 0 ? [location.pathname, shown, html(document.body)] : [location.pathname,
      document.documentElement.cloneNode(false).outerHTML, popups.map((popup) => {
        const at = popup.getBoundingClientRect();
        return [html(popup), fields(popup), at.x, at.y, at.width, at.height];
      })];
  return { openers: found, mark: await digest(mark), looks: await digest(looks) };
}
