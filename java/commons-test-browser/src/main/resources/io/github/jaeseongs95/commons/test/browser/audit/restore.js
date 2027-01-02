// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Puts the theme, the focus and the scroll back as they were before the page was looked at, and waits until that is drawn.
function restore(args) {
  const attribute = args.rules.themeAttribute;
  if (window.__theme === null) document.documentElement.removeAttribute(attribute);
  else if (window.__theme !== undefined) document.documentElement.setAttribute(attribute, window.__theme);
  document.activeElement?.blur();
  scrollTo(0, 0);
  return still();
}
