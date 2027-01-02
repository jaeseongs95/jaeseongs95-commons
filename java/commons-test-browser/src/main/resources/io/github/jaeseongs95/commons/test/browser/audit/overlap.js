// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The texts and controls that something else lies over, so that a person cannot read or press them: the element at a point of
// theirs is neither they, what holds them, nor what they hold. Looked at are those of the topmost popup, or of the page when
// there is none. Meant to lie over others is a popup alone: a bar that is fixed or sticks leaves room for what is scrolled to
// the middle of the window. What is not seen (the select under a drawn choice) hides nothing. The points are at a quarter, the
// middle and three quarters of the width: the middle alone misses a neighbour over one end, and a point at an edge falls on
// the border of the next one. What is left of a box under 4 pixels is a remainder of clipping, not something to read or press.
function overlap(args) {
  const { settings } = args;
  // the part of a rect of el that is in the window and not clipped by a box around it
  const seen = (el, rect) => {
    let { left, top, right, bottom } = rect;
    left = Math.max(left, 0);
    top = Math.max(top, 0);
    right = Math.min(right, document.documentElement.clientWidth);
    bottom = Math.min(bottom, innerHeight);
    for (let box = el; box && box !== document.body; box = box.parentElement) {
      const style = getComputedStyle(box);
      if (style.display !== "inline" && (style.overflowX !== "visible" || style.overflowY !== "visible")) {
        const around = box.getBoundingClientRect();
        left = Math.max(left, around.left);
        top = Math.max(top, around.top);
        right = Math.min(right, around.right);
        bottom = Math.min(bottom, around.bottom);
      }
      if (style.position === "fixed") break;
    }
    return { left, top, width: right - left, height: bottom - top };
  };
  // beside the text of a field its padding holds what belongs to it, such as the button that empties it
  const written = (el) => {
    const rect = el.getBoundingClientRect();
    const style = getComputedStyle(el);
    return { left: rect.left + parseFloat(style.paddingLeft), right: rect.right - parseFloat(style.paddingRight),
      top: rect.top, bottom: rect.bottom };
  };
  const root = [...document.querySelectorAll(settings.popups)].filter((one) => one.checkVisibility({ visibilityProperty: true })).at(-1)
      ?? document.body;
  const targets = [];
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    if (!node.data.trim()) continue;
    const range = document.createRange();
    range.selectNodeContents(node);
    targets.push({ el: node.parentElement, name: node.data.trim(), rects: () => [...range.getClientRects()] });
  }
  for (const el of root.querySelectorAll("a[href], button, input:not([type=hidden], [type=range]), select, textarea, summary")) {
    const field = el.matches("input:not([type=checkbox], [type=radio]), select, textarea");
    targets.push({ el, name: el.outerHTML.replace(/\s+/g, " "), rects: () => field ? [written(el)] : [...el.getClientRects()] });
  }
  /** Whether the element that is hit keeps a person from what it lies over. */
  const covers = (hit, el) => {
    if (el.contains(hit) || hit.contains(el) || !hit.checkVisibility({ opacityProperty: true })) return false;
    const label = hit.closest("label");
    if (label && (label.control === el || label.contains(el))) return false;
    const layer = hit.closest(settings.popups);
    if (layer && !layer.contains(el)) return false;
    // with large text a table is scrolled sideways, and what is under its fixed column is scrolled out from under it
    const stuck = hit.closest("td, th");
    return !(stuck && parseFloat(getComputedStyle(document.documentElement).fontSize) >= settings.largeTextPixels
        && getComputedStyle(stuck).position === "sticky" && stuck.closest("table") === el.closest("table")
        && stuck.closest("table").parentElement.scrollWidth > stuck.closest("table").parentElement.clientWidth);
  };
  const problems = new Set();
  for (const { el, name, rects } of targets) {
    if (!el.checkVisibility({ visibilityProperty: true, opacityProperty: true })
        || el.closest(settings.hidden + ", script, style, option")
        || el.offsetWidth === 1 || getComputedStyle(el).pointerEvents === "none") continue;
    /** What lies over the line where it is now, and whether all of the line is in sight. */
    const over = (line) => {
      const rect = rects()[line];
      const part = seen(el, rect);
      const whole = part.width > rect.right - rect.left - 1 && part.height > rect.bottom - rect.top - 1;
      if (part.width < 4 || part.height < 4) return { whole, hits: [] };
      return { whole, hits: [0.25, 0.5, 0.75]
        .map((at) => document.elementFromPoint(part.left + part.width * at, part.top + part.height / 2))
        .filter((hit) => hit && covers(hit, el)) };
    };
    const lines = rects().length;
    for (let line = 0; line < lines; line++) {
      // a text of many lines is read line by line. One that is in sight where it is stays there, as most do that follow another
      // one; any other is brought between the bars before it is judged.
      let found = over(line);
      if (!found.whole || found.hits.length > 0) {
        el.scrollIntoView({ block: "center", inline: "center" });
        scrollBy(0, (rects()[line].top + rects()[line].bottom) / 2 - innerHeight / 2);
        found = over(line);
      }
      for (const hit of found.hits) problems.add("covered: " + name + " under " + hit.outerHTML.replace(/\s+/g, " "));
    }
  }
  scrollTo(0, 0);
  return [...problems];
}
