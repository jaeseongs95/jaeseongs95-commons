// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// For a form that the browser sends itself.
import { type SubmitEvent, useEffect, useRef, useState } from "react";

/**
 * For the `onSubmit` of a form that the browser sends itself: a second press while the first is on its way sends nothing. The
 * buttons are not disabled, because the one that was pressed has to go with the form. A page that the browser brings back from
 * its history can be sent again. `going` tells that the form is on its way.
 */
export function useSingleSubmit(): [once: (event: SubmitEvent) => void, going: boolean] {
  // the ref holds back a second press at once, the state draws it
  const sent = useRef(false);
  const [going, setGoing] = useState(false);
  useEffect(() => {
    const back = () => {
      sent.current = false;
      setGoing(false);
    };
    window.addEventListener("pageshow", back);
    return () => window.removeEventListener("pageshow", back);
  }, []);
  const once = (event: SubmitEvent) => {
    if (sent.current) event.preventDefault();
    sent.current = true;
    setGoing(true);
  };
  return [once, going];
}
