// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Goes back by one of the addresses that the page has gone to by itself since it was loaded; false when there is none.
function goBack() {
  if (window.__ahead < 1) return false;
  const left = window.__ahead - 1;
  return new Promise((done) => {
    addEventListener("popstate", () => { window.__ahead = left; done(true); }, { once: true });
    history.back();
  });
}
