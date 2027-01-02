// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Forgets what a press may have changed in the browser, such as the columns of a list or a cookie that tells the server.
function forget(args) {
  try {
    localStorage.clear();
    sessionStorage.clear();
    for (const cookie of args.cookies) document.cookie = cookie + "=; Path=/; Max-Age=0";
  } catch (refused) {
    // a page that has no origin yet keeps nothing
    if (refused.name !== "SecurityError") throw refused;
  }
  return true;
}
