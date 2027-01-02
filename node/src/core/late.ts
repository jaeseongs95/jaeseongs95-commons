// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import { useEffect, useState } from "react";

/** An answer that comes sooner than this is not announced: the words would only flash. */
const LATE_MS = 500;

/** Whether something has been waited for long enough to say so. It stays so while the waiting goes on, however often its object changes. */
export function useLate(waiting: boolean): boolean {
  const [late, setLate] = useState(false);
  useEffect(() => {
    if (!waiting) return setLate(false);
    const timer = setTimeout(() => setLate(true), LATE_MS);
    return () => clearTimeout(timer);
  }, [waiting]);
  return waiting && late;
}
