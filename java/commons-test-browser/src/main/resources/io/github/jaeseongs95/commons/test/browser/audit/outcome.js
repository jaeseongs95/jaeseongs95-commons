// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What the last press opened: a menu, a popup window, a tab, a fold, or nothing of these.
function outcome(args) {
  const fresh = overlays(args.rules).filter((one) => !one.dataset.before).at(-1);
  if (fresh) {
    fresh.dataset.depth = args.depth;
    return fresh.getAttribute("role") === "menu" ? "menu" : "dialog";
  }
  const pressed = window.__pressed;
  if (pressed.getAttribute("role") === "tab") return pressed.getAttribute("aria-selected") === "true" ? "tab" : "nothing";
  return pressed.getAttribute("aria-expanded") === "true" && !pressed.hasAttribute("aria-haspopup") ? "fold" : "nothing";
}
