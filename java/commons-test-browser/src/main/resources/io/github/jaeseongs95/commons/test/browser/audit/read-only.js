// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Counts the addresses the page goes to and keeps a press from changing the records: no request but a read leaves the page, and no form is sent.
function readOnly(args) {
  window.__theme = document.documentElement.getAttribute(args.rules.themeAttribute);
  window.__blocked = false;
  // the addresses that the page goes to by itself, which can be gone back; where it goes back by itself they are not known
  window.__ahead = 0;
  const { pushState } = history;
  history.pushState = function (...entry) { window.__ahead += 1; return pushState.apply(this, entry); };
  addEventListener("popstate", () => { window.__ahead = 0; });
  const reads = (method) => /^(get|head)$/i.test(method);
  const { open, send } = XMLHttpRequest.prototype;
  XMLHttpRequest.prototype.open = function (method, ...rest) { this.writes = !reads(method); return open.call(this, method, ...rest); };
  XMLHttpRequest.prototype.send = function (body) { if (this.writes) window.__blocked = true; else send.call(this, body); };
  const get = window.fetch;
  window.fetch = (input, init) => {
    if (reads(init?.method ?? input.method ?? "GET")) return get.call(window, input, init);
    window.__blocked = true;
    return new Promise(() => {});
  };
  navigator.sendBeacon = () => { window.__blocked = true; return true; };
  HTMLFormElement.prototype.submit = () => {};
  addEventListener("submit", (event) => event.preventDefault(), true);
  return true;
}
