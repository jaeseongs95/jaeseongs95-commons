// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Keeps a press from changing the records: no request but a read leaves the page, and no form is sent.
function readOnly(args) {
  window.__theme = document.documentElement.getAttribute(args.rules.themeAttribute);
  window.__blocked = false;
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
