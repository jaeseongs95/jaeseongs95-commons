// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The texts shown in root that a person cannot read to their end, because they reach past right or an element up to root cuts
// them off. hidden selects what only a screen reader tells.
// A text that can be scrolled to is readable, and so is one shortened on purpose by an element inside root (an
// ellipsis, a number of lines or a faded edge) when a person without a mouse gets to the whole text, too: it is a link or the
// summary that leads to it, or a button beside it copies it.
function cutText(root, right, hidden) {
  const cut = [];
  // the link or button may be around the text or be it; the button that copies a text stands beside it, with the word about the
  // copy after it; the button that shows the whole text stands after it
  const reached = (el) => {
    const next = el.nextElementSibling;
    return el.closest("a[href], button, summary") || el.querySelector(":scope > a[href], :scope > button")
        || el.parentElement.querySelector(":scope > span > button + output")
        || next?.matches("button[aria-expanded]") || next?.querySelector(":scope > button[aria-expanded]");
  };
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    const parent = node.parentElement;
    if (!node.data.trim() || !parent.checkVisibility({ visibilityProperty: true })) continue;
    if (parent.closest(hidden + ", script, style, template, option") || parent.offsetWidth === 1) continue;
    let forReaders = false; // in a box of one pixel, which only a screen reader tells
    for (let el = parent; el && el !== root; el = el.parentElement) {
      forReaders ||= el.offsetWidth === 1 && el.offsetHeight === 1 && getComputedStyle(el).position === "absolute";
    }
    if (forReaders) continue;
    const range = document.createRange();
    range.selectNodeContents(node);
    const rects = [...range.getClientRects()].filter((r) => r.width > 0 && r.height > 0);
    if (rects.length === 0) continue;
    const end = Math.max(...rects.map((r) => r.right));
    const bottom = Math.max(...rects.map((r) => r.bottom));
    let readable = false;
    let over = 0;
    for (let el = parent; el; el = el.parentElement) {
      const style = getComputedStyle(el);
      const box = el.getBoundingClientRect();
      const scrolls = [style.overflowX, style.overflowY].some((value) => value === "auto" || value === "scroll");
      const shortened = el !== root && style.display !== "inline"
          && (style.textOverflow === "ellipsis" || style.webkitLineClamp !== "none" || style.maskImage !== "none");
      if (scrolls || shortened && reached(el)) { readable = true; break; }
      if (style.display !== "inline" && ["hidden", "clip"].includes(style.overflowX)) {
        over = Math.max(over, end - box.right);
      }
      if (style.display !== "inline" && ["hidden", "clip"].includes(style.overflowY)) {
        over = Math.max(over, bottom - box.bottom - 3);
      }
      // what is fixed in the window is not cut off by the boxes around it
      if (el === root || style.position === "fixed") break;
    }
    if (!readable) { over = Math.max(over, end - right); }
    if (over > 1.5) {
      cut.push(node.data.trim() + "(over=" + Math.round(over) + ") in " + parent.outerHTML.replace(/\s+/g, " "));
    }
  }
  return cut;
}
