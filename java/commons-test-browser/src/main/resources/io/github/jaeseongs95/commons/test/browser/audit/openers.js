// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// overlays(): the popups on the screen with the topmost one last. openers(): what can be pressed to open a part of the topmost
// one, or of the page when there is none: tabs, buttons, the items of a menu or of a list to choose from, boxes to tick. Folds
// are opened on the way. A button that sends a form is left out; one that is off is listed as such and is not pressed. The rows
// of one list are alike, so their controls have one key for all rows that are in the same state; what stands in the navigation
// is alike on every page, and its key starts with "nav:". No name or key is shortened.
function overlays(rules) {
  return [...document.querySelectorAll(rules.popups)]
      .filter((one) => one.checkVisibility({ visibilityProperty: true }) && !one.hasAttribute("data-ending-style"));
}

function plain(text) {
  return (text ?? "").trim().replace(/\s+/g, " ").replace(/\d+/g, "#");
}

function openers(rules) {
  for (const fold of document.querySelectorAll(rules.folds)) fold.open = true;
  const top = overlays(rules).at(-1);
  const within = top ? top.getAttribute("role") + " "
      + plain(top.getAttribute("aria-label") ?? document.getElementById(top.getAttribute("aria-labelledby"))?.textContent) + "/" : "";
  const found = [];
  for (const el of (top ?? document.body).querySelectorAll(rules.openers)) {
    const box = el.matches("input[type=checkbox], input[type=radio]");
    // what a person sees and presses of a box to tick may be its label alone
    const shown = box && el.labels?.[0] || el;
    if (!shown.checkVisibility({ visibilityProperty: true }) || shown.closest("[inert], " + rules.hidden)) continue;
    if (el.type === "submit" && el.form) continue;
    const tab = el.getAttribute("role") === "tab";
    if (tab && el.getAttribute("aria-selected") === "true" || el.type === "radio" && el.checked) continue;
    const popup = el.getAttribute("aria-haspopup") ?? "";
    const name = plain(el.getAttribute("aria-label") || (box ? el.labels?.[0]?.innerText || el.name : el.innerText));
    const off = Boolean(el.disabled) || el.getAttribute("aria-disabled") === "true";
    const row = el.closest(rules.rows);
    const list = row?.parentElement.closest(rules.lists);
    let key;
    if (row) {
      const alike = [...row.querySelectorAll(rules.openers)];
      const states = [row, ...row.querySelectorAll("[" + rules.rowState + "]")]
          .map((one) => one.getAttribute(rules.rowState)).filter((state) => state !== null);
      key = "row of " + plain(list?.getAttribute("aria-label") ?? list?.caption?.textContent) + " [" + states.join() + "] of "
          + alike.length + " " + popup + " " + alike.indexOf(el);
    } else {
      key = (!top && el.closest(rules.navigation) ? "nav:" : "") + name + " " + (el.getAttribute("role") ?? el.type ?? "") + " " + popup;
    }
    found.push({ el, press: shown, key: within + key, name, declares: tab || popup !== "", off });
  }
  return found;
}
