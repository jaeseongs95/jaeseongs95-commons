// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A list that a person puts in order, one step at a time.
import { ArrowDown, ArrowUp } from "lucide-react";
import type { ReactNode } from "react";
import { Button } from "./button.js";

export function OrderList({
  items,
  onMove,
  upLabel,
  downLabel,
}: {
  items: { key: string; title: ReactNode }[];
  onMove: (from: number, to: number) => void;
  /** The name of the button that moves an item up. */
  upLabel: (key: string) => string;
  downLabel: (key: string) => string;
}) {
  return (
    <ol className="divide-y rounded-lg border">
      {items.map(({ key, title }, index) => (
        <li key={key} className="flex items-center gap-2 py-1 pr-1 pl-3">
          <span className="min-w-0 flex-1 wrap-anywhere">{title}</span>
          <Button look="ghost" label={upLabel(key)} icon={<ArrowUp />} disabled={index === 0} onClick={() => onMove(index, index - 1)} />
          <Button look="ghost" label={downLabel(key)} icon={<ArrowDown />} disabled={index === items.length - 1} onClick={() => onMove(index, index + 1)} />
        </li>
      ))}
    </ol>
  );
}
