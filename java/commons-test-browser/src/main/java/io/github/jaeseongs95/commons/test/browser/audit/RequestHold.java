// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.util.Objects;

import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser;

/**
 * Holds back the requests of the scripts of a page, so that a test sees what the page shows while it waits for the server. It
 * works in the document that the page has when it is made; a target is a script that finds an element, such as
 * {@code document.querySelector('a')}.
 */
public final class RequestHold {

    private static final String HOLD = """
            (() => {
              const held = [];
              const send = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.send = function (body) {
                if (window.__holding) held.push(() => send.call(this, body)); else send.call(this, body);
              };
              const get = window.fetch;
              window.fetch = (input, init) => window.__holding
                  ? new Promise((answer, refuse) => held.push(() => get.call(window, input, init).then(answer, refuse)))
                  : get.call(window, input, init);
              window.__release = () => { window.__holding = false; held.splice(0).forEach((one) => one()); };
              window.__waiting = () => held.length;
              return true;
            })()""";

    private final DevToolsBrowser browser;
    private final String busy;

    private RequestHold(DevToolsBrowser browser, String busy) {
        this.browser = browser;
        this.busy = busy;
    }

    /**
     * Prepares the document of the page; nothing is held back yet.
     *
     * @param browser the page
     * @param busySelector the selector of what the page shows while it waits for a request, such as a loading bar
     * @return the hold
     */
    public static RequestHold on(DevToolsBrowser browser, String busySelector) {
        Objects.requireNonNull(browser, "browser");
        Objects.requireNonNull(busySelector, "busySelector");
        browser.evaluate(HOLD);
        return new RequestHold(browser, "Boolean(document.querySelector(" + Scripts.quoted(busySelector) + "))");
    }

    /**
     * Presses the target with its request held back, and waits until the page shows that it waits.
     *
     * @param target the script that finds the element
     */
    public void press(String target) {
        browser.until("Boolean(" + target + ")");
        browser.evaluate("window.__holding = true");
        browser.evaluate("(" + target + ").click()");
        browser.until(busy);
    }

    /**
     * Presses the target and waits until what it asks the server for has come and is drawn.
     *
     * @param target the script that finds the element
     */
    public void follow(String target) {
        browser.until("Boolean(" + target + ")");
        browser.evaluate("(" + target + ").click()");
        browser.settle();
        browser.settleRequests();
    }

    /**
     * The number of requests that are held back now.
     *
     * @return the number
     */
    public int waiting() {
        return browser.evaluate("window.__waiting()").asInt();
    }

    /** Sends what is held back and holds nothing back from now on, without waiting. */
    public void send() {
        browser.evaluate("window.__release()");
    }

    /** As {@link #send}, and waits until the page waits no more and has drawn what came. */
    public void release() {
        send();
        browser.until("!" + busy);
        browser.settleRequests();
    }

    /** Starts to note whether what the page shows while it waits is away at any moment from now on, however short. */
    public void watchForAGap() {
        browser.evaluate("(() => { window.__gap = false; new MutationObserver((records, observer) => { if (!(" + busy
                + ")) { window.__gap = true; observer.disconnect(); } }).observe(document.documentElement, "
                + "{ childList: true, subtree: true }); return true; })()");
    }

    /**
     * Whether it was away at any moment since {@link #watchForAGap}.
     *
     * @return true when it was
     */
    public boolean hadAGap() {
        return browser.evaluate("window.__gap").asBoolean();
    }
}
