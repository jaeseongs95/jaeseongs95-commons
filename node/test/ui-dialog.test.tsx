// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Where the focus of a dialog starts and goes back to, what of it scrolls, and Enter while an input method composes.
import { act, createEvent, fireEvent, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { useState } from "react";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { t } from "../src/core/i18n.js";
import { Choices } from "../src/ui/choices.js";
import { Dialog } from "../src/ui/dialog.js";
import { DialogFooter } from "../src/ui/dialog-footer.js";
import { keepFocus, wayBack } from "../src/ui/dialog-state.js";
import { texts } from "./texts.js";
import { show } from "./ui.js";

veridgerKind("UI");

beforeEach(() => texts("en"));
afterEach(() => {
  vi.useRealTimers();
});

const dialog = (name: string) => screen.findByRole("dialog", { name });

// An Enter just after a composition is told by the times of the two events, so both get times of their own.
const COMPOSED_AT = 1_000;
function at(event: Event, time: number): Event {
  Object.defineProperty(event, "timeStamp", { value: time });
  return event;
}
const endComposition = (field: Element) => fireEvent(field, at(createEvent.compositionEnd(field), COMPOSED_AT));
const enterAfterComposition = (field: Element, after: number) =>
  fireEvent(field, at(createEvent.keyDown(field, { key: "Enter" }), COMPOSED_AT + after));

/** The Enter that Safari sends just after a composition has ended, without isComposing (WebKit bug 165004). */
function safariEnter(input: HTMLElement) {
  endComposition(input);
  enterAfterComposition(input, 5);
}

/** The slider that sets the width of a column, which the keyboard does not reach. */
const handle = <input type="range" tabIndex={-1} aria-label="width" />;

/** A dialog that exists only while it is open, opened from a row that its work can take away. */
function Rows() {
  const [open, setOpen] = useState(false);
  const [gone, setGone] = useState(false);
  return (
    <main id="main" tabIndex={-1}>
      <ul>
        {!gone && (
          <li>
            <button type="button" onClick={() => setOpen(true)}>
              Open
            </button>
          </li>
        )}
      </ul>
      {open && (
        <Dialog open onClose={() => setOpen(false)} title="Row">
          <button type="button" onClick={() => setOpen(false)}>
            Done
          </button>
          <button
            type="button"
            onClick={() => {
              setGone(true);
              setOpen(false);
            }}
          >
            Remove
          </button>
        </Dialog>
      )}
    </main>
  );
}

// TODO-CASE a dialog with a table starts at the way to close it, never at the hidden slider of a column width, and tells that it is modal
test(
  "a dialog with a table starts at the way to close it, never at the hidden slider of a column width, and tells that it is modal",
  async () => {
    show(
      <Dialog open onClose={() => {}} title="Checks">
        {handle}
      </Dialog>,
    );
    const box = await dialog("Checks");
    expect(box.getAttribute("aria-modal")).toBe("true");
    await waitFor(() => expect(document.activeElement).toBe(within(box).getByRole("button", { name: t("common.close") })));
  });

// TODO-CASE a dialog starts at its chosen tab, else at its first field, past a slider of a column width
test(
  "a dialog starts at its chosen tab, else at its first field, past a slider of a column width",
  async () => {
    const view = show(
      <Dialog open onClose={() => {}} title="Tabs">
        <div role="tablist">
          <button type="button" role="tab" aria-selected="true">
            Purposes
          </button>
        </div>
        {handle}
        <input aria-label="Find" />
      </Dialog>,
    );
    await waitFor(() => expect(document.activeElement).toBe(screen.getByRole("tab")));
    view.unmount();

  show(
    <Dialog open onClose={() => {}} title="Field">
      {handle}
      <input aria-label="Find" />
    </Dialog>,
  );
  await waitFor(() => expect(document.activeElement).toBe(screen.getByRole("textbox", { name: "Find" })));
});

// TODO-CASE a dialog that is taken away gives the focus back to what opened it, or to what stands around that once it is gone
test(
  "a dialog that is taken away gives the focus back to what opened it, or to what stands around that once it is gone",
  async () => {
    const user = userEvent.setup({ delay: null });
    show(<Rows />);
    const opener = screen.getByRole("button", { name: "Open" });

  await user.click(opener);
  await user.click(within(await dialog("Row")).getByRole("button", { name: "Done" }));
  await waitFor(() => expect(document.activeElement).toBe(opener));

  await user.click(opener);
  await user.click(within(await dialog("Row")).getByRole("button", { name: "Remove" }));
  await waitFor(() => expect(document.activeElement).toBe(screen.getByRole("main")));
});

// TODO-CASE what opened a dialog from a menu is the button of the menu, not the item that went with it
test(
  "what opened a dialog from a menu is the button of the menu, not the item that went with it",
  async () => {
    document.body.innerHTML =
      '<main id="main" tabindex="-1"><button id="more">More</button></main><div role="menu"><div role="menuitem" tabindex="-1">Edit</div></div>';
    const more = document.getElementById("more")!;
    more.focus();
    screen.getByRole("menuitem").focus();
    const way = wayBack(null);
    screen.getByRole("menu").remove();

  keepFocus(false, way);
  await waitFor(() => expect(document.activeElement).toBe(more));
});

// TODO-CASE Enter that only ends a composed letter chooses nothing from a long list of choices
test(
  "Enter that only ends a composed letter chooses nothing from a long list of choices",
  async () => {
    const chosen = vi.fn();
    const choices = Array.from({ length: 11 }, (_, index) => ({ label: `project ${index}`, onSelect: chosen }));
    const user = userEvent.setup({ delay: null });
    show(<Choices label="Project" trigger={<button type="button">Project</button>} choices={choices} />);
    // the trigger of such a list is a combobox itself, and the words are typed into the one of its popup
    await user.click(screen.getByRole("combobox", { name: "Project" }));
    const input = within(await dialog("Project")).getByRole("combobox", { name: "Project" });
    await user.type(input, "project 1");
    await user.keyboard("{ArrowDown}");

  fireEvent.keyDown(input, { key: "Enter", isComposing: true });
  safariEnter(input);
  expect(chosen).not.toHaveBeenCalled();

  enterAfterComposition(input, 60);
  expect(chosen).toHaveBeenCalledOnce();
});

// TODO-CASE the actions of a dialog stand outside of what scrolls, after the content in the order of the focus
test("the actions of a dialog stand outside of what scrolls, after the content in the order of the focus", async () => {
  show(
    <Dialog open onClose={() => {}} title="Filter">
      <input type="checkbox" aria-label="one" />
      <DialogFooter>
        <button type="button">Apply</button>
      </DialogFooter>
    </Dialog>,
  );
  const box = within(await dialog("Filter"));
  const field = box.getByRole("checkbox");
  const apply = await box.findByRole("button", { name: "Apply" });

  expect(field.closest(".overflow-y-auto")).not.toBeNull();
  expect(apply.closest(".overflow-y-auto")).toBeNull();
  expect(field.compareDocumentPosition(apply) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
});

// TODO-CASE a letter being composed keeps a dialog open, and once it is done Escape closes the dialog
test("a letter being composed keeps a dialog open, and once it is done Escape closes the dialog", async () => {
  const user = userEvent.setup({ delay: null });
  const closed = vi.fn();
  show(
    <Dialog open onClose={closed} title="Name">
      <input aria-label="name" />
    </Dialog>,
  );
  const name = within(await dialog("Name")).getByRole("textbox", { name: "name" });
  name.focus();
  fireEvent.compositionStart(name);
  fireEvent.keyDown(name, { key: "Escape", isComposing: true });
  expect(closed).not.toHaveBeenCalled();
  // the input tells that the composition is over a moment after its end, by a timer: that moment is passed here
  vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout", "requestAnimationFrame", "cancelAnimationFrame"] });
  fireEvent.compositionEnd(name);
  await act(() => vi.advanceTimersByTimeAsync(20));
  vi.useRealTimers();

  await user.keyboard("{Escape}");

  await waitFor(() => expect(closed).toHaveBeenCalledOnce());
});

const named = (
  <Dialog open onClose={() => {}} title="Long">
    <p>content</p>
  </Dialog>
);

// TODO-CASE a name and a content of a dialog that are longer than their place are reached by the keyboard, and ones that fit are no stop
test("a name and a content of a dialog that are longer than their place are reached by the keyboard, and ones that fit are no stop", async () => {
  const fitting = show(named);
  expect(within(await dialog("Long")).getByRole("heading", { name: "Long" }).tabIndex).toBe(-1);
  expect(screen.queryByRole("group", { name: "Long" })).toBeNull();
  fitting.unmount();

  vi.spyOn(Element.prototype, "scrollHeight", "get").mockReturnValue(100);
  show(named);
  const box = within(await dialog("Long"));
  await waitFor(() => expect(box.getByRole("heading", { name: "Long" }).tabIndex).toBe(0));
  const content = box.getByRole("group", { name: "Long" });
  expect(content.tabIndex).toBe(0);
  expect(content.classList.contains("outline-none")).toBe(false);
});

// TODO-CASE content that comes after a dialog has opened makes it a stop of the keyboard as well
test("content that comes after a dialog has opened makes it a stop of the keyboard as well", async () => {
  show(named);
  const content = (await dialog("Long")).querySelector("header")!.nextElementSibling!;
  expect(content.getAttribute("role")).toBeNull();
  vi.spyOn(Element.prototype, "scrollHeight", "get").mockReturnValue(100);

  content.append(document.createElement("p"));

  await waitFor(() => expect(content.getAttribute("role")).toBe("group"));
});
