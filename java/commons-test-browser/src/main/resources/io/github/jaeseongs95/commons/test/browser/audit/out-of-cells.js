// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The words and controls of a table that reach past the right edge of their cell.
function outOfCells() {
  return [...document.querySelectorAll("tbody td")].filter((cell) => cell.checkVisibility()).flatMap((cell) => {
    const edge = cell.getBoundingClientRect().right + 1;
    const walker = document.createTreeWalker(cell, NodeFilter.SHOW_TEXT);
    const shown = [...cell.querySelectorAll("button, a, svg")].map((el) => [el.getBoundingClientRect(), el.tagName]);
    for (let node = walker.nextNode(); node; node = walker.nextNode()) {
      const range = document.createRange();
      range.selectNodeContents(node);
      // a text that ends in an ellipsis says that it is cut
      if (getComputedStyle(node.parentElement).textOverflow !== "ellipsis") {
        shown.push(...[...range.getClientRects()].map((rect) => [rect, node.textContent]));
      }
    }
    return shown.filter(([rect]) => rect.width > 0 && rect.right > edge)
        .map(([rect, what]) => what + " (" + Math.round(rect.right - edge) + "px)");
  });
}
