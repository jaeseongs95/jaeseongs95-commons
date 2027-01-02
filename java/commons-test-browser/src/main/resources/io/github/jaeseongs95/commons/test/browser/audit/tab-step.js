// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What the last press of the Tab key reached. The walk ends when it leaves the page or comes back to its first stop; coming
// back to any other stop means that the key cannot get past a part of the page.
const reached = window.__tabbed ??= new Set();
const el = document.activeElement;
if (!el || el === document.body || el === reached.values().next().value) return { end: true, reached: reached.size };
if (reached.has(el)) return { end: true, reached: reached.size, trapped: el.outerHTML.replace(/\s+/g, " ") };
reached.add(el);
const barOf = (one) => {
  while (one && !["fixed", "sticky"].includes(getComputedStyle(one).position)) one = one.parentElement;
  return one;
};
const box = el.getBoundingClientRect();
// of a part that is higher than the window, the middle of what is in it
const middle = box.height < innerHeight ? (box.top + box.bottom) / 2
  : (Math.max(box.top, 0) + Math.min(box.bottom, innerHeight)) / 2;
const bar = barOf(document.elementFromPoint(box.left + box.width / 2, middle));
const hidden = box.bottom <= 0 || box.top >= innerHeight || box.right <= 0 || box.left >= innerWidth
  || bar && !bar.contains(el) && !el.contains(bar);
return { end: false, hidden: hidden ? [el.outerHTML.replace(/\s+/g, " ")] : [] };
