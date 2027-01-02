// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Where a person stands among the steps of a task.

/** `current` counts from one; the steps before it are done. */
export function Steps({ label, steps, current, doneLabel }: { label: string; steps: string[]; current: number; doneLabel: string }) {
  return (
    <ol aria-label={label} className="space-y-2">
      {steps.map((step, index) => (
        <li key={step} aria-current={index + 1 === current ? "step" : undefined} className="flex items-center gap-2 text-muted aria-[current]:font-semibold aria-[current]:text-ink">
          <span className="grid size-6 shrink-0 place-content-center rounded-full border text-xs">{index + 1}</span>
          {step}
          {index + 1 < current && <span className="text-good">{doneLabel}</span>}
        </li>
      ))}
    </ol>
  );
}
