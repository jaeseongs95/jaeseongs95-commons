// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What scrolls the page sideways, with every element that reaches past the window.
const sideways = (width) => {
  const over = document.documentElement.scrollWidth - width;
  if (over <= 0) return [];
  const wide = [...document.querySelectorAll("body *")].filter((el) => el.checkVisibility()
      && el.getBoundingClientRect().right > width + 1).map((el) => el.outerHTML);
  return ["the page scrolls sideways by " + over + ": " + wide.join(" | ")];
};
