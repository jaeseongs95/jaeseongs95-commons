// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The tabs of a page and the tabs inside one of them.
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { afterEach, beforeEach, expect, test } from "vitest";
import { partInAddress, Parts } from "../src/ui/parts.js";
import { t } from "../src/core/i18n.js";
import { texts } from "./texts.js";

veridgerKind("UNIT");

beforeEach(() => texts("en"));

afterEach(() => window.history.replaceState(null, "", "/"));

const selected = (list: HTMLElement) => within(list).getAllByRole("tab").find((tab) => tab.getAttribute("aria-selected") === "true")?.textContent;

// TODO-CASE tabs inside a tab leave the address alone, and the tab around them stays chosen
test("tabs inside a tab leave the address alone, and the tab around them stays chosen", async () => {
  const user = userEvent.setup({ delay: null });
  render(
    <Parts
      parts={[
        { key: "content", title: "Content", content: <p>the content</p> },
        {
          key: "links",
          title: "Links",
          content: (
            <Parts
              inside
              parts={[
                { key: "milestones", title: "Milestones", content: <p>the milestones</p> },
                { key: "specs", title: "Specifications", content: <p>the specifications</p> },
              ]}
            />
          ),
        },
      ]}
    />,
  );
  const [outer] = screen.getAllByRole("tablist");

  await user.click(screen.getByRole("tab", { name: "Links" }));
  expect(window.location.hash).toBe("#links");
  await user.click(screen.getByRole("tab", { name: "Specifications" }));

  expect(window.location.hash, "the address still names the tab of the page").toBe("#links");
  expect(selected(outer!)).toBe("Links");
  expect(screen.getByText("the specifications")).toBeTruthy();
});

// TODO-CASE a field that the browser refuses in a closed tab opens that tab
test("a field that the browser refuses in a closed tab opens that tab", async () => {
  const user = userEvent.setup({ delay: null });
  let sent = 0;
  render(
    <form
      onSubmit={(event) => {
        event.preventDefault();
        sent++;
      }}
    >
      <Parts
        inside
        parts={[
          { key: "session", title: "Session", keep: true, content: <input aria-label="Session ID" name="sessionId" required /> },
          { key: "scopes", title: "Scopes", keep: true, content: <input type="checkbox" aria-label="Read" name="read" /> },
        ]}
      />
      <button type="submit">Save</button>
    </form>,
  );

  await user.click(screen.getByRole("tab", { name: "Scopes" }));
  // Base UI hides a kept panel once its closing has ended, in a later frame
  await waitFor(() => expect(screen.queryByRole("textbox", { name: "Session ID" }), "the field is on the closed tab").toBeNull());
  await user.click(screen.getByRole("button", { name: "Save" }));

  expect(sent).toBe(0);
  expect(selected(screen.getByRole("tablist"))).toBe("Session");
  expect(screen.getByRole("textbox", { name: "Session ID" })).toBeTruthy();
});


// TODO-CASE the address is offered to a router only while the tabs that keep their choice in it are on the screen
test("the address is offered to a router only while the tabs that keep their choice in it are on the screen", async () => {
  const user = userEvent.setup({ delay: null });
  const parts = [
    { key: "first", title: "First", content: <p>one</p> },
    { key: "second", title: "Second", content: <p>two</p> },
  ];
  const view = render(<Parts inside parts={parts} />);
  window.history.replaceState(null, "", "#elsewhere");
  expect(partInAddress()).toBe("");
  view.unmount();

  const outer = render(<Parts parts={parts} />);
  await user.click(screen.getByRole("tab", { name: "Second" }));
  expect(partInAddress()).toBe("#second");
  outer.unmount();
  expect(partInAddress()).toBe("");
});

// TODO-CASE an address whose part cannot be decoded still opens the page, and the row of tabs has a name
test("an address whose part cannot be decoded still opens the page, and the row of tabs has a name", () => {
  window.history.replaceState(null, "", "/#%");
  render(
    <Parts
      parts={[
        { key: "one", title: "One", content: <p>first</p> },
        { key: "two", title: "Two", content: <p>second</p> },
      ]}
    />,
  );
  expect(screen.getByText("first")).toBeTruthy();
  expect(screen.getByRole("tablist", { name: t("ui.parts") })).toBeTruthy();
});
