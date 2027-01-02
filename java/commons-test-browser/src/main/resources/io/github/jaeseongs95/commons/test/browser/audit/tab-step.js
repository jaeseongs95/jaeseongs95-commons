// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What the last press of the Tab key reached. The walk ends when it leaves the page or comes back to its first stop; coming
// back to any other stop means that the key cannot get past a part of the page.
function tabStep() {
  const reached = window.__tabbed ??= new Set();
  const el = document.activeElement;
  if (!el || el === document.body || el === reached.values().next().value) return { end: true, reached: reached.size };
  if (reached.has(el)) return { end: true, reached: reached.size, trapped: el.outerHTML.replace(/\s+/g, " ") };
  reached.add(el);
  const box = el.getBoundingClientRect();
  const bar = barAt(box);
  const hidden = box.bottom <= 0 || box.top >= innerHeight || box.right <= 0 || box.left >= innerWidth
    || bar && !bar.contains(el) && !el.contains(bar);
  return { end: false, hidden: hidden ? [el.outerHTML.replace(/\s+/g, " ")] : [] };
}
