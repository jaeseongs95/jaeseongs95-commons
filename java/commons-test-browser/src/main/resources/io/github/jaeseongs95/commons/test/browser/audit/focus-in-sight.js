// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The controls of the content that get the focus behind a bar that is fixed or sticks.
const covered = [];
let focused = 0;
// the fixed or sticky part of the page that el belongs to
const barOf = (el) => {
  let bar = el;
  while (bar && !["fixed", "sticky"].includes(getComputedStyle(bar).position)) bar = bar.parentElement;
  return bar;
};
const controls = [...document.querySelectorAll(
  ":is(" + args.settings.content + ") :is(a[href], button, input, select, textarea, summary, [tabindex='0'])")];
for (const el of [...controls, ...controls.toReversed()]) {
  if (el.disabled || el.type === "hidden" || !el.checkVisibility({ visibilityProperty: true })) continue;
  el.focus();
  if (document.activeElement !== el) continue;
  focused++;
  const box = el.getBoundingClientRect();
  // of a part that is higher than the window, the middle of what is in it
  const middle = box.height < innerHeight ? (box.top + box.bottom) / 2
    : (Math.max(box.top, 0) + Math.min(box.bottom, innerHeight)) / 2;
  const bar = barOf(document.elementFromPoint(box.left + box.width / 2, middle));
  if (box.bottom <= 0 || box.top >= innerHeight || bar && !bar.contains(el)) {
    covered.push("a bar hides the control that has the focus: " + el.outerHTML.replace(/\s+/g, " "));
  }
}
return focused === 0 ? ["no control of the content takes the focus"] : [...new Set(covered)];
