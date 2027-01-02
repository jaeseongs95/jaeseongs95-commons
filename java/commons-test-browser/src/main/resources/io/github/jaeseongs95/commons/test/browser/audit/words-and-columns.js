// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What a reader of the text and of the lists sees as broken. A word is a run of Latin or Hangul letters, the scripts that are
// written with spaces, and stays on one line. A run of characters without a space that has a digit, _ @ = \, a dot or a slash
// between letters, or ://, is an identifier, an address or a hash, which may break anywhere, as may more than 20 letters in a
// row, a word that is longer than a line at least ten times its font size wide and a name that is cut to one line. A heading
// of a list stands over its values: at their left edge, or at their right edge in a column that ends there. A row of a list
// with no part opened is not higher than a few lines, and a button does not stay on the screen while the fields of its form
// are folded away.
const wordsAndColumns = () => {
  const { hidden, shortened, column, columnName, columnHead, longestRow } = args.settings;
  const found = [];
  const shown = (el) => el.checkVisibility({ visibilityProperty: true });
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  const range = document.createRange();
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    const parent = node.parentElement;
    if (!shown(parent) || parent.offsetWidth === 1
        || parent.closest(hidden + ", script, style, template, option, pre, code, " + shortened)) continue;
    range.selectNodeContents(node);
    if (range.getClientRects().length < 2) continue;
    for (const token of node.data.matchAll(/\S+/g)) {
      if (/[\p{N}_@=\\]|:\/\/|\p{L}[./]\p{L}/u.test(token[0])) continue;
      for (const word of token[0].matchAll(/[\p{Script=Latin}\p{Script=Hangul}]{2,}/gu)) {
        if (word[0].length > 20) continue;
        range.setStart(node, token.index + word.index);
        range.setEnd(node, token.index + word.index + word[0].length);
        const pieces = [...range.getClientRects()].filter((r) => r.width > 0);
        if (new Set(pieces.map((r) => Math.round(r.top))).size < 2) continue;
        // a word that is longer than a line breaks, unless the line itself is only a few characters wide
        let block = parent;
        while (getComputedStyle(block).display === "inline") block = block.parentElement;
        const style = getComputedStyle(block);
        const line = block.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight);
        const long = pieces.reduce((sum, r) => sum + r.width, 0) > line && line >= 10 * parseFloat(style.fontSize);
        if (!long) found.push("a word broken in the middle: " + word[0] + " in " + parent.cloneNode(false).outerHTML);
      }
    }
  }
  // the left and the right edge of what an element shows, without what only a screen reader tells
  const edges = (el) => {
    const boxes = [];
    const texts = document.createTreeWalker(el, NodeFilter.SHOW_TEXT);
    for (let node = texts.nextNode(); node; node = texts.nextNode()) {
      if (!node.data.trim() || !shown(node.parentElement) || node.parentElement.closest(hidden)) continue;
      range.selectNodeContents(node);
      boxes.push(...range.getClientRects());
    }
    for (const child of el.querySelectorAll("svg, input, button, a, [aria-hidden]")) {
      if (shown(child) && !child.closest(hidden)) boxes.push(child.getBoundingClientRect());
    }
    const wide = boxes.filter((box) => box.width > 0);
    return wide.length && [Math.min(...wide.map((box) => box.left)), Math.max(...wide.map((box) => box.right))];
  };
  for (const table of document.querySelectorAll("table:has(" + column + ")")) {
    if (!shown(table)) continue;
    const rows = [...table.tBodies[0].rows];
    for (const head of table.querySelectorAll(column)) {
      const side = getComputedStyle(head).textAlign === "right" ? 1 : 0;
      const title = edges(head.querySelector(columnHead));
      const value = rows.map((row) => edges(row.cells[head.cellIndex])).find(Boolean);
      // a badge or a button keeps a few pixels between its edge and its words
      if (title && value && Math.abs(title[side] - value[side]) > 12) {
        found.push("the heading " + head.getAttribute(columnName) + " stands " + Math.round(Math.abs(title[side] - value[side]))
            + " beside its values");
      }
    }
    for (const row of rows) {
      // a part of a row that the person opened makes it as high as what it shows
      const opened = row.querySelector("details[open], button[aria-expanded=true]:not([aria-haspopup])");
      if (row.offsetHeight > longestRow && !opened) found.push("a row of " + row.offsetHeight + " pixels: " + row.textContent);
    }
  }
  for (const button of document.querySelectorAll("button, input[type=submit]")) {
    if (button.type === "submit" && shown(button) && button.form?.closest("details:not([open])")
        && !button.closest("details:not([open])")) {
      found.push("a button of a folded form: " + button.textContent);
    }
  }
  return found;
};
