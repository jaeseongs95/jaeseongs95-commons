// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import { useState } from "react";
import { Input, Select } from "./field.js";

/** A duration as the server takes it: a whole number and its unit. */
const DURATION = /^(\d*)([smhd])?$/;

interface Props {
  id: string;
  "aria-describedby"?: string;
  "aria-invalid"?: true;
  value: string;
  onChange: (value: string) => void;
  /** The units to choose from; the first one stands chosen for an empty value. */
  units: string[];
  /** Names the choice of the unit. */
  unitLabel: string;
  /** The words of a unit ("s", "m", "h" or "d"). */
  unitText: (unit: string) => string;
  required?: boolean;
}

/** A number and a choice of its unit, sent as the short form of the server ("15m"). A value of another form stays typed text. */
export function DurationInput({ value, onChange, units, unitLabel, unitText, ...control }: Props) {
  const [chosen, setChosen] = useState(units[0]!);
  const parts = DURATION.exec(value.trim());
  if (!parts) return <Input {...control} value={value} onChange={(event) => onChange(event.target.value)} spellCheck={false} />;
  const amount = parts[1] ?? "";
  const unit = parts[2] ?? chosen;
  return (
    <div className="flex gap-2">
      <Input
        {...control}
        type="number"
        inputMode="numeric"
        min={1}
        step={1}
        className="min-w-0 flex-1"
        value={amount}
        onChange={(event) => {
          setChosen(unit);
          onChange(event.target.value ? `${event.target.value}${unit}` : "");
        }}
      />
      <Select
        aria-label={unitLabel}
        className="w-28 shrink-0"
        value={unit}
        // a stored value may have a unit that is not offered
        options={[...new Set([...units, unit])].map((one) => ({ value: one, label: unitText(one) }))}
        onChange={(event) => {
          setChosen(event.target.value);
          if (amount) onChange(`${amount}${event.target.value}`);
        }}
      />
    </div>
  );
}
