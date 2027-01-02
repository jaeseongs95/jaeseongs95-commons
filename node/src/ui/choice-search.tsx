// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The search of a list of choices inside a form.
import { useState } from "react";
import { Input } from "./field.js";

/**
 * A search of a list of choices: a syllable that is being composed does not narrow it yet, and Enter does not send the form that
 * the search stands in. `wanted` is what to look for, in small letters.
 */
export function useChoiceSearch(label: string, { placeholder = label, type }: { placeholder?: string; type?: "search" } = {}) {
  const [search, setSearch] = useState("");
  const [composing, setComposing] = useState<string | null>(null);
  const input = (
    <Input
      type={type}
      aria-label={label}
      placeholder={placeholder}
      value={search}
      onChange={(event) => setSearch(event.target.value)}
      onCompositionStart={() => setComposing(search)}
      onCompositionEnd={() => setComposing(null)}
      // a plain input: the search box of the lists is a form, and this one is inside a form already
      onKeyDown={(event) => event.key === "Enter" && event.preventDefault()}
    />
  );
  const reset = () => {
    setSearch("");
    setComposing(null);
  };
  return { wanted: (composing ?? search).trim().toLowerCase(), input, reset };
}
