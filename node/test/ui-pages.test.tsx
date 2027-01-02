// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A long list shown a page at a time on the screen itself.
import { act, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { beforeEach, expect, test, vi } from "vitest";
import { t } from "../src/core/i18n.js";
import { PageRows, useFew, useParts } from "../src/ui/more.js";
import { texts } from "./texts.js";
import { show } from "./ui.js";

veridgerKind("UNIT");

beforeEach(() => texts("en"));

function Numbers({ count }: { count: number }) {
  const { shown, more } = useFew(Array.from({ length: count }, (_, index) => index + 1), 10);
  return (
    <section aria-label="numbers">
      <ul>
        {shown.map((one) => (
          <li key={one}>{`number ${one}`}</li>
        ))}
      </ul>
      {more}
    </section>
  );
}

// TODO-CASE a list is shown whole up to two rows more than a page, and a turned page starts at the list only when it went out of sight above
test("a list is shown whole up to two rows more than a page, and a turned page starts at the list only when it went out of sight above", async () => {
  const user = userEvent.setup({ delay: null });
  const view = show(<Numbers count={12} />);
  expect(screen.getAllByRole("listitem")).toHaveLength(12);
  expect(screen.queryByRole("navigation")).toBeNull();

  view.rerender(<Numbers count={25} />);
  expect(screen.getAllByRole("listitem")).toHaveLength(10);
  const list = screen.getByRole("region", { name: "numbers" });
  const scrolled = vi.spyOn(list, "scrollIntoView");
  const top = vi.spyOn(list, "getBoundingClientRect");

  // the list is still in sight: the page stays where it is
  top.mockReturnValue({ top: 40 } as DOMRect);
  await user.click(screen.getByRole("button", { name: t("paging.next") }));
  expect(screen.getByText("number 11")).toBeTruthy();
  await new Promise((done) => requestAnimationFrame(() => done(null)));
  expect(scrolled).not.toHaveBeenCalled();

  // the list went up out of sight while the reader came to the pager: the next page starts at its first row
  top.mockReturnValue({ top: -300 } as DOMRect);
  await user.click(screen.getByRole("button", { name: t("paging.next") }));
  expect(screen.getByText("number 21")).toBeTruthy();
  await waitFor(() => expect(scrolled).toHaveBeenCalledWith({ block: "start" }));
});

function Numbered({ fetchFrom, first }: { fetchFrom: (from: number) => Promise<number[]>; first: number[] }) {
  const { shown, more } = useParts(first, 30, fetchFrom);
  return (
    <section aria-label="numbers">
      <ul>
        {shown.map((one) => (
          <li key={one}>{`number ${one}`}</li>
        ))}
      </ul>
      {more}
    </section>
  );
}

const from = (start: number, many: number) => Array.from({ length: many }, (_, index) => start + index + 1);

// TODO-CASE a reader who turns back while the next rows are awaited stays there when they arrive, and the rows are kept
test("a reader who turns back while the next rows are awaited stays there when they arrive, and the rows are kept", async () => {
  const user = userEvent.setup({ delay: null });
  let answer: (rows: number[]) => void = () => {};
  const fetchFrom = vi.fn(() => new Promise<number[]>((done) => (answer = done)));
  show(
    <PageRows value={10}>
      <Numbered first={from(0, 20)} fetchFrom={fetchFrom} />
    </PageRows>,
  );
  const press = (key: string) => user.click(screen.getByRole("button", { name: t(key) }));

  await press("paging.next");
  await press("paging.next");
  await press("paging.previous");
  expect(screen.getByText("number 1")).toBeTruthy();

  await act(async () => answer(from(20, 10)));

  expect(screen.getByText("number 1"), "the answer does not move the reader").toBeTruthy();
  expect(screen.queryByText("number 21")).toBeNull();
  await press("paging.next");
  await press("paging.next");
  expect(screen.getByText("number 21")).toBeTruthy();
  expect(fetchFrom).toHaveBeenCalledTimes(1);
});
