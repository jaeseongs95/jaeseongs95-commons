// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The fixed or sticky part of the page that lies over the middle of box, or nothing.
function barAt(box) {
  // of a part that is higher than the window, the middle of what is in it
  const middle = box.height < innerHeight ? (box.top + box.bottom) / 2
    : (Math.max(box.top, 0) + Math.min(box.bottom, innerHeight)) / 2;
  let bar = document.elementFromPoint(box.left + box.width / 2, middle);
  while (bar && !["fixed", "sticky"].includes(getComputedStyle(bar).position)) bar = bar.parentElement;
  return bar;
}
