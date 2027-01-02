// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Presses the opener with args.key and remembers what was open and chosen before; false when it is not there.
function press(args) {
  const { key, depth } = args;
  const found = openers(args.rules).find((one) => one.key === key && !one.off);
  if (!found) return false;
  for (const one of overlays(args.rules)) one.dataset.before = "true";
  for (const one of document.querySelectorAll("[data-walk='" + depth + "'], [data-walk-back='" + depth + "']")) {
    delete one.dataset.walk;
    delete one.dataset.walkBack;
  }
  const chosen = found.el.closest("[role=tablist]")?.querySelector("[role=tab][aria-selected=true]");
  if (chosen) chosen.dataset.walkBack = depth;
  found.el.dataset.walk = depth;
  window.__pressed = found.el;
  found.press.scrollIntoView({ block: "center" });
  found.press.click();
  return true;
}
